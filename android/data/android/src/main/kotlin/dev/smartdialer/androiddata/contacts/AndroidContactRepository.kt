package dev.smartdialer.androiddata.contacts

import android.provider.ContactsContract.Contacts
import dev.smartdialer.androiddata.DataResult
import dev.smartdialer.androiddata.UnavailableReason
import dev.smartdialer.androiddata.WriteResult
import dev.smartdialer.androiddata.map
import dev.smartdialer.androiddata.provider.ChangeSignal
import dev.smartdialer.androiddata.provider.PAGE_ROWS
import dev.smartdialer.androiddata.provider.ProviderGateway
import dev.smartdialer.androiddata.provider.Table
import dev.smartdialer.androiddata.valueOrNull
import dev.smartdialer.domain.data.ContactManager
import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.ContactSearch
import dev.smartdialer.domain.data.samePhone
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.model.Contact
import dev.smartdialer.model.Person
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * The contacts in ContactsContract.
 *
 * Searching, keypad matching included, runs over one copy of the list held in memory, read again
 * only after the contacts change; typing reads no list from the provider. The functions of
 * [ContactRepository] give nothing when the contacts cannot be read; the ones ending in `Result`
 * also say why.
 *
 * Memory: every contact and number is held, as leaving any out would hide people from search. The
 * provider answers [PAGE_ROWS] rows at a time, and what is kept grows in a straight line with the
 * directory: by estimate, not measurement, about 1 KB for a contact with one number, search keys
 * and number matching included, so some 50 MB for 50,000 contacts. The old copy is let go before a
 * new one is read. Reading and matching are off the main thread.
 */
