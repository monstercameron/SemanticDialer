package dev.smartdialer.engine.speech.models

import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.domain.speech.DeleteResult
import dev.smartdialer.domain.speech.ImportProgress
import dev.smartdialer.domain.speech.ImportRejection
import dev.smartdialer.domain.speech.ImportResult
import dev.smartdialer.domain.speech.ModelStore
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.ModelId
import dev.smartdialer.model.ModelInfo
import dev.smartdialer.model.ModelKind
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * Keeps imported models in folders under [root], one for each model of the [catalog].
 *
 * Only a file whose size and SHA-256 match the catalog is ever kept. A model is copied into a
 * `.partial` folder, which gets its real name in one step once every file has passed. The earlier
 * copy stays until then. Whatever an interrupted run left behind is cleared before first use.
 *
 * Make one for each [root], in one process: that clearing would remove another's running import.
 * Other readers use [InstalledModels].
 *
 * [inUse] names the kinds of model loaded now, such as `ModelCoordinator.loaded`.
 */
class FileModelStore(
    private val root: File,
    private val picked: PickedFiles,
    private val space: StorageSpace,
    private val time: TimeSource,
    private val dispatchers: AppDispatchers,
    private val inUse: () -> Set<ModelKind>,
    private val catalog: ModelCatalog = ModelCatalog.builtIn,
    private val chunkBytes: Int = 1 shl 20,
) : ModelStore {
    private val installed = InstalledModels(root, catalog)
    private val state = MutableStateFlow<List<ModelInfo>?>(null)
    private val startLock = Mutex()

    /** Imports and deletes of the same kind take turns. */
    private val locks = ModelKind.entries.associateWith { Mutex() }

    override fun models(): Flow<List<ModelInfo>> = flow {
        start()
        emitAll(state.filterNotNull())
    }

    override suspend fun import(
        sources: List<FileRef>,
        kind: ModelKind,
        onProgress: (ImportProgress) -> Unit,
    ): ImportResult {
        val model = catalog.forKind(kind) ?: return ImportResult.Rejected(ImportRejection.UnknownFiles)
        start()
        return locks.getValue(kind).withLock {
            withContext(dispatchers.io) { copyIn(model, sources, onProgress) }
        }
    }

    override suspend fun delete(id: ModelId): DeleteResult {
        val model = catalog.byId(id) ?: return DeleteResult.NotFound
        start()
        return locks.getValue(model.kind).withLock {
            withContext(dispatchers.io) { remove(model) }
        }
    }

    private suspend fun start() = startLock.withLock {
        if (state.value == null) {
            withContext(dispatchers.io) {
                catalog.models.forEach(::recover)
                publish()
            }
        }
    }

    /** Puts a model's folders in order after the process stopped in the middle of something. */
    private fun recover(model: CatalogModel) {
        installed.folder(model, PARTIAL).deleteRecursively()
        installed.folder(model, DELETED).deleteRecursively()
        val old = installed.folder(model, OLD)
        if (!old.exists()) return
        val current = installed.folder(model)
        // Without a current folder the replacement stopped halfway: the earlier copy comes back.
        if (current.exists()) old.deleteRecursively() else move(old, current)
    }

    @Synchronized
    private fun publish() {
        state.value = installed.list()
    }

    private suspend fun copyIn(
        model: CatalogModel,
        sources: List<FileRef>,
        onProgress: (ImportProgress) -> Unit,
    ): ImportResult {
        if (installed.info(model) != null && model.kind in inUse()) return rejected(ImportRejection.InUse)
        val files = try {
            picked.list(sources).groupBy { it.name }
        } catch (_: IOException) {
            return rejected(ImportRejection.Unreadable)
        } catch (_: SecurityException) {
            return rejected(ImportRejection.Unreadable)
        }

        // Names and sizes are checked for every file before anything is copied.
        if (model.files.none { it.name in files }) return rejected(ImportRejection.UnknownFiles)
        val missing = model.files.map { it.name }.filterNot { it in files }
        if (missing.isNotEmpty()) return rejected(ImportRejection.MissingFiles(missing))
        val candidates = model.files.associateWith { wanted ->
            files.getValue(wanted.name).filter { it.sizeBytes == null || it.sizeBytes == wanted.sizeBytes }
        }
        candidates.entries.firstOrNull { it.value.isEmpty() }?.let {
            return rejected(ImportRejection.DamagedFile(it.key.name))
        }

        val partial = installed.folder(model, PARTIAL)
        try {
            noRoom(model)?.let { return rejected(it) }
            partial.deleteRecursively()
            if (!partial.mkdirs()) throw IOException("Cannot make the folder for ${model.id.value}.")
            space.reserve(root, model.sizeBytes)
            var done = 0L
            onProgress(ImportProgress(done, model.sizeBytes))
            for ((wanted, choices) in candidates) {
                // Several picked files may share a name, such as the tokens.txt of two models.
                val found = choices.any { source ->
                    copy(source, File(partial, wanted.name), wanted) {
                        onProgress(ImportProgress(done + it, model.sizeBytes))
                    }
                }
                if (!found) return rejected(ImportRejection.DamagedFile(wanted.name))
                done += wanted.sizeBytes
            }
            write(File(partial, IMPORT_MARKER), time.now().toEpochMilli().toString())
            // The last moment to cancel: from here on the model is swapped in without a pause.
            currentCoroutineContext().ensureActive()
            return swapIn(model, partial)
        } catch (_: IOException) {
            partial.deleteRecursively()
            return rejected(noRoom(model) ?: ImportRejection.Unreadable)
        } catch (_: SecurityException) {
            return rejected(ImportRejection.Unreadable)
        } finally {
            partial.deleteRecursively()
        }
    }

    /** The reason to give up if the disk lacks room for [model], or null. */
    private fun noRoom(model: CatalogModel): ImportRejection? = try {
        root.mkdirs()
        val available = space.availableBytes(root)
        ImportRejection.NotEnoughSpace(model.sizeBytes, available).takeIf { available < model.sizeBytes }
    } catch (_: IOException) {
        ImportRejection.Unreadable
    }

    /** Copies [source] to [target] and says whether it is the [wanted] file. */
    private suspend fun copy(source: PickedFile, target: File, wanted: CatalogFile, copied: (Long) -> Unit): Boolean {
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        source.open().use { input ->
            FileOutputStream(target).use { output ->
                val buffer = ByteArray(chunkBytes)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    // A longer file is wrong, and must not fill the disk.
                    if (total > wanted.sizeBytes) return false
                    digest.update(buffer, 0, count)
                    output.write(buffer, 0, count)
                    copied(total)
                }
                output.fd.sync()
            }
        }
        return total == wanted.sizeBytes && digest.digest().toHex() == wanted.sha256
    }

    private fun write(file: File, text: String) = FileOutputStream(file).use {
        it.write(text.toByteArray())
        it.fd.sync()
    }

    private fun swapIn(model: CatalogModel, partial: File): ImportResult {
        val replaced = installed.info(model) != null
        // It may have been loaded while the new copy was made.
        if (replaced && model.kind in inUse()) return rejected(ImportRejection.InUse)
        val current = installed.folder(model)
        val old = installed.folder(model, OLD)
        old.deleteRecursively()
        if (current.exists() && !move(current, old)) return rejected(ImportRejection.Unreadable)
        if (!move(partial, current)) {
            move(old, current)
            return rejected(ImportRejection.Unreadable)
        }
        old.deleteRecursively()
        publish()
        val info = installed.info(model) ?: return rejected(ImportRejection.Unreadable)
        return ImportResult.Imported(info, replaced)
    }

    private fun remove(model: CatalogModel): DeleteResult {
        if (installed.info(model) == null) return DeleteResult.NotFound
        if (model.kind in inUse()) return DeleteResult.InUse
        val trash = installed.folder(model, DELETED)
        trash.deleteRecursively()
        // Renaming first means the model is never seen half deleted.
        if (!move(installed.folder(model), trash)) return DeleteResult.Failed
        publish()
        return if (trash.deleteRecursively()) DeleteResult.Deleted else DeleteResult.Failed
    }

    private fun move(from: File, to: File): Boolean = try {
        Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE)
        true
    } catch (_: IOException) {
        false
    }

    private fun rejected(reason: ImportRejection) = ImportResult.Rejected(reason)

    // Catalog ids cannot end in these, since they never contain "~".
    private companion object {
        const val PARTIAL = "~partial"
        const val OLD = "~old"
        const val DELETED = "~deleted"
    }
}
