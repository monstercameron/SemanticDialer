// The export file behind the settings page: the database's transfer over files the user picked.

package dev.smartdialer.settings

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import dev.smartdialer.domain.export.ApplyResult
import dev.smartdialer.domain.export.DataTransfer
import dev.smartdialer.domain.export.ExportOptions
import dev.smartdialer.domain.export.ExportResult
import dev.smartdialer.domain.export.ImportMode
import dev.smartdialer.domain.export.ReadResult
import dev.smartdialer.feature.settings.ports.BackupFiles
import dev.smartdialer.feature.settings.ports.BackupImportMode
import dev.smartdialer.feature.settings.ports.BackupResult
import dev.smartdialer.feature.settings.ports.MIN_BACKUP_PASSPHRASE
import dev.smartdialer.model.FileRef
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** The documents the system file picker handed over. Calls block. */
internal interface BackupDocuments {
    /** Where to write [document] from its start, or null when it cannot be written. */
    fun openOutput(document: FileRef): OutputStream?

    fun openInput(document: FileRef): InputStream?

    /** Removes a document that holds no usable file. Never throws. */
    fun discard(document: FileRef)
}

internal class PickedDocuments(private val resolver: ContentResolver) : BackupDocuments {
    // "wt" empties a file that is being written over.
    override fun openOutput(document: FileRef): OutputStream? =
        address(document)?.let { resolver.openOutputStream(it, "wt") }

    override fun openInput(document: FileRef): InputStream? = address(document)?.let(resolver::openInputStream)

    override fun discard(document: FileRef) {
        val found = address(document) ?: return
        try {
            DocumentsContract.deleteDocument(resolver, found)
        } catch (_: Exception) {
            // Some providers cannot delete. An unfinished file is refused on import.
        }
    }

    private fun address(document: FileRef): Uri? =
        Uri.parse(document.value).takeIf { it.scheme == ContentResolver.SCHEME_CONTENT }
}

/**
 * [BackupFiles] over [transfer], which is null while the saved data cannot be used. Then an import
 * goes into a new database made by [recovery], which is kept only if the import succeeds.
 */
internal class AppBackupFiles(
    private val transfer: suspend () -> DataTransfer?,
    private val documents: BackupDocuments,
    private val io: CoroutineDispatcher,
    private val recovery: BackupRecovery? = null,
) : BackupFiles {
    override val simulated = false

    private val recovering = Mutex()

    /** The database a backup was recovered into, while the app still runs without it. */
    @Volatile
    private var recovered: DataTransfer? = null

    private suspend fun saved(): DataTransfer? = transfer() ?: recovered

    override suspend fun needsRecovery(): Boolean = saved() == null && recovery?.needed() == true

    override suspend fun export(destination: FileRef, passphrase: CharArray, includeRecordings: Boolean): BackupResult {
        var written = false
        try {
            if (passphrase.size < MIN_BACKUP_PASSPHRASE) return BackupResult.Failed
            val data = saved() ?: return BackupResult.Failed
            return withContext(io) {
                val result = documents.openOutput(destination)?.use {
                    // One box leaves out the recordings and the full transcripts together (PLAN.md).
                    data.export(
                        it,
                        passphrase,
                        ExportOptions(includeRecordings = includeRecordings, includeTranscripts = includeRecordings),
                    )
                }
                // The file is closed here, so what the provider holds is complete.
                written = result is ExportResult.Done
                when {
                    result !is ExportResult.Done -> BackupResult.Failed
                    result.leftOut.complete -> BackupResult.Done
                    else -> BackupResult.WrittenIncomplete(result.leftOut)
                }
            }
        } catch (_: IOException) {
            written = false
            return BackupResult.Failed
        } catch (_: SecurityException) {
            written = false
            return BackupResult.Failed
        } finally {
            // The picker has already made the file; nothing unusable stays behind.
            if (!written) withContext(NonCancellable + io) { documents.discard(destination) }
        }
    }

    override suspend fun import(source: FileRef, passphrase: CharArray, mode: BackupImportMode): BackupResult {
        val result = saved()?.let { importInto(it, source, passphrase, mode) }
            ?: recovering.withLock {
                // Another import may have recovered while this one waited.
                recovered?.let { importInto(it, source, passphrase, mode) } ?: recover(source, passphrase)
            }
        val complete = result is BackupResult.Imported && result.report.complete && !result.intoNewDatabase
        return if (complete) BackupResult.Done else result
    }

    /** Imports into a new database, which replaces the unusable one only if all of it goes well. */
    private suspend fun recover(source: FileRef, passphrase: CharArray): BackupResult {
        if (recovery == null || !recovery.needed()) return BackupResult.Failed
        val fresh = recovery.open() ?: return BackupResult.Failed
        var kept = false
        try {
            // There is nothing in the new database to merge with.
            val result = importInto(fresh.transfer, source, passphrase, BackupImportMode.Replace) {
                fresh.keep()
                kept = true
                recovered = fresh.transfer
            }
            return if (result is BackupResult.Imported) result.copy(intoNewDatabase = true) else result
        } finally {
            if (!kept) withContext(NonCancellable + io) { fresh.discard() }
        }
    }

    /** A success is always [BackupResult.Imported]. [onSaved] runs once the import has been saved. */
    private suspend fun importInto(
        data: DataTransfer,
        source: FileRef,
        passphrase: CharArray,
        mode: BackupImportMode,
        onSaved: () -> Unit = {},
    ): BackupResult = try {
        withContext(io) {
            val read = documents.openInput(source)?.use { data.read(it, passphrase) }
            when (read) {
                is ReadResult.Ready -> apply(read, mode, onSaved)
                ReadResult.WrongPassphrase -> BackupResult.WrongPassphrase
                ReadResult.NotAnExport, ReadResult.Damaged -> BackupResult.Damaged
                is ReadResult.NewerVersion, is ReadResult.Failed, null -> BackupResult.Failed
            }
        }
    } catch (_: IOException) {
        BackupResult.Failed
    } catch (_: SecurityException) {
        BackupResult.Failed
    }

    private suspend fun apply(read: ReadResult.Ready, mode: BackupImportMode, onSaved: () -> Unit): BackupResult {
        val chosen = when (mode) {
            BackupImportMode.Merge -> ImportMode.Merge
            BackupImportMode.Replace -> ImportMode.Replace
        }
        return try {
            // Not cancelled between saving and what follows from it.
            withContext(NonCancellable) {
                when (val applied = read.pending.apply(chosen)) {
                    is ApplyResult.Applied -> {
                        onSaved()
                        BackupResult.Imported(applied.report)
                    }

                    is ApplyResult.Blocked, is ApplyResult.Failed -> BackupResult.Failed
                }
            }
        } finally {
            // Does nothing after an import that has ended; removes what was put aside otherwise.
            withContext(NonCancellable) { read.pending.discard() }
        }
    }
}
