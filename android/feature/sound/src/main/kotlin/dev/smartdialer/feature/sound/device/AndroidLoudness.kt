package dev.smartdialer.feature.sound.device

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.SystemClock
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.feature.sound.pattern.LoudnessMeter
import dev.smartdialer.feature.sound.pattern.PcmFormat
import dev.smartdialer.feature.sound.pattern.addPcm
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

private const val MICROS_PER_MILLI = 1_000L

/** How long one wait for the decoder lasts. */
private const val WAIT_MICROS = 10_000L

/** The longest a sound is read for, so that a decoder that stalls ends in "cannot be read". */
private const val DEADLINE_MILLIS = 20_000L

/** Room for one packet of audio that is read without a decoder. */
private const val RAW_PACKET_BYTES = 1 shl 20

/**
 * [LoudnessReader] with the platform's extractor and decoders. The sound is decoded on the phone,
 * only as far as the spans asked for reach, and nothing is played.
 */
internal class AndroidLoudness(private val context: Context, private val dispatchers: AppDispatchers) :
    LoudnessReader {
    // A damaged file or a missing decoder fails in many ways, and each only means "cannot be read".
    @Suppress("TooGenericExceptionCaught")
    override suspend fun loudness(uri: String, startMillis: Long, stepMillis: Int, steps: Int): List<Double>? =
        withContext(dispatchers.io) {
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(context, Uri.parse(uri), null)
                read(extractor, startMillis, LoudnessMeter(stepMillis, steps), coroutineContext)
            } catch (cancelled: kotlin.coroutines.cancellation.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            } finally {
                extractor.release()
            }
        }

    private fun read(
        extractor: MediaExtractor,
        startMillis: Long,
        meter: LoudnessMeter,
        job: CoroutineContext,
    ): List<Double>? {
        val track = (0 until extractor.trackCount).firstOrNull { index ->
            extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: return null
        val format = extractor.getTrackFormat(track)
        extractor.selectTrack(track)
        val asked = startMillis.coerceAtLeast(0) * MICROS_PER_MILLI
        val length = if (format.containsKey(MediaFormat.KEY_DURATION)) {
            format.getLong(MediaFormat.KEY_DURATION)
        } else {
            0L
        }
        // As the ringer does it: a start past the end means the beginning.
        val from = if (length in 1..asked) 0L else asked
        extractor.seekTo(from, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
        if (mime == MediaFormat.MIMETYPE_AUDIO_RAW) {
            readSamples(extractor, format, from, meter, job)
        } else {
            decode(extractor, format, mime, from, meter, job)
        }
        return meter.loudness()
    }

    /** Uncompressed audio, such as a WAV file, needs no decoder. */
    private fun readSamples(
        extractor: MediaExtractor,
        format: MediaFormat,
        from: Long,
        meter: LoudnessMeter,
        job: CoroutineContext,
    ) {
        val packet = ByteBuffer.allocateDirect(RAW_PACKET_BYTES)
        val deadline = SystemClock.elapsedRealtime() + DEADLINE_MILLIS
        while (true) {
            job.ensureActive()
            check(SystemClock.elapsedRealtime() < deadline) { "Reading takes too long." }
            packet.clear()
            val size = extractor.readSampleData(packet, 0)
            val time = extractor.sampleTime
            if (size < 0 || time - from >= meter.windowMicros) return
            packet.position(0)
            packet.limit(size)
            meter.add(packet, format, time - from)
            if (!extractor.advance()) return
        }
    }

    private fun decode(
        extractor: MediaExtractor,
        format: MediaFormat,
        mime: String,
        from: Long,
        meter: LoudnessMeter,
        job: CoroutineContext,
    ) {
        val codec = MediaCodec.createDecoderByType(mime)
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            val deadline = SystemClock.elapsedRealtime() + DEADLINE_MILLIS
            var fed = false
            while (true) {
                job.ensureActive()
                check(SystemClock.elapsedRealtime() < deadline) { "Decoding takes too long." }
                if (!fed) fed = feed(codec, extractor)
                val index = codec.dequeueOutputBuffer(info, WAIT_MICROS)
                if (index < 0) continue
                val time = info.presentationTimeUs - from
                val output = codec.getOutputBuffer(index)
                if (output != null && info.size > 0) {
                    output.limit(info.offset + info.size)
                    output.position(info.offset)
                    meter.add(output, codec.getOutputFormat(index), time)
                }
                codec.releaseOutputBuffer(index, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0 || time >= meter.windowMicros) return
            }
        } finally {
            codec.release()
        }
    }

    /** Hands the decoder its next packet, if it has room. True once the end has been handed over. */
    private fun feed(codec: MediaCodec, extractor: MediaExtractor): Boolean {
        val index = codec.dequeueInputBuffer(WAIT_MICROS)
        if (index < 0) return false
        val input = codec.getInputBuffer(index) ?: return false
        val size = extractor.readSampleData(input, 0)
        if (size < 0) {
            codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            return true
        }
        codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
        extractor.advance()
        return false
    }

    private fun LoudnessMeter.add(pcm: ByteBuffer, format: MediaFormat, startMicros: Long) {
        val encoding = if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
            format.getInteger(MediaFormat.KEY_PCM_ENCODING)
        } else {
            AudioFormat.ENCODING_PCM_16BIT
        }
        val numbers = when (encoding) {
            AudioFormat.ENCODING_PCM_8BIT -> PcmFormat.Unsigned8
            AudioFormat.ENCODING_PCM_16BIT -> PcmFormat.Signed16
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> PcmFormat.Signed24
            AudioFormat.ENCODING_PCM_32BIT -> PcmFormat.Signed32
            AudioFormat.ENCODING_PCM_FLOAT -> PcmFormat.Float32
            else -> error("Unknown audio numbers.")
        }
        addPcm(
            pcm,
            numbers,
            format.getInteger(MediaFormat.KEY_CHANNEL_COUNT),
            format.getInteger(MediaFormat.KEY_SAMPLE_RATE),
            startMicros,
        )
    }
}
