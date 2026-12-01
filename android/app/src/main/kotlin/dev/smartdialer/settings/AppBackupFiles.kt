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

/** [BackupFiles] over [transfer], which is null while the saved data cannot be used. */
internal class AppBackupFiles(
    private val transfer: suspend () -> DataTransfer?,
    private val documents: BackupDocuments,
    private val io: CoroutineDispatcher,
) : BackupFiles {
    override val simulated = false

    override suspend fun export(destination: FileRef, passphrase: CharArray, includeRecordings: Boolean): BackupResult {
        var written = false
        try {
            if (passphrase.size < MIN_BACKUP_PASSPHRASE) return BackupResult.Failed
            val data = transfer() ?: return BackupResult.Failed
            return withContext(io) {
                val result = documents.openOutput(destination)?.use {
                    data.export(it, passphrase, ExportOptions(includeRecordings = includeRecordings))
                }
                // The file is closed here, so what the provider holds is complete.
                written = result is ExportResult.Done
                if (written) BackupResult.Done else BackupResult.Failed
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
        val data = transfer() ?: return BackupResult.Failed
        return try {
            withContext(io) {
                val read = documents.openInput(source)?.use { data.read(it, passphrase) }
                when (read) {
                    is ReadResult.Ready -> apply(read, mode)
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
    }

    private suspend fun apply(read: ReadResult.Ready, mode: BackupImportMode): BackupResult {
        val chosen = when (mode) {
            BackupImportMode.Merge -> ImportMode.Merge
            BackupImportMode.Replace -> ImportMode.Replace
        }
        return try {
            val applied = read.pending.apply(chosen)
            if (applied is ApplyResult.Applied) BackupResult.Done else BackupResult.Failed
        } finally {
            // Does nothing after an import that has ended; removes what was put aside otherwise.
            withContext(NonCancellable) { read.pending.discard() }
        }
    }
}
