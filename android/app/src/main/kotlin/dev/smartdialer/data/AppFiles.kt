// The files that saved data names, and the files the user picks.

package dev.smartdialer.data

import android.content.ContentResolver
import android.net.Uri
import dev.smartdialer.domain.export.ExportMedia
import dev.smartdialer.domain.export.MediaKind
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.SAMPLE_ID_PREFIX
import dev.smartdialer.storage.db.ImportSource
import dev.smartdialer.storage.db.MediaFiles
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/** The folder of `data:android`'s portrait copies, and how it names them. */
private const val PORTRAIT_PREFIX = "portrait/"
private const val PORTRAIT_FOLDER = "portraits"

/** Its mark on a copy that may belong to nobody. */
private const val PENDING = ".pending"

private const val MEDIA = "media"

private val plainName = Regex("[A-Za-z0-9][A-Za-z0-9._-]*")

/**
 * How a [FileRef] of real data is opened. It is either `portrait/<name>`, a file in the portrait
 * folder, or `media/<kind>/<name>`, a path inside the app's private files, which is also what the
 * records player opens. Anything else names no file of the app, and nothing outside these two
 * folders is ever read, written or removed.
 */
internal class AppFiles(private val filesDir: File) :
    MediaFiles,
    ExportMedia {
    /** Where [file] is, whether or not it exists, or null for a name that is none of the app's. */
    fun path(file: FileRef): File? {
        val value = file.value
        if (value.startsWith(SAMPLE_ID_PREFIX)) return null
        val parts = value.split('/')
        if (!parts.all(plainName::matches)) return null
        return when {
            value.startsWith(PORTRAIT_PREFIX) && parts.size == 2 -> File(File(filesDir, PORTRAIT_FOLDER), parts[1])
            parts.size == 3 && parts[0] == MEDIA -> File(filesDir, value)
            else -> null
        }
    }

    /** The existing file, or null. */
    fun find(file: FileRef): File? = path(file)?.takeIf { it.isFile }

    override fun delete(file: FileRef): Boolean {
        // A name that is none of the app's has nothing to remove.
        val found = path(file) ?: return true
        val gone = found.delete() || !found.exists()
        if (gone) File(found.path + PENDING).delete()
        return gone
    }

    override fun size(file: FileRef): Long? = find(file)?.length()

    override fun read(file: FileRef): InputStream? = find(file)?.inputStream()

    override fun newFile(kind: MediaKind): FileRef {
        val name = "${UUID.randomUUID()}.bin"
        return FileRef(
            if (kind == MediaKind.Portrait) PORTRAIT_PREFIX + name else "$MEDIA/${kind.name.lowercase()}/$name",
        )
    }

    override fun write(file: FileRef): OutputStream {
        val target = requireNotNull(path(file)) { "Not a file of the app." }
        target.parentFile?.mkdirs()
        return target.outputStream()
    }
}

/**
 * Opens the files the user picked. Only `content:` addresses, which another app hands over: a file
 * address could point into this app's own data.
 */
internal class PickedFileSource(private val resolver: ContentResolver) : ImportSource {
    override fun open(file: FileRef): InputStream? {
        val address = Uri.parse(file.value)
        return if (address.scheme == ContentResolver.SCHEME_CONTENT) resolver.openInputStream(address) else null
    }
}
