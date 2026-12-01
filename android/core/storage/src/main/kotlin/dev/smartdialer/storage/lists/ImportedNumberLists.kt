package dev.smartdialer.storage.lists

import dev.smartdialer.domain.lists.CallerLists
import dev.smartdialer.domain.lists.ImportFailure
import dev.smartdialer.domain.lists.ImportLimits
import dev.smartdialer.domain.lists.ImportProgress
import dev.smartdialer.domain.lists.ImportReport
import dev.smartdialer.domain.lists.ImportedList
import dev.smartdialer.domain.lists.ImportedListId
import dev.smartdialer.domain.lists.ListCandidate
import dev.smartdialer.domain.lists.ListImportRequest
import dev.smartdialer.domain.lists.ListImportResult
import dev.smartdialer.domain.lists.ListMatch
import dev.smartdialer.domain.lists.ListRead
import dev.smartdialer.domain.lists.ListRow
import dev.smartdialer.domain.lists.ListStaging
import dev.smartdialer.domain.lists.ListTarget
import dev.smartdialer.domain.lists.ListedCaller
import dev.smartdialer.domain.lists.NumberKey
import dev.smartdialer.domain.lists.NumberListRepository
import dev.smartdialer.domain.lists.NumberLookupResult
import dev.smartdialer.domain.lists.listedCaller
import dev.smartdialer.domain.lists.lookupKeys
import dev.smartdialer.domain.lists.numberLookup
import dev.smartdialer.domain.lists.readList
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.domain.rules.ContactStatus
import dev.smartdialer.domain.rules.DiallingPlan
import dev.smartdialer.model.NumberListKind
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.storage.db.ColumnCipher
import dev.smartdialer.storage.db.DATA_KEY_BYTES
import dev.smartdialer.storage.db.ImportSource
import dev.smartdialer.storage.db.KeyWrapper
import dev.smartdialer.storage.db.UnavailableReason
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.security.SecureRandom
import java.time.Instant

sealed interface OpenListsResult {
    class Ready(val lists: ImportedNumberLists) : OpenListsResult

    /** Nothing was changed. No list matches anything until this is put right. */
    data class Unavailable(val reason: UnavailableReason) : OpenListsResult
}

/** Enough of a hash that two numbers never share one. */
private const val ITEM_BYTES = 16

/** Leftover entries removed in one transaction, so that others get a turn in between. */
private const val REMOVED_AT_ONCE = 5_000

private fun code(kind: NumberListKind): Long = when (kind) {
    NumberListKind.Spam -> 1
    NumberListKind.CallerNames -> 2
    NumberListKind.DoNotCall -> 3
}

private fun kindOf(code: Long): NumberListKind? = NumberListKind.entries.firstOrNull { code(it) == code }

/**
 * The imported lists in their database. Numbers are saved only as keyed hashes, and names sealed.
 * Open it once in the process and keep it.
 *
 * A lookup makes one hash for each of at most [lookupKeys]'s 18 keys and then searches the index of
 * each list that is on for them, so its time grows with the number of lists and only with the
 * logarithm of their size. It reads while an import writes.
 */
