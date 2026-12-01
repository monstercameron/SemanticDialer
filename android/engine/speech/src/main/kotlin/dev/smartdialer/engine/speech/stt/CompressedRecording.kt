/* Reading compressed sound, such as a voicemail's, with the phone's own decoders. */
package dev.smartdialer.engine.speech.stt

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import dev.smartdialer.engine.speech.tts.PcmDecoder
import dev.smartdialer.engine.speech.tts.PcmEncoding
import java.io.FileDescriptor
import java.io.IOException

/** The most samples held at once: half an hour of telephone sound, about 60 MB. */
internal const val MAX_DECODED_SAMPLES = 15_000_000

private const val WAIT_MICROS = 10_000L

/** After this many waits in a row with nothing to show, the decoder is taken to be stuck. */
private const val MAX_IDLE_WAITS = 500

/** Sound held in memory as mono samples. */
internal class SampledRecording(override val sampleRate: Int, private val pieces: List<FloatArray>) : RecordingAudio {
    /** Where each piece begins. */
    private val starts = pieces.runningFold(0L) { at, piece -> at + piece.size }

    override val frameCount: Long = starts.last()

    override fun read(firstFrame: Long, into: FloatArray, count: Int) {
        require(firstFrame >= 0 && count >= 0 && firstFrame + count <= frameCount && count <= into.size) {
            "Outside the recording."
        }
        var done = 0
        var index = starts.binarySearch(firstFrame).let { if (it >= 0) it else -it - 2 }
        while (done < count) {
            val piece = pieces[index]
            val from = (firstFrame + done - starts[index]).toInt()
            val size = minOf(piece.size - from, count - done)
            piece.copyInto(into, done, from, from + size)
            done += size
            index++
        }
    }

    override fun close() = Unit
}

/**
 * The first sound track of [file], whatever its format, decoded whole into memory. The file may be
 * closed afterwards. Throws [IOException] when the phone cannot read it or it is too long.
 */
@Throws(IOException::class)
fun decodedRecording(file: FileDescriptor): RecordingAudio {
    val extractor = MediaExtractor()
    return try {
        extractor.setDataSource(file)
        val track = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: throw IOException("The file holds no sound.")
        extractor.selectTrack(track)
        decode(extractor, extractor.getTrackFormat(track))
    } catch (refused: RuntimeException) {
        // Android's media classes report a damaged or unknown file this way.
        throw IOException("The sound could not be decoded.", refused)
    } finally {
        extractor.release()
    }
}

private fun decode(extractor: MediaExtractor, format: MediaFormat): RecordingAudio {
    val mime = format.getString(MediaFormat.KEY_MIME) ?: throw IOException("Sound of no known kind.")
    val codec = MediaCodec.createDecoderByType(mime)
    try {
        codec.configure(format, null, null, 0)
        codec.start()
        val sound = DecodedSound()
        val info = MediaCodec.BufferInfo()
        var fed = false
        var idle = 0
        while (true) {
            if (!fed) fed = feed(codec, extractor)
            val output = codec.dequeueOutputBuffer(info, WAIT_MICROS)
            when {
                output >= 0 -> {
                    idle = 0
                    val buffer = codec.getOutputBuffer(output) ?: throw IOException("The decoder gave nothing.")
                    buffer.position(info.offset)
                    buffer.limit(info.offset + info.size)
                    val bytes = ByteArray(info.size).also { buffer.get(it) }
                    codec.releaseOutputBuffer(output, false)
                    if (bytes.isNotEmpty()) sound.add(bytes, codec.outputFormat)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return sound.finish()
                }

                output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> idle = 0

                else -> if (++idle > MAX_IDLE_WAITS) throw IOException("The decoder stopped answering.")
            }
        }
    } finally {
        codec.release()
    }
}

/** Gives the decoder the next piece of the file. True once the end has been given. */
private fun feed(codec: MediaCodec, extractor: MediaExtractor): Boolean {
    val input = codec.dequeueInputBuffer(WAIT_MICROS)
    if (input < 0) return false
    val buffer = codec.getInputBuffer(input) ?: throw IOException("The decoder takes nothing.")
    val size = extractor.readSampleData(buffer, 0)
    return if (size < 0) {
        codec.queueInputBuffer(input, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        true
    } else {
        codec.queueInputBuffer(input, 0, size, extractor.sampleTime, 0)
        extractor.advance()
        false
    }
}

/** The decoder's output, gathered as mono samples. Its format is known only once there is output. */
private class DecodedSound {
    private val pieces = mutableListOf<FloatArray>()
    private var decoder: PcmDecoder? = null
    private var rate = 0
    private var samples = 0L

    fun add(bytes: ByteArray, format: MediaFormat) {
        val current = decoder ?: run {
            rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val code = if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                format.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else {
                AudioFormat.ENCODING_PCM_16BIT
            }
            val encoding = when (code) {
                AudioFormat.ENCODING_PCM_8BIT -> PcmEncoding.Pcm8
                AudioFormat.ENCODING_PCM_16BIT -> PcmEncoding.Pcm16
                AudioFormat.ENCODING_PCM_FLOAT -> PcmEncoding.Float32
                else -> throw IOException("Sound the app cannot read.")
            }
            if (rate !in SOURCE_RATES || channels <= 0) throw IOException("Unusable sound.")
            PcmDecoder(encoding, channels).also { decoder = it }
        }
        val piece = current.decode(bytes)
        samples += piece.size
        if (samples > MAX_DECODED_SAMPLES) throw IOException("The sound is too long.")
        if (piece.isNotEmpty()) pieces += piece
    }

    fun finish(): RecordingAudio {
        if (pieces.isEmpty()) throw IOException("The file holds no sound.")
        return SampledRecording(rate, pieces)
    }
}
