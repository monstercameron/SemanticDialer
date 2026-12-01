package dev.smartdialer.voicemail

import android.content.ContentResolver
import dev.smartdialer.androiddata.voicemail.voicemailAudioUri
import dev.smartdialer.engine.speech.stt.RecordingOpener
import dev.smartdialer.engine.speech.stt.decodedRecording
import java.io.IOException

/**
 * The sound of the phone's voicemail as the transcriber reads it, which Android opens only for the
 * default phone app. It is decoded in memory and no copy is made. Everything else is [others]'.
 */
internal fun voicemailSounds(resolver: ContentResolver, others: RecordingOpener): RecordingOpener =
    RecordingOpener { file ->
        val uri = voicemailAudioUri(file)
        if (uri == null) {
            others.open(file)
        } else {
            try {
                val descriptor = resolver.openFileDescriptor(uri, "r") ?: throw IOException("No voicemail sound.")
                descriptor.use { decodedRecording(it.fileDescriptor) }
            } catch (refused: RuntimeException) {
                // Refused, or the app that keeps it failed.
                throw IOException("The voicemail sound could not be opened.", refused)
            }
        }
    }
