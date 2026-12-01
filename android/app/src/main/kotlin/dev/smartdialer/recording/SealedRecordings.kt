// Playing an encrypted recording: it is decrypted in memory as the player reads it.

package dev.smartdialer.recording

import android.media.MediaDataSource
import dev.smartdialer.data.isSealed
import dev.smartdialer.feature.records.SealedAudio
import dev.smartdialer.model.FileRef
import dev.smartdialer.platform.audio.store.CALL_AUDIO_FOLDER
import dev.smartdialer.platform.audio.store.EncryptedMediaStore
import dev.smartdialer.platform.audio.store.PlayableSound
import java.io.File
import java.io.IOException

internal class SealedRecordings(filesDir: File, private val store: EncryptedMediaStore) : SealedAudio {
    private val folder = File(filesDir, CALL_AUDIO_FOLDER)

    override fun find(audio: FileRef): File? =
        audio.takeIf { isSealed(it) && store.owns(it) }?.let { File(folder, it.value) }?.takeIf { it.isFile }

    override fun open(file: File): MediaDataSource? {
        if (file.parentFile != folder) return null
        val sound = try {
            store.playable(FileRef(file.name))
        } catch (_: IOException) {
            null
        }
        return sound?.let(::Source)
    }

    private class Source(private val sound: PlayableSound) : MediaDataSource() {
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int =
            sound.read(position, buffer, offset, size)

        override fun getSize(): Long = sound.size

        override fun close() = sound.close()
    }
}
