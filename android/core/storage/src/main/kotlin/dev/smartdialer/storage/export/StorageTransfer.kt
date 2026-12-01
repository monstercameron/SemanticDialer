package dev.smartdialer.storage.export

import dev.smartdialer.domain.export.ApplyResult
import dev.smartdialer.domain.export.DamagedExportException
import dev.smartdialer.domain.export.DataTransfer
import dev.smartdialer.domain.export.ExportContents
import dev.smartdialer.domain.export.ExportFormat
import dev.smartdialer.domain.export.ExportInputStream
import dev.smartdialer.domain.export.ExportMedia
import dev.smartdialer.domain.export.ExportOptions
import dev.smartdialer.domain.export.ExportOutputStream
import dev.smartdialer.domain.export.ExportResult
import dev.smartdialer.domain.export.ImportMode
import dev.smartdialer.domain.export.LeftOut
import dev.smartdialer.domain.export.MediaKind
import dev.smartdialer.domain.export.NewerExportException
import dev.smartdialer.domain.export.NotAnExportException
import dev.smartdialer.domain.export.PendingImport
import dev.smartdialer.domain.export.ReadResult
import dev.smartdialer.domain.export.TransferFailure
import dev.smartdialer.domain.export.TransferProgress
import dev.smartdialer.domain.export.TransferStage
import dev.smartdialer.domain.export.UnreadableArea
import dev.smartdialer.domain.export.WrongPassphraseException
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.model.FileRef
import dev.smartdialer.storage.db.RealStorage
import dev.smartdialer.storage.db.long
import dev.smartdialer.storage.db.text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Export and import of this storage's data. [media] reaches the app's audio and picture files; the
 * storage's own MediaFiles must be able to remove the files it makes.
 */
fun RealStorage.dataTransfer(media: ExportMedia, time: TimeSource): DataTransfer =
    StorageTransfer(transferSource(), media, time)

/** The caller's stream failed, as opposed to the app's data or files. */
private class CallerStreamException(cause: IOException) : IOException(cause)

private fun <T> callers(block: () -> T): T = try {
    block()
} catch (e: IOException) {
    throw CallerStreamException(e)
}

private class CallerInput(private val inner: InputStream) : InputStream() {
    override fun read(): Int = callers { inner.read() }

    override fun read(b: ByteArray, off: Int, len: Int): Int = callers { inner.read(b, off, len) }
}

private class CallerOutput(private val inner: OutputStream) : OutputStream() {
    override fun write(b: Int) = callers { inner.write(b) }

    override fun write(b: ByteArray, off: Int, len: Int) = callers { inner.write(b, off, len) }

    override fun flush() = callers { inner.flush() }
}

