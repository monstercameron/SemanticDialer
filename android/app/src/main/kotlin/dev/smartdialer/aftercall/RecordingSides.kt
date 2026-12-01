// One side of a stored recording, as the transcriber reads it. The file is opened and decrypted in
// memory; no plain copy is ever made.

package dev.smartdialer.aftercall

import dev.smartdialer.engine.speech.stt.RecordingAudio
import dev.smartdialer.engine.speech.stt.RecordingOpener
import dev.smartdialer.model.FileRef
import dev.smartdialer.platform.audio.store.RecordedSound
import java.io.IOException

private const val SIDE_MARK = '#'

/** Names the side kept in [channel] of the recording [audio]. */
internal fun sideOf(audio: FileRef, channel: Int): FileRef = FileRef("${audio.value}$SIDE_MARK$channel")

/** The recording and channel that [side] names, or null for a name that is none. */
internal fun parseSide(side: FileRef): Pair<FileRef, Int>? {
    val channel = side.value.substringAfterLast(SIDE_MARK, "").toIntOrNull() ?: return null
    return FileRef(side.value.substringBeforeLast(SIDE_MARK)) to channel
}

/** Opens sides of the recordings that [recording] finds. */
internal fun recordingSides(recording: (FileRef) -> RecordedSound?): RecordingOpener = RecordingOpener { side ->
    val (audio, channel) = parseSide(side) ?: throw IOException("Not a side of a recording.")
    val sound = recording(audio) ?: throw IOException("The recording is gone.")
    if (channel !in 0 until sound.channels) {
        sound.close()
        throw IOException("The recording lacks that side.")
    }
    object : RecordingAudio {
        override val sampleRate = sound.sampleRate
        override val frameCount = sound.frameCount

        override fun read(firstFrame: Long, into: FloatArray, count: Int) = sound.read(channel, firstFrame, into, count)

        override fun close() = sound.close()
    }
}
