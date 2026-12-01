package dev.smartdialer.storage.export

import dev.smartdialer.domain.export.ApplyResult
import dev.smartdialer.domain.export.DamagedExportException
import dev.smartdialer.domain.export.DataTransfer
import dev.smartdialer.domain.export.ExportCategory
import dev.smartdialer.domain.export.ExportContents
import dev.smartdialer.domain.export.ExportFormat
import dev.smartdialer.domain.export.ExportInputStream
import dev.smartdialer.domain.export.ExportMedia
import dev.smartdialer.domain.export.ExportOptions
import dev.smartdialer.domain.export.ExportOutputStream
import dev.smartdialer.domain.export.ExportResult
import dev.smartdialer.domain.export.HistoryCall
import dev.smartdialer.domain.export.ImportMode
import dev.smartdialer.domain.export.LeftOut
import dev.smartdialer.domain.export.MediaKind
import dev.smartdialer.domain.export.NewerExportException
import dev.smartdialer.domain.export.NotAnExportException
import dev.smartdialer.domain.export.PendingImport
import dev.smartdialer.domain.export.PhoneStores
import dev.smartdialer.domain.export.ReadResult
import dev.smartdialer.domain.export.TransferFailure
import dev.smartdialer.domain.export.TransferProgress
import dev.smartdialer.domain.export.TransferStage
import dev.smartdialer.domain.export.UnreadableArea
import dev.smartdialer.domain.export.WrongPassphraseException
import dev.smartdialer.domain.export.identity
import dev.smartdialer.domain.export.isContactKey
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.model.Contact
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
 * storage's own MediaFiles must be able to remove the files it makes. [phone] reaches the contacts,
 * to match people between phones, and the call history.
 */
fun RealStorage.dataTransfer(media: ExportMedia, time: TimeSource, phone: PhoneStores): DataTransfer =
    StorageTransfer(transferSource(), media, time, phone)

/** The caller's stream failed, as opposed to the app's data or files. */
private class CallerStreamException(cause: IOException) : IOException(cause)

/** What [block] reads from one of the phone's own stores, or null when that fails in any way. */
private suspend fun <T> phones(block: suspend () -> T?): T? = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    null
}

private enum class FileState { Readable, Missing, Unreadable }

