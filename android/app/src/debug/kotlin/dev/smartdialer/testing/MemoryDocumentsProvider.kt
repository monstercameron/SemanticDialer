package dev.smartdialer.testing

import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import java.io.File
import java.io.FileNotFoundException
import java.util.concurrent.ConcurrentHashMap

/**
 * A real Android document provider (a [DocumentsProvider] reached through the framework, as the
 * system file picker's providers are) that keeps its files in one folder of the test app. Documents
 * whose name starts with [UNWRITABLE] refuse to be opened for writing, and those that start with
 * [UNREADABLE] refuse to be opened for reading, which is how the tests make a provider fail.
 */
class MemoryDocumentsProvider : DocumentsProvider() {
    private val folder: File by lazy { File(checkNotNull(context).cacheDir, "documents").also { it.mkdirs() } }

    override fun onCreate(): Boolean = true

    override fun queryRoots(projection: Array<out String>?): Cursor = MatrixCursor(projection ?: ROOT_COLUMNS).apply {
        newRow()
            .add(Root.COLUMN_ROOT_ID, ROOT)
            .add(Root.COLUMN_DOCUMENT_ID, ROOT)
            .add(Root.COLUMN_TITLE, "Test documents")
            .add(Root.COLUMN_FLAGS, Root.FLAG_SUPPORTS_CREATE)
            .add(Root.COLUMN_ICON, android.R.drawable.ic_menu_save)
    }

    private fun file(id: String): File = if (id == ROOT) folder else File(folder, id.removePrefix("$ROOT/"))

    private fun row(cursor: MatrixCursor, id: String) {
        val file = file(id)
        if (id != ROOT && !file.exists()) throw FileNotFoundException(id)
        val writable = !file.name.startsWith(UNWRITABLE)
        cursor.newRow()
            .add(Document.COLUMN_DOCUMENT_ID, id)
            .add(Document.COLUMN_DISPLAY_NAME, if (id == ROOT) "Test documents" else file.name)
            .add(Document.COLUMN_SIZE, if (file.isFile) file.length() else null)
            .add(Document.COLUMN_LAST_MODIFIED, file.lastModified())
            .add(
                Document.COLUMN_MIME_TYPE,
                when {
                    id == ROOT -> Document.MIME_TYPE_DIR
                    file.extension == "vcf" -> "text/x-vcard"
                    else -> MIME
                },
            )
            .add(
                Document.COLUMN_FLAGS,
                if (id == ROOT) {
                    Document.FLAG_DIR_SUPPORTS_CREATE
                } else {
                    Document.FLAG_SUPPORTS_DELETE or (if (writable) Document.FLAG_SUPPORTS_WRITE else 0)
                },
            )
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor =
        MatrixCursor(projection ?: DOCUMENT_COLUMNS).also { row(it, documentId) }

    override fun queryChildDocuments(
        parentDocumentId: String,
        projection: Array<out String>?,
        sortOrder: String?,
    ): Cursor = MatrixCursor(projection ?: DOCUMENT_COLUMNS).also { cursor ->
        folder.listFiles().orEmpty().sortedBy { it.name }.forEach { row(cursor, "$ROOT/${it.name}") }
    }

    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        // As the system does, a name that is taken gets a number.
        var name = displayName
        var n = 1
        while (File(folder, name).exists()) name = "${displayName.substringBeforeLast('.')} (${n++})"
        check(File(folder, name).createNewFile()) { "Could not make $name" }
        return "$ROOT/$name"
    }

    override fun deleteDocument(documentId: String) {
        if (!file(documentId).delete()) throw FileNotFoundException(documentId)
    }

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        val file = file(documentId)
        if (!file.exists()) throw FileNotFoundException(documentId)
        val writing = mode.any { it == 'w' }
        if (writing && file.name.startsWith(UNWRITABLE)) throw FileNotFoundException("Read only: ${file.name}")
        if (!writing && file.name.startsWith(UNREADABLE)) throw FileNotFoundException("Unreadable: ${file.name}")
        if (!writing) blockedReads.remove(documentId)?.let { return it }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))
    }

    companion object {
        const val AUTHORITY = "dev.smartdialer.test.documents"
        const val UNWRITABLE = "unwritable-"
        const val UNREADABLE = "unreadable-"

        /** A picker result whose first read waits until the test closes the other end of its pipe. */
        val blockedReads = ConcurrentHashMap<String, ParcelFileDescriptor>()

        private const val ROOT = "root"
        private const val MIME = "application/octet-stream"
        private val ROOT_COLUMNS = arrayOf(
            Root.COLUMN_ROOT_ID,
            Root.COLUMN_DOCUMENT_ID,
            Root.COLUMN_TITLE,
            Root.COLUMN_FLAGS,
            Root.COLUMN_ICON,
        )
        private val DOCUMENT_COLUMNS = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_SIZE,
            Document.COLUMN_LAST_MODIFIED,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_FLAGS,
        )
    }
}
