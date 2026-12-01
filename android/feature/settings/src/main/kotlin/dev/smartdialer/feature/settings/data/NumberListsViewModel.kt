package dev.smartdialer.feature.settings.data

import androidx.lifecycle.viewModelScope
import dev.smartdialer.domain.data.NumberListImport
import dev.smartdialer.domain.data.RuleRepository
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.feature.settings.common.SettingsViewModel
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.NumberList
import dev.smartdialer.model.NumberListKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.temporal.ChronoUnit

/** What the last import of a list came to. */
internal enum class ListImportStatus { Running, Imported, Unreadable, Simulated }

/** An imported list and how many calendar days ago it came in. */
internal data class ImportedList(val list: NumberList, val daysAgo: Int)

internal data class NumberListsState(
    val lists: Map<NumberListKind, ImportedList> = emptyMap(),
    val status: Map<NumberListKind, ListImportStatus> = emptyMap(),
)

internal class NumberListsViewModel(private val rules: RuleRepository, private val time: TimeSource) :
    SettingsViewModel() {
    private val status = MutableStateFlow(emptyMap<NumberListKind, ListImportStatus>())

    val state: StateFlow<NumberListsState> = combine(
        rules.numberLists().catch { emit(emptyList()) },
        status,
    ) { lists, status ->
        val today = time.now().atZone(time.zone()).toLocalDate()
        val imported = lists.associate { list ->
            val day = list.importedAt.atZone(time.zone()).toLocalDate()
            val daysAgo = ChronoUnit.DAYS.between(day, today).coerceAtLeast(0).toInt()
            list.kind to ImportedList(list, daysAgo)
        }
        NumberListsState(imported, status)
    }.asState(NumberListsState())

    /** Reads the picked [file] as the list of [kind]. [name] says what the file is called. */
    fun import(kind: NumberListKind, file: FileRef, name: suspend () -> String) {
        if (status.value[kind] == ListImportStatus.Running) return
        set(kind, ListImportStatus.Running)
        viewModelScope.launch {
            val done = try {
                rules.importNumberList(kind, file, name()) is NumberListImport.Imported
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
            set(kind, if (done) ListImportStatus.Imported else ListImportStatus.Unreadable)
        }
    }

    /** What a sample page does instead: it only says so, and no file is picked or read. */
    fun simulate(kind: NumberListKind) = set(kind, ListImportStatus.Simulated)

    private fun set(kind: NumberListKind, now: ListImportStatus) = status.update { it + (kind to now) }
}
