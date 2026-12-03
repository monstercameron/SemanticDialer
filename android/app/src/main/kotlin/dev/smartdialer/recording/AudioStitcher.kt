// Stitches a pre-answer screening audio clip (typically 1-channel mono) with a post-answer
// call recording (typically 2-channel stereo: ch 0 = caller, ch 1 = user) into one continuous
// sealed WAV file so picking up and hitting Record preserves complete call context.

package dev.smartdialer.recording

import dev.smartdialer.model.FileRef
import dev.smartdialer.platform.audio.store.EncryptedMediaStore
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Duration
import kotlin.math.roundToInt

private const val WAV_HEADER_SIZE = 44
private const val GAP_MILLIS = 400L

internal data class ParsedWav(
    val sampleRate: Int,
    val channels: Int,
    val pcm16: ShortArray,
)

internal data class StitchResult(
    val wavBytes: ByteArray,
    val duration: Duration,
)

/** Parses a standard 16-bit PCM RIFF/WAVE byte array, or returns null if unreadable. */
internal fun parsePcm16Wav(bytes: ByteArray): ParsedWav? {
    if (bytes.size < WAV_HEADER_SIZE) return null
    if (bytes[0] != 'R'.code.toByte() || bytes[1] != 'I'.code.toByte() ||
        bytes[2] != 'F'.code.toByte() || bytes[3] != 'F'.code.toByte() ||
        bytes[8] != 'W'.code.toByte() || bytes[9] != 'A'.code.toByte() ||
        bytes[10] != 'V'.code.toByte() || bytes[11] != 'E'.code.toByte()
    ) {
        return null
    }
    val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    var pos = 12
    var sampleRate = 0
    var channels = 0
    var bitsPerSample = 0
    var dataOffset = -1
    var dataSize = 0

    while (pos + 8 <= bytes.size) {
        val chunkId = String(bytes, pos, 4, Charsets.US_ASCII)
        val chunkSize = buf.getInt(pos + 4).coerceAtLeast(0)
        val chunkStart = pos + 8
        if (chunkId == "fmt " && chunkStart + 16 <= bytes.size) {
            val audioFormat = buf.getShort(chunkStart).toInt() and 0xFFFF
            if (audioFormat != 1) return null // PCM only
            channels = buf.getShort(chunkStart + 2).toInt() and 0xFFFF
            sampleRate = buf.getInt(chunkStart + 4)
            bitsPerSample = buf.getShort(chunkStart + 14).toInt() and 0xFFFF
        } else if (chunkId == "data") {
            dataOffset = chunkStart
            dataSize = minOf(chunkSize, (bytes.size - chunkStart).coerceAtLeast(0))
            break
        }
        val padded = chunkSize + (chunkSize and 1)
        pos = chunkStart + padded
    }
    if (sampleRate <= 0 || channels <= 0 || bitsPerSample != 16 || dataOffset < 0 || dataSize < 2) {
        return null
    }
    val sampleCount = dataSize / 2
    val samples = ShortArray(sampleCount)
    buf.position(dataOffset)
    buf.asShortBuffer().get(samples)
    return ParsedWav(sampleRate = sampleRate, channels = channels, pcm16 = samples)
}

/**
 * Joins [prefixWav] (pre-answer screening clip) before [mainWav] (post-answer recording),
 * normalizing sample rate and channel count to match [mainWav] and inserting a brief silence gap.
 */
internal fun stitchWavBytes(prefixWav: ByteArray, mainWav: ByteArray): StitchResult? {
    val first = parsePcm16Wav(prefixWav) ?: return null
    val second = parsePcm16Wav(mainWav) ?: return null
    val targetRate = second.sampleRate
    val targetChannels = second.channels

    val normalizedFirst = convertPcm(
        samples = first.pcm16,
        fromRate = first.sampleRate,
        fromChannels = first.channels,
        toRate = targetRate,
        toChannels = targetChannels,
    )
    val gapFrames = ((targetRate * GAP_MILLIS) / 1_000L).toInt()
    val gapSamples = ShortArray(gapFrames * targetChannels)

    val totalSamples = normalizedFirst.size + gapSamples.size + second.pcm16.size
    val totalDataBytes = totalSamples * 2
    val out = ByteArrayOutputStream(WAV_HEADER_SIZE + totalDataBytes)
    writeWavHeader(out, targetRate, targetChannels, totalDataBytes)
    writeShortsLe(out, normalizedFirst)
    writeShortsLe(out, gapSamples)
    writeShortsLe(out, second.pcm16)

    val totalFrames = totalSamples.toLong() / targetChannels.coerceAtLeast(1)
    val duration = Duration.ofMillis((totalFrames * 1_000L) / targetRate)
    return StitchResult(wavBytes = out.toByteArray(), duration = duration)
}