/** @param iterations lowered only by tests */
internal class StorageTransfer(
    private val source: TransferSource,
    private val media: ExportMedia,
    private val time: TimeSource,
    private val iterations: Int = ExportFormat.DEFAULT_ITERATIONS,
    private val chunkBytes: Int = ExportFormat.DEFAULT_CHUNK_BYTES,
) : DataTransfer {
    private val core = source.core

    // ---- Export -------------------------------------------------------------------------------

    override suspend fun export(
        output: OutputStream,
        passphrase: CharArray,
        options: ExportOptions,
        onProgress: (TransferProgress) -> Unit,
    ): ExportResult {
        require(passphrase.isNotEmpty()) { "A passphrase is needed." }
        return try {
            withContext(core.dispatchers.io) { writeFile(output, passphrase, options, onProgress) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: CallerStreamException) {
            ExportResult.Failed(TransferFailure.Stream)
        } catch (_: Exception) {
            ExportResult.Failed(TransferFailure.Storage)
        }
    }

    private suspend fun writeFile(
        output: OutputStream,
        passphrase: CharArray,
        options: ExportOptions,
        onProgress: (TransferProgress) -> Unit,
    ): ExportResult {
        onProgress(TransferProgress(TransferStage.Preparing))
        var blocked = emptySet<UnreadableArea>()
        val snapshot = core.readBetweenWrites {
            blocked = source.blockedAreas()
            if (blocked.isEmpty()) source.snapshot() else null
        } ?: return ExportResult.Blocked(blocked)
        val (wanted, refused) = snapshot.bundle.sendable(options)
        val files = wanted.files().distinct()
        val total = files.sumOf { (file, _) -> media.size(file) ?: 0L }
        currentCoroutineContext().ensureActive()
        val encrypted = ExportOutputStream(CallerOutput(output), passphrase, iterations, chunkBytes)
        val payload = PayloadWriter(encrypted)
        val createdAt = time.now()
        payload.manifest(Manifest(createdAt, options, total))

        val written = mutableMapOf<Pair<FileRef, MediaKind>, FileRef>()
        val buffer = ByteArray(DATA_FRAME_BYTES)
        var done = 0L
        onProgress(TransferProgress(TransferStage.Copying, 0, total))
        files.forEach { named ->
            currentCoroutineContext().ensureActive()
            val input = media.read(named.first) ?: return@forEach
            val id = "file-${written.size + 1}"
            input.use {
                payload.beginFile(id, named.second.name)
                var length = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = it.read(buffer)
                    if (read < 0) break
                    if (read == 0) continue
                    payload.data(buffer, read)
                    length += read
                    done += read
                    onProgress(TransferProgress(TransferStage.Copying, done, maxOf(total, done)))
                }
                payload.endFile(length)
            }
            written[named] = FileRef(id)
        }

        val bundle = wanted.mapFiles { file, kind -> written[file to kind] }
        bundle.records().forEach { (type, data) ->
            currentCoroutineContext().ensureActive()
            payload.record(type, data)
        }
        payload.end()
        currentCoroutineContext().ensureActive()
        encrypted.finish()
        return ExportResult.Done(
            ExportContents(createdAt, options, bundle.counts()),
            LeftOut(unreadable = snapshot.unreadable + refused, missingFiles = files.size - written.size),
        )
    }

    // ---- Import -------------------------------------------------------------------------------

    override suspend fun read(
        input: InputStream,
        passphrase: CharArray,
        onProgress: (TransferProgress) -> Unit,
    ): ReadResult {
        // The new files made so far.
        val staged = mutableListOf<FileRef>()
        var handedOver = false
        return try {
            val pending = withContext(core.dispatchers.io) { readFile(input, passphrase, staged, onProgress) }
            handedOver = true
            ReadResult.Ready(pending)
        } catch (e: CancellationException) {
            throw e
        } catch (_: NotAnExportException) {
            ReadResult.NotAnExport
        } catch (e: NewerExportException) {
            ReadResult.NewerVersion(e.version)
        } catch (_: WrongPassphraseException) {
            ReadResult.WrongPassphrase
        } catch (_: DamagedExportException) {
            ReadResult.Damaged
        } catch (_: CallerStreamException) {
            ReadResult.Failed(TransferFailure.Stream)
        } catch (_: Exception) {
            ReadResult.Failed(TransferFailure.Storage)
        } finally {
            if (!handedOver && staged.isNotEmpty()) release(staged)
        }
    }

    private suspend fun readFile(
        input: InputStream,
        passphrase: CharArray,
        staged: MutableList<FileRef>,
        onProgress: (TransferProgress) -> Unit,
    ): Pending {
        onProgress(TransferProgress(TransferStage.Preparing))
        val payload = PayloadReader(ExportInputStream(CallerInput(input), passphrase))
        val manifest = payload.manifest()
        val builder = BundleBuilder(source.settings.all)
        val kinds = mutableMapOf<String, MediaKind>()
        val files = mutableMapOf<String, FileRef>()
        val counts = mutableMapOf<String, Long>()
        var done = 0L
        onProgress(TransferProgress(TransferStage.Copying, 0, manifest.fileBytes))
        while (true) {
            currentCoroutineContext().ensureActive()
            val frame = payload.next()
            when (frame.type) {
                FrameType.FILE_BEGIN -> {
                    if (counts.isNotEmpty()) throw DamagedExportException("A file after the records.")
                    val fields = frame.fields()
                    val (id, kind) = readingFile { fields.text("id") to MediaKind.valueOf(fields.text("kind")) }
                    if (kinds.put(id, kind) != null) throw DamagedExportException("The same file twice.")
                    val file = stage(kind, staged)
                    files[id] = file
                    media.write(file).use { out ->
                        var length = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val next = payload.next()
                            if (next.type == FrameType.FILE_END) {
                                val end = next.fields()
                                if (readingFile { end.long("length") } != length) {
                                    throw DamagedExportException("A file has the wrong length.")
                                }
                                break
                            }
                            if (next.type != FrameType.FILE_DATA) throw DamagedExportException("A file is not ended.")
                            out.write(next.bytes)
                            length += next.bytes.size
                            done += next.bytes.size
                            onProgress(
                                TransferProgress(TransferStage.Copying, done, maxOf(manifest.fileBytes, done)),
                            )
                        }
                    }
                }

                FrameType.RECORD -> {
                    val (type, data) = payload.record(frame)
                    readingFile { builder.add(type, data) }
                    counts[type] = (counts[type] ?: 0L) + 1
                }

                FrameType.END -> {
                    payload.end(frame, kinds.size.toLong(), counts)
                    break
                }

                else -> throw DamagedExportException("A frame out of place.")
            }
        }
        val read = builder.build()
        readingFile { read.validate(manifest.options, kinds) }
        // From the names in the file to the names of the new files here.
        val bundle = read.mapFiles { file, _ -> files.getValue(file.value) }
        val contents = ExportContents(manifest.createdAt, manifest.options, bundle.counts())
        return Pending(bundle, contents, staged.toList())
    }

    /**
     * Names a new file and marks it for removal before anything is written to it, so that it does
     * not stay behind if the import never ends. While held, the mark is not acted on.
     */
    private suspend fun stage(kind: MediaKind, staged: MutableList<FileRef>): FileRef {
        val file = media.newFile(kind)
        staged.add(file)
        core.heldFiles.add(file)
        core.write {
            source.records.requireUnused(file)
            core.deleteLater(file)
        }
        return file
    }

    /** Lets go of new files and removes those that nothing took. */
    private suspend fun release(staged: List<FileRef>) {
        withContext(NonCancellable) {
            core.heldFiles.removeAll(staged.toSet())
            // A mark that cannot be acted on now is tried again when the database is next opened.
            runCatching { core.removeFiles() }
        }
    }

    private inner class Pending(
        private val bundle: Bundle,
        override val contents: ExportContents,
        private val staged: List<FileRef>,
    ) : PendingImport {
        private val lock = Mutex()
        private var ended = false

        override suspend fun apply(mode: ImportMode): ApplyResult = lock.withLock {
            check(!ended) { "This import has ended." }
            var blocked = false
            try {
                val result = core.write {
                    val areas = source.blockedAreas()
                    if (areas.isNotEmpty()) {
                        ApplyResult.Blocked(areas)
                    } else {
                        ApplyResult.Applied(Applier(source, bundle, contents.options, mode, staged).apply())
                    }
                }
                blocked = result is ApplyResult.Blocked
                result
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ApplyResult.Failed(TransferFailure.Storage)
            } finally {
                if (!blocked) end()
            }
        }

        override suspend fun discard() = lock.withLock { if (!ended) end() }

        /** Also removes the files that applying the import left without an owner. */
        private suspend fun end() {
            ended = true
            release(staged)
        }
    }
}
