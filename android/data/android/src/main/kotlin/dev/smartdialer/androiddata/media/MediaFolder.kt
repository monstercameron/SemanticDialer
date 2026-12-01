package dev.smartdialer.androiddata.media

import dev.smartdialer.model.FileRef
import java.io.File
import java.io.IOException
import java.util.UUID

private const val PENDING = ".pending"
private const val PART = ".part"
private val mediaName = Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}\\.[a-z0-9]{3,4}")

/**
 * The folder of copied files, and the only code that names, resolves or removes them. A [FileRef]
 * is [prefix] and a random file name, which says nothing about whose picture it is.
 *
 * A file that may belong to nobody carries a pending mark: one just copied and not yet saved, and
 * one about to be replaced or removed. [sweep] deletes only marked files that nothing refers to, so
 * that a file kept by something that cannot be read is never lost.
 *
 * An [ephemeral] folder, for sample data kept only in memory, is emptied when first used.
 */
internal class MediaFolder(
    private val directory: File,
    private val prefix: String,
    private val ephemeral: Boolean = false,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private var opened = false

    @Synchronized
    private fun open(): File {
        if (!opened) {
            if (ephemeral) directory.listFiles()?.forEach { it.delete() }
            opened = true
        }
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("The media folder cannot be made.")
        return directory
    }

    /** A new, unused path for a copy in progress. */
    fun newPart(): File = File(open(), "${UUID.randomUUID()}$PART")

    /** Gives the finished [part] its lasting name, marked as pending, and returns its reference. */
    fun keep(part: File, extension: String): FileRef {
        val name = "${UUID.randomUUID()}.$extension"
        require(mediaName.matches(name)) { "Not a media extension: $extension" }
        // Marked before it exists under its name, so that it is never there unmarked.
        val marker = mark(name)
        if (!part.renameTo(File(open(), name))) {
            marker.delete()
            throw IOException("The copy cannot be kept.")
        }
        return FileRef(prefix + name)
    }

    /** The existing file [ref] names, or null for one that is gone or was not issued by this folder. */
    fun find(ref: FileRef): File? = nameOf(ref)?.let { File(open(), it) }?.takeIf { it.isFile }

    private fun nameOf(ref: FileRef): String? =
        ref.value.takeIf { it.startsWith(prefix) }?.removePrefix(prefix)?.takeIf { mediaName.matches(it) }

    private fun mark(name: String): File {
        val marker = File(open(), name + PENDING)
        marker.createNewFile()
        marker.setLastModified(now())
        return marker
    }

    /** Marks a file that is about to lose its owner. */
    fun markPending(ref: FileRef) {
        if (find(ref) != null) nameOf(ref)?.let(::mark)
    }

    /** Removes the mark of a file that something now refers to. */
    fun settle(ref: FileRef) {
        val name = nameOf(ref) ?: return
        File(open(), name + PENDING).delete()
    }

    /** Deletes a file and its mark. Does nothing for a reference that is not this folder's. */
    fun delete(ref: FileRef) {
        val name = nameOf(ref) ?: return
        val file = File(open(), name)
        // The mark stays when the file cannot be deleted, so that a later sweep tries again.
        if (file.delete() || !file.exists()) File(open(), name + PENDING).delete()
    }

    /**
     * Cleans up after replaced files and interrupted copies: marked files not in [referenced] are
     * deleted and unfinished copies removed, once older than [graceMillis]. The age protects work
     * still in progress.
     */
    fun sweep(referenced: Set<FileRef>, graceMillis: Long = GRACE_MILLIS) {
        val old = open().listFiles().orEmpty().filter { now() - it.lastModified() >= graceMillis }
        old.filter { it.name.endsWith(PART) }.forEach { it.delete() }
        old.filter { it.name.endsWith(PENDING) }.forEach { marker ->
            val ref = FileRef(prefix + marker.name.removeSuffix(PENDING))
            if (ref in referenced) settle(ref) else delete(ref)
        }
    }

    companion object {
        const val GRACE_MILLIS: Long = 60 * 60 * 1000
    }
}
