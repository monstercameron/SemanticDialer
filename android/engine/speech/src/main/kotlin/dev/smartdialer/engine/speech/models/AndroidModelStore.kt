/*
 * The model store on a phone. Files come from the system file picker and are copied into the app's
 * own storage, which needs no permission and no network.
 */
package dev.smartdialer.engine.speech.models

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.OpenableColumns
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.ModelKind
import java.io.File
import java.io.IOException
import java.io.InputStream

/** Where imported models are kept. Android leaves this folder out of backups. */
fun modelsDirectory(context: Context): File = File(context.noBackupFilesDir, "models")

/** The models imported on this phone, for processes that only read them. */
fun installedModels(context: Context): InstalledModels = InstalledModels(modelsDirectory(context))

/**
 * The model store of this app; make one, in the main process. Each [FileRef] given to its `import`
 * is the text of a `content:` address from the system picker: `ACTION_OPEN_DOCUMENT` for files, or
 * `ACTION_OPEN_DOCUMENT_TREE` for a folder. [inUse] is `ModelCoordinator.loaded`.
 *
 * Importing takes minutes for a large model, so run it where Android will not stop it, such as a
 * foreground service. Installed tests can supply an isolated [root] and a small [catalog].
 */
fun androidModelStore(
    context: Context,
    time: TimeSource,
    dispatchers: AppDispatchers,
    root: File = modelsDirectory(context),
    catalog: ModelCatalog = ModelCatalog.builtIn,
    inUse: () -> Set<ModelKind>,
): FileModelStore = FileModelStore(
    root = root,
    picked = ContentPickedFiles(context.applicationContext.contentResolver),
    space = AndroidStorageSpace(context.getSystemService(StorageManager::class.java)),
    time = time,
    dispatchers = dispatchers,
    inUse = inUse,
    catalog = catalog,
)

private class AndroidStorageSpace(private val storage: StorageManager) : StorageSpace {
    override fun availableBytes(directory: File): Long = storage.getAllocatableBytes(storage.getUuidForPath(directory))

    override fun reserve(directory: File, bytes: Long) = storage.allocateBytes(storage.getUuidForPath(directory), bytes)
}

/** How many folders deep a picked folder is searched, and how many entries at most. */
private const val MAX_DEPTH = 3
private const val MAX_ENTRIES = 2_000

private class ContentPickedFiles(private val resolver: ContentResolver) : PickedFiles {
    override fun list(sources: List<FileRef>): List<PickedFile> = asReading {
        val found = mutableListOf<PickedFile>()
        for (source in sources) {
            val uri = Uri.parse(source.value)
            // Never a file path, which could name the app's own files.
            if (uri.scheme != ContentResolver.SCHEME_CONTENT) throw IOException("Not a picked file.")
            // A picked folder is "tree/<id>"; a file inside one has more parts.
            if (DocumentsContract.isTreeUri(uri) && uri.pathSegments.size == 2) {
                addFolder(uri, DocumentsContract.getTreeDocumentId(uri), 1, found)
            } else {
                addFile(uri, found)
            }
        }
        found
    }

    private fun addFile(uri: Uri, found: MutableList<PickedFile>) {
        val columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val cursor = resolver.query(uri, columns, null, null, null) ?: throw IOException("No answer.")
        cursor.use {
            if (!it.moveToFirst()) throw IOException("The file is gone.")
            val name = it.getString(0) ?: return
            found += picked(name, if (it.isNull(1)) null else it.getLong(1), uri)
        }
    }

    private fun addFolder(tree: Uri, id: String, depth: Int, found: MutableList<PickedFile>) {
        val columns = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE,
        )
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
        val cursor = resolver.query(children, columns, null, null, null) ?: throw IOException("No answer.")
        val folders = mutableListOf<String>()
        cursor.use {
            while (it.moveToNext() && found.size < MAX_ENTRIES) {
                val child = it.getString(0) ?: continue
                if (it.getString(2) == Document.MIME_TYPE_DIR) {
                    folders += child
                } else {
                    val name = it.getString(1) ?: continue
                    val uri = DocumentsContract.buildDocumentUriUsingTree(tree, child)
                    found += picked(name, if (it.isNull(3)) null else it.getLong(3), uri)
                }
            }
        }
        if (depth < MAX_DEPTH) {
            folders.forEach { if (found.size < MAX_ENTRIES) addFolder(tree, it, depth + 1, found) }
        }
    }

    private fun picked(name: String, size: Long?, uri: Uri) = PickedFile(name, size) {
        asReading<InputStream> { resolver.openInputStream(uri) ?: throw IOException("Cannot open the file.") }
    }

    /** File providers are other apps, which may fail in any way: report each as an unreadable file. */
    private fun <T> asReading(read: () -> T): T = try {
        read()
    } catch (failed: RuntimeException) {
        throw IOException("The file provider failed.", failed)
    }
}