class AndroidContactRepository internal constructor(
    private val gateway: ProviderGateway,
    private val dispatchers: AppDispatchers,
    pictureOwner: suspend (Long, Boolean) -> String? = { _, _ -> null },
) : ContactRepository,
    AutoCloseable {
    private val signal = ChangeSignal(gateway, Table.Contacts, dispatchers.io)
    private val loading = Mutex()
    private var cached: Directory? = null

    override val manager: ContactManager = AndroidContactManager(this, gateway, dispatchers, pictureOwner)

    /** The row [id] points to now. Blocks. */
    internal fun rowNow(id: PersonId): DataResult<ContactRow?> = rowOf(id)

    /** Something was written, so what was read is read again. */
    internal fun changed() = signal.changed()

    /** All contacts as they were at one version. */
    private inner class Directory(val version: Long, stored: List<StoredContact>) {
        val contacts: List<Contact> = stored.map { it.contact }
        val byId: Map<PersonId, Contact> = contacts.associateBy { it.id }

        /** Made at the first search, and then kept for the keys typed after it. */
        val searchable: List<ContactSearch> by lazy { contacts.map(::ContactSearch) }
        val matcher: ContactMatcher by lazy { DirectoryMatcher(this) }
    }

    private suspend fun directory(): DataResult<Directory> = loading.withLock {
        withContext(dispatchers.io) {
            val watching = signal.watch()
            val version = signal.version
            val kept = cached
            if (watching && kept?.version == version && gateway.blocker(Table.Contacts) == null) {
                DataResult.Ready(kept)
            } else {
                // The read goes on when the one who asked has gone, so that the next key finds it.
                cached = null
                val read = readAll().map { Directory(version, it) }
                // Without hearing about changes, a copy cannot be trusted later.
                cached = read.valueOrNull().takeIf { watching }
                read
            }
        }
    }

    private fun readAll(): DataResult<List<StoredContact>> {
        val contacts = when (val read = gateway.readContacts()) {
            is DataResult.Ready -> read.value
            is DataResult.Unavailable -> return read
        }
        return assembleRows(contacts)
    }

    private fun directories(): Flow<DataResult<Directory>> = signal.versions().map { directory() }

    private fun <T> watch(read: (Directory) -> T): Flow<DataResult<T>> =
        directories().map { it.map(read) }.flowOn(dispatchers.compute).distinctUntilChanged()

    // Comparing long lists is also kept off the collector's thread.
    private fun <T> Flow<DataResult<T>>.orElse(nothing: T): Flow<T> =
        map { it.valueOrNull() ?: nothing }.distinctUntilChanged().flowOn(dispatchers.compute)

    fun contactsResult(query: String = "", limit: Int = Int.MAX_VALUE): Flow<DataResult<List<Contact>>> =
        watch { directory ->
            if (query.isBlank()) {
                directory.contacts.take(limit.coerceAtLeast(0))
            } else {
                directory.searchable.matching(limit) { it.matchesText(query) }
            }
        }

    fun favoritesResult(): Flow<DataResult<List<Contact>>> =
        watch { directory -> directory.contacts.filter { it.favorite } }

    fun dialMatchesResult(digits: String, limit: Int): Flow<DataResult<List<Contact>>> = watch { directory ->
        if (digits.isEmpty()) emptyList() else directory.searchable.matching(limit) { it.matchesDialed(digits) }
    }

    fun personResult(id: PersonId): Flow<DataResult<Contact?>> = directories()
        .map { read -> read.map { find(it, id) } }
        .flowOn(dispatchers.io)
        .distinctUntilChanged()

    override fun contacts(query: String, limit: Int): Flow<List<Contact>> =
        contactsResult(query, limit).orElse(emptyList())

    override fun favorites(): Flow<List<Contact>> = favoritesResult().orElse(emptyList())

    override fun dialMatches(digits: String, limit: Int): Flow<List<Contact>> =
        dialMatchesResult(digits, limit).orElse(emptyList())

    override fun person(id: PersonId): Flow<Person?> =
        personResult(id).map<DataResult<Contact?>, Person?> { it.valueOrNull() }.distinctUntilChanged()

    override fun people(ids: Set<PersonId>): Flow<Map<PersonId, Person>> = directories()
        .map { read ->
            val directory = read.valueOrNull() ?: return@map emptyMap<PersonId, Person>()
            buildMap<PersonId, Person> { ids.forEach { id -> find(directory, id)?.let { put(id, it) } } }
        }
        .flowOn(dispatchers.io)
        .distinctUntilChanged()

    /** Reads the provider only for a lookup key that has changed since it was saved. */
    private fun find(directory: Directory, id: PersonId): Contact? = directory.byId[id]
        ?: movedKey(id)?.let { directory.byId[PersonId(it.lookupKey)] }

    private fun movedKey(id: PersonId): ContactRow? {
        if (!mayBeLookupKey(id)) return null
        return gateway.read(contactByKeyQuery(id.value), ::contactRow).valueOrNull()?.firstOrNull()
    }

    override suspend fun lookup(number: PhoneNumber): Person? = lookupResult(number).valueOrNull()

    /** Who has [number], without reading the other contacts, so that a ringing call need not wait. */
    suspend fun lookupResult(number: PhoneNumber): DataResult<Contact?> = withContext(dispatchers.io) {
        gateway.blocker(Table.Contacts)?.let { return@withContext DataResult.Unavailable(it) }
        val keys = when (val found = keysFor(number)) {
            is DataResult.Ready -> found.value
            is DataResult.Unavailable -> return@withContext found
        }
        if (keys.isEmpty()) return@withContext DataResult.Ready(null)
        val rows = when (val read = gateway.readContacts(keys)) {
            is DataResult.Ready -> read.value
            is DataResult.Unavailable -> return@withContext read
        }
        if (rows.isEmpty()) return@withContext DataResult.Ready(null)
        assembleRows(rows, rows.map { it.rowId }).map { it.firstOrNull()?.contact }
    }

    private fun assembleRows(rows: List<ContactRow>, ids: List<Long>? = null): DataResult<List<StoredContact>> {
        val phones = when (val read = gateway.readPhones(ids)) {
            is DataResult.Ready -> read.value
            is DataResult.Unavailable -> return read
        }
        return gateway.readEmails(ids).map { assemble(rows, phones, it) }
    }

    /** The lookup keys of those who have [number], trying each way of writing it in turn. */
    private fun keysFor(number: PhoneNumber): DataResult<List<String>> {
        for (form in lookupForms(number)) {
            when (val found = gateway.read(phoneLookupQuery(form), ::lookupKey)) {
                is DataResult.Ready -> if (found.value.isNotEmpty()) return DataResult.Ready(found.value.distinct())
                is DataResult.Unavailable -> return found
            }
        }
        return DataResult.Ready(emptyList())
    }

    override suspend fun setFavorite(id: PersonId, favorite: Boolean) {
        trySetFavorite(id, favorite)
    }

    /** Stars or unstars a contact in Android's contacts. */
    suspend fun trySetFavorite(id: PersonId, favorite: Boolean): WriteResult = withContext(dispatchers.io) {
        val row = when (val found = rowOf(id)) {
            is DataResult.Ready -> found.value ?: return@withContext WriteResult.Done(0)
            is DataResult.Unavailable -> return@withContext WriteResult.Unavailable(found.reason)
        }
        gateway.update(Table.Contact(row.rowId), mapOf(Contacts.STARRED to if (favorite) 1 else 0))
            .also { if (it is WriteResult.Done) signal.changed() }
    }

    private fun rowOf(id: PersonId): DataResult<ContactRow?> =
        gateway.read(contactsQuery(listOf(id.value)), ::contactRow).map { it.firstOrNull() ?: movedKey(id) }

    /** The row of a contact, for handing it to the contacts app; null for someone who is not one. */
    internal suspend fun row(id: PersonId): DataResult<ContactRow?> = withContext(dispatchers.io) { rowOf(id) }

    /** Naming numbers in bulk, for the call history. */
    internal val matching: ContactMatching = object : ContactMatching {
        override fun changes(): Flow<Long> = signal.versions()

        override suspend fun matcher(): ContactMatcher = when (val read = directory()) {
            is DataResult.Ready -> read.value.matcher
            is DataResult.Unavailable -> NoMatcher(read.reason)
        }
    }

    /** Reads the contacts again, for after a permission was granted. */
    fun refresh() = signal.refresh()

    override fun close() = signal.close()

    private class NoMatcher(override val unavailable: UnavailableReason) : ContactMatcher {
        override fun personFor(number: PhoneNumber): PersonId? = null
    }

    private inner class DirectoryMatcher(private val directory: Directory) : ContactMatcher {
        override val unavailable: UnavailableReason? = null

        // Numbers that are the same phone end alike, so only those need comparing.
        private val byEnding: Map<String, List<Pair<PhoneNumber, PersonId>>> = directory.contacts
            .flatMap { contact -> contact.numbers.map { it.number to contact.id } }
            .groupBy { ending(it.first) }

        // Android also matches national and international forms, which costs a query each.
        private val asked = ConcurrentHashMap<PhoneNumber, List<PersonId>>()

        override fun personFor(number: PhoneNumber): PersonId? {
            byEnding[ending(number)]?.firstOrNull { samePhone(it.first, number) }?.let { return it.second }
            asked[number]?.let { return it.firstOrNull() }
            val keys = (keysFor(number) as? DataResult.Ready)?.value ?: return null
            val people = keys.map(::PersonId)
            val named = people.mapNotNull { directory.byId[it] }.minByOrNull { it.name.lowercase() }?.id
            val answer = listOfNotNull(named ?: people.firstOrNull())
            asked[number] = answer
            return answer.firstOrNull()
        }

        override fun numbersFor(person: PersonId): List<PhoneNumber>? =
            directory.byId[person]?.numbers?.map { it.number }
                ?: if (!mayBeLookupKey(person)) listOf(PhoneNumber(person.value)) else null

        private fun ending(number: PhoneNumber) = number.normalized().raw.takeLast(ENDING_LENGTH)
    }

    private companion object {
        const val ENDING_LENGTH = 10

        /** The first [limit] contacts that are [wanted], without looking further. */
        inline fun List<ContactSearch>.matching(limit: Int, wanted: (ContactSearch) -> Boolean): List<Contact> {
            val found = mutableListOf<Contact>()
            for (item in this) {
                if (found.size >= limit) break
                if (wanted(item)) found.add(item.contact)
            }
            return found
        }
    }
}
