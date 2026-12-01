package dev.smartdialer.platform.audio.store

import android.content.Context
import dev.smartdialer.domain.export.ExportMedia
import dev.smartdialer.domain.export.MediaKind
import dev.smartdialer.model.FileRef
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/** The folder of encrypted sound, in the app's private files. */
const val CALL_AUDIO_FOLDER = "call-audio"

/** The app's encrypted sound files. Any number of these see the same files. Making one reads nothing. */
fun recordingFiles(context: Context): EncryptedMediaStore = EncryptedMediaStore(
    File(context.applicationContext.filesDir, CALL_AUDIO_FOLDER),
    KeystoreAudioKeyWrapper(),
)

/**
 * The files recordings are kept in: the storage's media contract, which export and import use, plus
 * removal, which the storage's own file remover calls.
 */
interface RecordingFiles : ExportMedia {
    /** True when the file is gone. False for a name these files did not issue. */
    fun delete(file: FileRef): Boolean
}

/**
 * [RecordingFiles] in one private directory, every file encrypted at rest. All functions block.
 * [read] gives what a cut-short file still holds; [isWhole] tells such a file apart.
 */
class EncryptedMediaStore internal constructor(private val directory: File, private val wrapper: AudioKeyWrapper) :
    RecordingFiles {
    /** Whether [file] is a name these files issued. */
    fun owns(file: FileRef): Boolean = NAME.matches(file.value)

    private fun existing(file: FileRef): File? =
        if (owns(file)) File(directory, file.value).takeIf { it.isFile } else null

    private fun open(file: FileRef): SealedFile? = existing(file)?.let { SealedFile(it, wrapper, file.value) }

    override fun size(file: FileRef): Long? = try {
        open(file)?.use { it.length }
    } catch (_: IOException) {
        null
    }

    override fun read(file: FileRef): InputStream? = open(file)?.stream()

    override fun newFile(kind: MediaKind): FileRef = FileRef("sealed-${kind.name.lowercase()}-${UUID.randomUUID()}")

    /** A file is written once. */
    override fun write(file: FileRef): OutputStream {
        require(owns(file)) { "Not a name from these files." }
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("No place to save sound.")
        val target = File(directory, file.value)
        if (!target.createNewFile()) throw IOException("The file already exists.")
        var made: OutputStream? = null
        val raw = FileOutputStream(target)
        try {
            made = SealedOutputStream(raw, wrapper, file.value, sync = { raw.fd.sync() })
            return made
        } finally {
            if (made == null) {
                raw.close()
                target.delete()
            }
        }
    }

    override fun delete(file: FileRef): Boolean {
        if (!owns(file)) return false
        val target = File(directory, file.value)
        return target.delete() || !target.exists()
    }

    /** False when writing did not finish, such as after the app was stopped. */
    fun isWhole(file: FileRef): Boolean = try {
        open(file)?.use { it.whole } == true
    } catch (_: IOException) {
        false
    }

    /** A stored recording read by side and place, or null when it is gone. Close it. */
    fun recording(file: FileRef): RecordedSound? {
        val sealed = open(file) ?: return null
        var sound: RecordedSound? = null
        try {
            sound = RecordedSound(sealed)
            return sound
        } finally {
            if (sound == null) sealed.close()
        }
    }

    /** A stored recording as one mono WAV for a player, or null when it is gone. Close it. */
    fun playable(file: FileRef): PlayableSound? = recording(file)?.let(::PlayableSound)

    private companion object {
        val NAME = Regex("sealed-(portrait|ringtone|greeting|recording|message)-[0-9a-f-]{36}")
    }
}
