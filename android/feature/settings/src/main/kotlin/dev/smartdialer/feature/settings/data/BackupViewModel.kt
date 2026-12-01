package dev.smartdialer.feature.settings.data

import androidx.lifecycle.viewModelScope
import dev.smartdialer.domain.data.SettingsStore
import dev.smartdialer.feature.settings.common.SettingsViewModel
import dev.smartdialer.feature.settings.ports.BackupFiles
import dev.smartdialer.feature.settings.ports.BackupImportMode
import dev.smartdialer.feature.settings.ports.BackupResult
import dev.smartdialer.model.BackupSettings
import dev.smartdialer.model.FileRef
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the last export came to. */
internal sealed interface ExportStatus {
    data object Running : ExportStatus

    data class Finished(val result: BackupResult, val withRecordings: Boolean) : ExportStatus
}

/** What the last import came to. */
internal sealed interface ImportStatus {
    data object Running : ImportStatus

    data class Finished(val result: BackupResult, val mode: BackupImportMode) : ImportStatus
}

internal data class BackupState(
    val includeRecordings: Boolean,
    val export: ExportStatus? = null,
    val import: ImportStatus? = null,
    /** The saved data cannot be opened: nothing can be exported, and an import starts afresh. */
    val recovery: Boolean = false,
    /** A result with something the user is to read, until it is acknowledged. */
    val notice: BackupResult? = null,
)

/**
 * Export and import through [files], which is null when they do not exist yet. A passphrase is held
 * only in memory, from the dialog until the picked file has been handled, and then cleared.
 */
internal class BackupViewModel(private val files: BackupFiles?, private val store: SettingsStore<BackupSettings>) :
    SettingsViewModel() {
    private data class Results(
        val export: ExportStatus? = null,
        val import: ImportStatus? = null,
        val recovery: Boolean = false,
        val notice: BackupResult? = null,
    )

    private val results = MutableStateFlow(Results())
    private var passphrase: CharArray? = null
    private var mode = BackupImportMode.Merge

    /** Whether there is anything that can export and import. */
    val available: Boolean = files != null

    /** Whether exports and imports only pretend. */
    val simulated: Boolean = files?.simulated == true

    val state: StateFlow<BackupState> = combine(store.value, results) { settings, now ->
        BackupState(settings.includeRecordings, now.export, now.import, now.recovery, now.notice)
    }.asState(BackupState(store.value.value.includeRecordings))

    init {
        if (files != null) lookForRecovery(files)
    }

    private fun lookForRecovery(backups: BackupFiles) {
        viewModelScope.launch {
            val needed = try {
                backups.needsRecovery()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
            results.update { it.copy(recovery = needed) }
        }
    }

    /** The user has read the notice. */
    fun acknowledge() = results.update { it.copy(notice = null) }

    private fun noticeOf(result: BackupResult): BackupResult? =
        result.takeIf { it is BackupResult.WrittenIncomplete || it is BackupResult.Imported }

    fun setIncludeRecordings(include: Boolean) = save { store.update { it.copy(includeRecordings = include) } }

    /** Keeps what the dialog asked until the file is picked. */
    fun prepare(passphrase: CharArray, mode: BackupImportMode = BackupImportMode.Merge) {
        this.passphrase?.fill(' ')
        this.passphrase = passphrase
        this.mode = mode
    }

    /** Forgets the passphrase: the user picked no file. */
    fun abandon() {
        passphrase?.fill(' ')
        passphrase = null
    }

    fun export(destination: FileRef) {
        val backups = files ?: return
        if (results.value.export == ExportStatus.Running) return
        val key = take()
        val withRecordings = store.value.value.includeRecordings
        if (key == null) {
            results.update { it.copy(export = ExportStatus.Finished(BackupResult.Failed, withRecordings)) }
            return
        }
        results.update { it.copy(export = ExportStatus.Running) }
        viewModelScope.launch {
            val result = attempt(key) { backups.export(destination, key, withRecordings) }
            results.update {
                it.copy(export = ExportStatus.Finished(result, withRecordings), notice = noticeOf(result))
            }
        }
    }

    fun import(source: FileRef) {
        val backups = files ?: return
        if (results.value.import == ImportStatus.Running) return
        val key = take()
        val chosen = mode
        if (key == null) {
            results.update { it.copy(import = ImportStatus.Finished(BackupResult.Failed, chosen)) }
            return
        }
        results.update { it.copy(import = ImportStatus.Running) }
        viewModelScope.launch {
            val result = attempt(key) { backups.import(source, key, chosen) }
            val recovered = (result as? BackupResult.Imported)?.intoNewDatabase == true
            results.update {
                it.copy(
                    import = ImportStatus.Finished(result, chosen),
                    recovery = it.recovery && !recovered,
                    notice = noticeOf(result),
                )
            }
        }
    }

    override fun onCleared() = abandon()

    /** The prepared passphrase, once. It is missing if the process ended while the picker was open. */
    private fun take(): CharArray? = passphrase.also { passphrase = null }

    private suspend fun attempt(key: CharArray, work: suspend () -> BackupResult): BackupResult = try {
        work()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        BackupResult.Failed
    } finally {
        key.fill(' ')
    }
}