class ImportedNumberLists private constructor(
    private val tables: ListTables,
    private val cipher: ColumnCipher,
    private val dispatchers: AppDispatchers,
    private val time: TimeSource,
    private val importing: ImportSource,
    private val limits: ImportLimits,
    private val log: (String) -> Unit,
) : NumberListRepository,
    CallerLists,
    AutoCloseable {
    /** Held while entries are being added or leftovers removed, which must not happen together. */
    private val staging = Mutex()
    private val changes = MutableStateFlow(0L)

    override fun lists(): Flow<List<ImportedList>> = changes
        .map { tables.lists().mapNotNull(::described).sortedWith(compareBy({ it.kind }, { it.id.value })) }
        .distinctUntilChanged()
        .flowOn(dispatchers.io)

    private fun changed() = changes.update { it + 1 }

    override suspend fun import(request: ListImportRequest, onProgress: (ImportProgress) -> Unit): ListImportResult =
        staging.withLock {
            withContext(dispatchers.io) {
                try {
                    removeLeftovers()
                    importNow(request, onProgress)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log("A list could not be saved: ${e.javaClass.simpleName}")
                    ListImportResult.Failed(ImportFailure.Storage)
                } finally {
                    // Whatever was added and is not shown goes, also after a cancellation.
                    withContext(NonCancellable) {
                        runCatching { removeLeftovers() }
                            .onFailure { log("Leftover entries remain: ${it.javaClass.simpleName}") }
                    }
                }
            }
        }

    private suspend fun importNow(request: ListImportRequest, onProgress: (ImportProgress) -> Unit): ListImportResult {
        val replaced = (request.target as? ListTarget.Replace)?.let { target ->
            tables.lists().firstOrNull { it.id == target.id.value }
                ?: return ListImportResult.Failed(ImportFailure.ListGone)
        }
        val kind = when (val target = request.target) {
            is ListTarget.New -> target.kind

            is ListTarget.Replace -> replaced?.let { kindOf(it.kind) }
                ?: return ListImportResult.Failed(ImportFailure.ListGone)
        }
        val input = try {
            importing.open(request.file)
        } catch (_: Exception) {
            null
        } ?: return ListImportResult.Failed(ImportFailure.CannotOpen)

        val read: ListRead
        val generation: Long
        try {
            generation = tables.newGeneration()
            val staged = ListStaging { rows -> tables.addEntries(generation, rows.map { sealed(generation, it) }) }
            read = readList(input, kind, request.home, staged, limits, request.totalBytes, onProgress)
        } finally {
            runCatching { input.close() }
        }
        if (read is ListRead.Failed) return ListImportResult.Failed(read.reason, read.report)

        // The last moment at which cancelling leaves the earlier entries in place.
        currentCoroutineContext().ensureActive()
        return publish(request, replaced?.id, kind, generation, read.report)
    }

    private fun publish(
        request: ListImportRequest,
        replaced: Long?,
        kind: NumberListKind,
        generation: Long,
        report: ImportReport,
    ): ListImportResult {
        val content = Publication(
            generation = generation,
            importedAt = time.now().toEpochMilli(),
            numbers = report.numbers.toLong(),
            prefixes = report.prefixes.toLong(),
            duplicates = report.duplicates.toLong(),
            invalid = report.invalid.toLong(),
            name = cipher.seal(request.sourceName.toByteArray(), nameContext(generation)),
        )
        val id = if (replaced == null) {
            tables.addList(code(kind), content)
        } else if (tables.replaceContent(replaced, content)) {
            replaced
        } else {
            return ListImportResult.Failed(ImportFailure.ListGone, report)
        }
        changed()
        // It may have been deleted in the meantime.
        val saved = tables.lists().firstOrNull { it.id == id }?.let(::described)
            ?: return ListImportResult.Failed(ImportFailure.ListGone, report)
        return ListImportResult.Imported(saved, report)
    }

    /** Only while [staging] is held. */
    private suspend fun removeLeftovers() {
        tables.leftovers().forEach { generation ->
            do {
                currentCoroutineContext().ensureActive()
            } while (tables.deleteEntries(generation, REMOVED_AT_ONCE) > 0)
            tables.deleteGeneration(generation)
        }
    }

    /**
     * Removes what earlier imports and deletions left behind. Imports do this themselves; call it
     * when the app is idle to give the space back sooner.
     */
    suspend fun cleanUp() = staging.withLock { withContext(dispatchers.io) { removeLeftovers() } }

    override suspend fun setEnabled(id: ImportedListId, enabled: Boolean): Boolean = withContext(dispatchers.io) {
        tables.setEnabled(id.value, enabled).also { if (it) changed() }
    }

    /**
     * The list stops matching at once. The space its entries took is given back now, or by the import
     * that is running.
     */
    override suspend fun delete(id: ImportedListId): Boolean = withContext(NonCancellable + dispatchers.io) {
        val removed = tables.removeList(id.value)
        if (removed) {
            changed()
            if (staging.tryLock()) {
                try {
                    runCatching { removeLeftovers() }
                } finally {
                    staging.unlock()
                }
            }
        }
        removed
    }

    override suspend fun identify(number: PhoneNumber, contact: ContactStatus, home: DiallingPlan?): ListedCaller {
        if (contact != ContactStatus.NotContact) return ListedCaller.Nothing
        val keys = lookupKeys(number, home)
        if (keys.isEmpty()) return ListedCaller.Nothing
        // Whenever something is not known, the call rings.
        return find(keys)?.let { listedCaller(contact, it) } ?: ListedCaller.Nothing
    }

    override suspend fun lookUp(number: PhoneNumber, home: DiallingPlan?): NumberLookupResult {
        val keys = lookupKeys(number, home)
        if (keys.isEmpty()) return NumberLookupResult.NotLookable
        return find(keys)?.let(::numberLookup) ?: NumberLookupResult.Unavailable
    }

    /** The entries of the enabled lists under any of [keys], or null when the lists cannot be read. */
    private suspend fun find(keys: List<NumberKey>): List<ListCandidate>? = try {
        withContext(dispatchers.io) {
            val items = keys.map(::item)
            tables.find(items).mapNotNull { hit ->
                val index = items.indexOfFirst { it.contentEquals(hit.entry.item) }
                candidate(hit, keys[index])
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log("The lists could not be read: ${e.javaClass.simpleName}")
        null
    }

    private fun item(key: NumberKey): ByteArray =
        cipher.hash(if (key.isPrefix) "list-prefix" else "list-number", key.value).copyOf(ITEM_BYTES)

    private fun nameContext(generation: Long) = "list-name/$generation".toByteArray()

    /** Ties a sealed name to its generation and number, so it cannot be moved to another. */
    private fun entryContext(generation: Long, item: ByteArray) = "list-entry/$generation/".toByteArray() + item

    private fun sealed(generation: Long, row: ListRow): StoredEntry {
        val item = item(row.key)
        val body = row.label?.let { cipher.seal(it.toByteArray(), entryContext(generation, item)) }
        return StoredEntry(item, body)
    }

    /** Null for an entry that cannot be read, which then matches nothing. */
    private fun candidate(hit: Hit, key: NumberKey): ListCandidate? {
        val kind = kindOf(hit.list.kind) ?: return null
        val generation = hit.list.content.generation
        val label = hit.entry.body?.let { body ->
            try {
                String(cipher.open(body, entryContext(generation, hit.entry.item)))
            } catch (e: Exception) {
                log("A listed name cannot be read: ${e.javaClass.simpleName}")
                return null
            }
        }
        val match = ListMatch(
            list = ImportedListId(hit.list.id),
            sourceName = sourceName(hit.list),
            importedAt = Instant.ofEpochMilli(hit.list.content.importedAt),
            label = label,
            byPrefix = key.isPrefix,
        )
        return ListCandidate(kind, key, match)
    }

    /** Empty when the saved name cannot be read; the list still works and can be deleted. */
    private fun sourceName(list: StoredList): String = try {
        String(cipher.open(list.content.name, nameContext(list.content.generation)))
    } catch (e: Exception) {
        log("A list's name cannot be read: ${e.javaClass.simpleName}")
        ""
    }

    private fun described(list: StoredList): ImportedList? {
        val kind = kindOf(list.kind) ?: return null
        val content = list.content
        return ImportedList(
            id = ImportedListId(list.id),
            kind = kind,
            sourceName = sourceName(list),
            importedAt = Instant.ofEpochMilli(content.importedAt),
            enabled = list.enabled,
            numbers = content.numbers.toInt(),
            prefixes = content.prefixes.toInt(),
            duplicates = content.duplicates.toInt(),
            invalid = content.invalid.toInt(),
        )
    }

    override fun close() = tables.close()

    internal companion object {
        /** Opens the lists, off the main thread. [openTables] opens their database. */
        suspend fun open(
            openTables: () -> ListTables,
            wrapper: KeyWrapper,
            dispatchers: AppDispatchers,
            time: TimeSource,
            importing: ImportSource,
            limits: ImportLimits = ImportLimits(),
            log: (String) -> Unit,
        ): OpenListsResult = withContext(dispatchers.io) {
            var tables: ListTables? = null
            var reason = UnavailableReason.DatabaseUnreadable
            try {
                val opened = openTables().also { tables = it }
                val saved = opened.wrappedKey()
                val empty = saved == null && opened.lists().isEmpty()
                reason = UnavailableReason.KeyUnavailable
                val key = if (saved != null) wrapper.unwrap(saved) else newKey(opened, wrapper, empty)
                OpenListsResult.Ready(
                    ImportedNumberLists(opened, ColumnCipher(key), dispatchers, time, importing, limits, log),
                )
            } catch (e: CancellationException) {
                tables?.close()
                throw e
            } catch (e: Exception) {
                log("Could not open the lists: ${reason.name} ${e.javaClass.simpleName}")
                runCatching { tables?.close() }
                OpenListsResult.Unavailable(reason)
            }
        }

        /** Makes the key of a database that has none. A saved key is never replaced. */
        private fun newKey(tables: ListTables, wrapper: KeyWrapper, empty: Boolean): ByteArray {
            check(empty) { "The saved data key is missing." }
            val key = ByteArray(DATA_KEY_BYTES).also(SecureRandom()::nextBytes)
            val wrapped = wrapper.wrap(key)
            // Proven to open again before anything is sealed with it.
            check(wrapper.unwrap(wrapped).contentEquals(key)) { "The key could not be wrapped." }
            tables.saveWrappedKey(wrapped)
            return key
        }
    }
}
