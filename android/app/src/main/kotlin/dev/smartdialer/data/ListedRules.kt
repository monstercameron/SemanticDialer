package dev.smartdialer.data

import dev.smartdialer.domain.data.NumberListImport
import dev.smartdialer.domain.data.RuleRepository
import dev.smartdialer.domain.lists.ImportedList
import dev.smartdialer.domain.lists.ListImportRequest
import dev.smartdialer.domain.lists.ListImportResult
import dev.smartdialer.domain.lists.ListTarget
import dev.smartdialer.domain.lists.NumberListRepository
import dev.smartdialer.domain.rules.DiallingPlan
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.NumberList
import dev.smartdialer.model.NumberListKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/**
 * [rules] with the number lists kept in [lists], the store that screening looks callers up in. The
 * pages show one list of each kind, and an import replaces it.
 */
internal class ListedRules(
    private val rules: RuleRepository,
    /** The imported lists, or null when they cannot be opened. */
    private val lists: suspend () -> NumberListRepository?,
    /** How numbers are written where the SIM is from, or null when not known. */
    private val home: () -> DiallingPlan?,
) : RuleRepository by rules {
    override fun numberLists(): Flow<List<NumberList>> = flow {
        val store = lists()
        if (store == null) {
            emit(emptyList())
        } else {
            emitAll(store.lists().map { all -> NumberListKind.entries.mapNotNull { newest(all, it)?.shown() } })
        }
    }

    override suspend fun importNumberList(kind: NumberListKind, file: FileRef, sourceName: String): NumberListImport {
        val store = lists() ?: return NumberListImport.Unreadable
        val earlier = newest(store.lists().first(), kind)
        val target = if (earlier == null) ListTarget.New(kind) else ListTarget.Replace(earlier.id)
        return when (val result = store.import(ListImportRequest(target, file, sourceName, home()))) {
            is ListImportResult.Imported -> NumberListImport.Imported(result.list.shown())
            is ListImportResult.Failed -> NumberListImport.Unreadable
        }
    }

    private fun newest(all: List<ImportedList>, kind: NumberListKind): ImportedList? =
        all.filter { it.kind == kind }.maxByOrNull { it.id.value }

    private fun ImportedList.shown() = NumberList(kind, sourceName, importedAt, numbers + prefixes, invalid)
}
