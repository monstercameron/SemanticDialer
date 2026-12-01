// The app's files as one: recordings and messages are kept encrypted, everything else is plain.

package dev.smartdialer.data

import dev.smartdialer.domain.export.ExportMedia
import dev.smartdialer.domain.export.MediaKind
import dev.smartdialer.model.FileRef
import dev.smartdialer.platform.audio.store.RecordingFiles
import dev.smartdialer.storage.db.MediaFiles
import java.io.InputStream
import java.io.OutputStream

/** How the names of the encrypted files start. */
private const val SEALED_PREFIX = "sealed-"

/** Whether [file] names one of the encrypted sound files. */
internal fun isSealed(file: FileRef): Boolean = file.value.startsWith(SEALED_PREFIX)

/**
 * What saved data and the export file use for files. Sound that storage names is opened and removed
 * through [sealed], which decrypts it, so that the export file holds the sound itself and an
 * imported recording is encrypted again with this phone's key. Everything else is [plain].
 */
internal class AppMedia<P>(private val plain: P, private val sealed: RecordingFiles) :
    MediaFiles,
    ExportMedia where P : MediaFiles, P : ExportMedia {
    override fun delete(file: FileRef): Boolean = if (isSealed(file)) sealed.delete(file) else plain.delete(file)

    override fun size(file: FileRef): Long? = if (isSealed(file)) sealed.size(file) else plain.size(file)

    override fun read(file: FileRef): InputStream? = if (isSealed(file)) sealed.read(file) else plain.read(file)

    override fun newFile(kind: MediaKind): FileRef = when (kind) {
        MediaKind.Recording, MediaKind.Message -> sealed.newFile(kind)
        MediaKind.Portrait, MediaKind.Ringtone, MediaKind.Greeting -> plain.newFile(kind)
    }

    override fun write(file: FileRef): OutputStream = if (isSealed(file)) sealed.write(file) else plain.write(file)
}
