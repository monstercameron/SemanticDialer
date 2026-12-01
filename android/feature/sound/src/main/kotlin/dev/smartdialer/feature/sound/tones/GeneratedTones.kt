// The app's own tones as files that the phone's player can open.

package dev.smartdialer.feature.sound.tones

import dev.smartdialer.feature.sound.device.BuiltInAudio
import dev.smartdialer.model.ToneId
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Raise this when a tune or the synthesizer changes, so that the files on phones are made anew. */
private const val VERSION = 1

private const val HEADER_BYTES = 44
private const val BYTES_PER_SAMPLE = 2
private const val BITS_PER_SAMPLE = 16
private const val FORMAT_BYTES = 16
private const val PCM: Short = 1
private const val CHANNELS: Short = 1

/** [samples] as a mono 16-bit WAV file of [SAMPLE_RATE]. */
internal fun wavOf(samples: ShortArray): ByteArray {
    val data = samples.size * BYTES_PER_SAMPLE
    val wav = ByteBuffer.allocate(HEADER_BYTES + data).order(ByteOrder.LITTLE_ENDIAN)
    wav.put("RIFF".toByteArray(Charsets.US_ASCII))
    // The length of what follows this number.
    wav.putInt(HEADER_BYTES - 8 + data)
    wav.put("WAVEfmt ".toByteArray(Charsets.US_ASCII))
    wav.putInt(FORMAT_BYTES)
    wav.putShort(PCM)
    wav.putShort(CHANNELS)
    wav.putInt(SAMPLE_RATE)
    wav.putInt(SAMPLE_RATE * BYTES_PER_SAMPLE)
    wav.putShort(BYTES_PER_SAMPLE.toShort())
    wav.putShort(BITS_PER_SAMPLE.toShort())
    wav.put("data".toByteArray(Charsets.US_ASCII))
    wav.putInt(data)
    wav.asShortBuffer().put(samples)
    return wav.array()
}

/** Held while a file is written, so that a preview and a call never write the same one at once. */
private val writing = Any()

/** [BuiltInAudio] that makes each tone's file in [folder] the first time it is asked for. */
internal class GeneratedTones(private val folder: File, private val io: CoroutineDispatcher) : BuiltInAudio {
    override suspend fun uri(id: ToneId): String? {
        val tune = tuneOf(id) ?: return null
        return withContext(io) { file(id, tune)?.toURI()?.toString() }
    }

    /** The finished file of [tune], or null when it cannot be written. */
    private fun file(id: ToneId, tune: Tune): File? = synchronized(writing) {
        val target = File(folder, "${id.value}-v$VERSION.wav")
        val length = HEADER_BYTES + tune.samples.toLong() * BYTES_PER_SAMPLE
        if (target.isFile && target.length() == length) return target
        // Written beside it first, so that a file with this name is always whole.
        val part = File(folder, "${target.name}.part")
        try {
            folder.mkdirs()
            part.writeBytes(wavOf(tune.render()))
            target.delete()
            target.takeIf { part.renameTo(target) }
        } catch (_: IOException) {
            // A full phone, for one. The caller rings with another sound.
            null
        } finally {
            part.delete()
        }
    }
}