/**
 * Replaces [recordingFile] in [store] with the stitched WAV of [screeningFile] + [recordingFile].
 * Keeps the exact [recordingFile] ref so existing DB rows and AfterCallWork jobs stay valid.
 */
internal fun stitchSealedRecordings(
    store: EncryptedMediaStore,
    screeningFile: FileRef,
    recordingFile: FileRef,
): Duration? {
    val prefixBytes = store.read(screeningFile)?.use(InputStream::readBytes) ?: return null
    val mainBytes = store.read(recordingFile)?.use(InputStream::readBytes) ?: return null
    val stitched = stitchWavBytes(prefixBytes, mainBytes) ?: return null
    if (!store.delete(recordingFile)) return null
    return try {
        store.write(recordingFile).use { out ->
            out.write(stitched.wavBytes)
            out.flush()
        }
        stitched.duration
    } catch (_: Exception) {
        // Restore original post-answer audio if writing the merged file fails.
        runCatching {
            store.delete(recordingFile)
            store.write(recordingFile).use { it.write(mainBytes) }
        }
        null
    }
}

private fun convertPcm(
    samples: ShortArray,
    fromRate: Int,
    fromChannels: Int,
    toRate: Int,
    toChannels: Int,
): ShortArray {
    val inFrames = samples.size / fromChannels.coerceAtLeast(1)
    if (inFrames == 0) return ShortArray(0)
    val outFrames = if (fromRate == toRate) {
        inFrames
    } else {
        ((inFrames.toLong() * toRate) / fromRate).toInt().coerceAtLeast(1)
    }
    val out = ShortArray(outFrames * toChannels)
    val step = if (outFrames <= 1) 0.0 else (inFrames - 1).toDouble() / (outFrames - 1).toDouble()

    for (f in 0 until outFrames) {
        val srcPos = if (fromRate == toRate) f.toDouble() else f * step
        val i0 = srcPos.toInt().coerceIn(0, inFrames - 1)
        val i1 = (i0 + 1).coerceAtMost(inFrames - 1)
        val frac = srcPos - i0
        for (ch in 0 until toChannels) {
            val sample: Short = when {
                ch < fromChannels -> {
                    val s0 = samples[i0 * fromChannels + ch].toDouble()
                    val s1 = samples[i1 * fromChannels + ch].toDouble()
                    (s0 + (s1 - s0) * frac).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                }
                else -> 0 // Mono screening audio stays on channel 0 (Caller); channel 1 (Me) stays silent.
            }
            out[f * toChannels + ch] = sample
        }
    }
    return out
}

private fun writeWavHeader(out: OutputStream, sampleRate: Int, channels: Int, dataBytes: Int) {
    val byteRate = sampleRate * channels * 2
    val blockAlign = channels * 2
    val header = ByteBuffer.allocate(WAV_HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN)
    header.put("RIFF".toByteArray(Charsets.US_ASCII))
    header.putInt(36 + dataBytes)
    header.put("WAVE".toByteArray(Charsets.US_ASCII))
    header.put("fmt ".toByteArray(Charsets.US_ASCII))
    header.putInt(16) // PCM fmt chunk size
    header.putShort(1) // PCM format
    header.putShort(channels.toShort())
    header.putInt(sampleRate)
    header.putInt(byteRate)
    header.putShort(blockAlign.toShort())
    header.putShort(16) // bits per sample
    header.put("data".toByteArray(Charsets.US_ASCII))
    header.putInt(dataBytes)
    out.write(header.array())
}

private fun writeShortsLe(out: OutputStream, samples: ShortArray) {
    val bytes = ByteArray(samples.size * 2)
    ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(samples)
    out.write(bytes)
}
