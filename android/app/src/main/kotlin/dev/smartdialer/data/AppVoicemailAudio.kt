package dev.smartdialer.data

import android.content.ContentResolver
import android.media.MediaDataSource
import android.os.ParcelFileDescriptor
import dev.smartdialer.androiddata.voicemail.voicemailAudioUri
import dev.smartdialer.feature.records.SealedAudio
import dev.smartdialer.model.FileRef
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/** Stands before a voicemail's reference to make the "file" the player asks to have opened. */
private const val VOICEMAIL_FOLDER = "phone-voicemail"

/**
 * The sound of the phone's voicemail for the records player, which Android opens only for the
 * default phone app. Everything else is [others]'. No copy of the sound is made.
 */
internal class AppVoicemailAudio(private val resolver: ContentResolver, private val others: SealedAudio) : SealedAudio {
    override fun find(audio: FileRef): File? =
        if (voicemailAudioUri(audio) != null) File(VOICEMAIL_FOLDER, audio.value) else others.find(audio)

    override fun open(file: File): MediaDataSource? {
        if (file.parent != VOICEMAIL_FOLDER) return others.open(file)
        val uri = voicemailAudioUri(FileRef(file.name)) ?: return null
        val descriptor = try {
            resolver.openFileDescriptor(uri, "r")
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            // Refused, or the app that keeps it failed. The player then says it cannot play it.
            null
        } ?: return null
        return DescriptorSound(descriptor)
    }
}

/** The sound behind [descriptor], which is closed with this. */
private class DescriptorSound(private val descriptor: ParcelFileDescriptor) : MediaDataSource() {
    private val stream = FileInputStream(descriptor.fileDescriptor)

    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int =
        readSound(stream.channel, position, buffer, offset, size)

    override fun getSize(): Long = descriptor.statSize

    override fun close() {
        stream.close()
        descriptor.close()
    }
}

/** As `MediaDataSource.readAt` asks: how many bytes were read, or -1 at the end. */
internal fun readSound(channel: FileChannel, position: Long, buffer: ByteArray, offset: Int, size: Int): Int =
    if (size == 0) 0 else channel.read(ByteBuffer.wrap(buffer, offset, size), position)