private fun Map<ExportCategory, Int>.withCalls(count: Int) =
    if (count > 0) this + (ExportCategory.CallHistory to count) else this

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
    private val phone: PhoneStores,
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
        // Android's contacts, read before anything is written. The call history is streamed later.
        val people = wanted.namedPeople().filter { it.isContactKey }.toSet()
        val contacts = if (people.isEmpty()) emptyMap() else phones { phone.contacts.named(people) }
        val identities = contacts.orEmpty().map { (person, contact) -> contact.identity(person) }
        val chosen = wanted.chosenPeople().filter { it.isContactKey }

        // Each file is read through first, so that one that cannot be is left out and said to be,
        // rather than ending the export half written.
        val states = wanted.files().distinct().associateWith { (file, _) -> state(file) }
        val files = states.filterValues { it == FileState.Readable }.keys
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
                check(length > 0) { "A media file became empty while it was copied." }
                payload.endFile(length)
            }
            written[named] = FileRef(id)
        }

        val bundle = wanted.mapFiles { file, kind -> written[file to kind] }.copy(identities = identities)
        bundle.records().forEach { (type, data) ->
            currentCoroutineContext().ensureActive()
            payload.record(type, data)
        }
        val history = writeCalls(payload)
        // Not read through, or gone between that and the copying.
        val gone = files.filterNot { it in written }
        val missing = states.filterValues { it == FileState.Missing }.keys + gone
        val unreadable = states.filterValues { it == FileState.Unreadable }.keys
        val leftOut = LeftOut(
            unreadable = snapshot.unreadable + refused,
            missingFiles = missing.size,
            unreadableFiles = unreadable.size,
            lostFiles = (missing + unreadable).groupingBy { it.second }.eachCount(),
            contactsUnread = contacts == null,
            peopleNotInContacts = if (contacts == null) 0 else chosen.count { it !in contacts },
            callHistoryUnread = !history.whole,
        )
        payload.end(leftOut)
        currentCoroutineContext().ensureActive()
        encrypted.finish()
        val counts = bundle.counts().withCalls(history.written)
        return ExportResult.Done(ExportContents(createdAt, options, counts), leftOut)
    }

    /** How many calls went into the file, and whether that was all of the history. */
    private class WrittenCalls(val written: Int, val whole: Boolean)

    /** Writes Android's call history into the file, a batch at a time. */
    private suspend fun writeCalls(payload: PayloadWriter): WrittenCalls {
        val repeats = RepeatedCalls()
        var written = 0
        // A failure to write the file is not one to read the history.
        var broken: Throwable? = null
        val whole = phones {
            phone.calls.read { batch ->
                try {
                    batch.forEach {
                        currentCoroutineContext().ensureActive()
                        if (repeats.isNew(it)) {
                            payload.record(RecordType.CALL, historyLayout.write(it))
                            written++
                        }
                    }
                } catch (e: Throwable) {
                    broken = e
                    throw e
                }
            }
        }
        broken?.let { throw it }
        return WrittenCalls(written, whole == true)
    }

    /** Whether all of a file can be read now. */
    private suspend fun state(file: FileRef): FileState = try {
        val input = media.read(file)
        val hasBytes = input?.use {
            val buffer = ByteArray(DATA_FRAME_BYTES)
            var found = false
            while (true) {
                currentCoroutineContext().ensureActive()
                val bytes = it.read(buffer)
                if (bytes < 0) break
                if (bytes > 0) found = true
            }
            found
        }
        when (hasBytes) {
            null -> FileState.Missing
            false -> FileState.Unreadable
            true -> FileState.Readable
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        FileState.Unreadable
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
        // The calls are not held with the other records: they go to a file of their own.
        var calls: CallsPutAside? = null
        val (read, omissions) = try {
            readContent(payload, manifest, staged, onProgress) { call ->
                val aside = calls ?: stage(MediaKind.Message, staged)
                    .let { CallsPutAside(it, media.write(it)) }
                    .also { calls = it }
                aside.add(call)
            }.also { calls?.close() }
        } finally {
            // After a failure the file is removed, so nothing more of it matters.
            runCatching { calls?.close() }
        }
        val contents = ExportContents(
            manifest.createdAt,
            manifest.options,
            read.counts().withCalls(calls?.count ?: 0),
        )
        return Pending(read, calls, contents, omissions, staged.toList())
    }

    /**
     * Everything after the manifest, to the end of the stream, checked. Files are copied into new
     * ones, calls are handed to [putAside], and the rest comes back naming the new files.
     */
    private suspend fun readContent(
        payload: PayloadReader,
        manifest: Manifest,
        staged: MutableList<FileRef>,
        onProgress: (TransferProgress) -> Unit,
        putAside: suspend (HistoryCall) -> Unit,
    ): Pair<Bundle, LeftOut?> {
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
                                if (length == 0L || readingFile { end.long("length") } != length) {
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
                    if (type == RecordType.CALL) {
                        putAside(readingFile { historyLayout.read(data) })
                    } else {
                        readingFile { builder.add(type, data) }
                    }
                    counts[type] = (counts[type] ?: 0L) + 1
                }

                FrameType.END -> {
                    val omissions = payload.end(frame, kinds.size.toLong(), counts)
                    val read = builder.build()
                    readingFile { read.validate(manifest.options, kinds) }
                    // From the names in the file to the names of the new files here.
                    return read.mapFiles { file, _ -> files.getValue(file.value) } to omissions
                }

                else -> throw DamagedExportException("A frame out of place.")
            }
        }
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
        private val calls: CallsPutAside?,
        override val contents: ExportContents,
        private val omissions: LeftOut?,
        private val staged: List<FileRef>,
    ) : PendingImport {
        private val lock = Mutex()
        private var ended = false

        override suspend fun apply(mode: ImportMode): ApplyResult = lock.withLock {
            check(!ended) { "This import has ended." }
            var blocked = false
            try {
                val contacts = phones { phone.contacts.everyone() }
                // Once saving has begun, the calls are added too.
                val result = withContext(NonCancellable) { save(mode, contacts) }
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

        /** The app's data, all or nothing, and then the call history, which is Android's. */
        private suspend fun save(mode: ImportMode, contacts: List<Contact>?): ApplyResult {
            val result = core.write {
                val areas = source.blockedAreas()
                if (areas.isNotEmpty()) {
                    ApplyResult.Blocked(areas)
                } else {
                    ApplyResult.Applied(
                        Applier(source, bundle, contents.options, omissions, mode, staged, contacts).apply(),
                    )
                }
            }
            if (result !is ApplyResult.Applied || calls == null) return result
            val history = withContext(core.dispatchers.io) { calls.restore(media, phone.calls) }
            val report = result.report
            return ApplyResult.Applied(
                report.copy(
                    saved = report.saved.withCalls(history.added),
                    kept = report.kept.withCalls(history.alreadyThere),
                    history = history,
                ),
            )
        }

        /** Also removes the files that applying the import left without an owner. */
        private suspend fun end() {
            ended = true
            release(staged)
        }
    }
}
