package dev.smartdialer.androiddata

import android.provider.CallLog.Calls
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.PhoneLookup
import dev.smartdialer.androiddata.provider.ProviderGateway
import dev.smartdialer.androiddata.provider.ProviderQuery
import dev.smartdialer.androiddata.provider.Row
import dev.smartdialer.androiddata.provider.Table
import dev.smartdialer.model.Contact
import dev.smartdialer.model.NumberKind
import dev.smartdialer.model.PhoneNumber

internal typealias Columns = MutableMap<String, Any?>

/**
 * The contacts and call log of a pretend phone. It understands the two kinds of selection the
 * module writes: `column IN (?,…)` and `column != ?`.
 */
internal class FakeProvider : ProviderGateway {
    val contacts = mutableListOf<Columns>()
    val phones = mutableListOf<Columns>()
    val calls = mutableListOf<Columns>()

    /** Lookup keys that now point somewhere else, old to new. */
    val movedKeys = mutableMapOf<String, String>()

    /** Permissions that are not granted. */
    val denied = mutableSetOf<String>()

    /** Whether every read and write fails. */
    var failing = false

    /** Whether the provider gives everything, whatever limit and offset are asked. */
    var ignoresPaging = false

    val reads = mutableListOf<ProviderQuery>()
    private val observers = mutableListOf<Pair<Boolean, () -> Unit>>()
    private var nextRow = 0L

    val observerCount get() = observers.size

    fun addContact(contact: Contact, photo: String? = null): Long {
        val row = ++nextRow
        contacts += mutableMapOf(
            Contacts._ID to row,
            Contacts.LOOKUP_KEY to contact.id.value,
            Contacts.DISPLAY_NAME_PRIMARY to contact.name,
            Contacts.STARRED to if (contact.favorite) 1 else 0,
            Contacts.PHOTO_URI to photo,
        )
        contact.numbers.forEach { addPhone(row, it.number.raw, phoneType(it.kind)) }
        announce(calls = false)
        return row
    }

    fun addPhone(contactRow: Long, number: String, type: Int = Phone.TYPE_OTHER) {
        phones += mutableMapOf(Phone.CONTACT_ID to contactRow, Phone.NUMBER to number, Phone.TYPE to type)
    }

    private fun phoneType(kind: NumberKind) = when (kind) {
        NumberKind.Mobile -> Phone.TYPE_MOBILE
        NumberKind.Home -> Phone.TYPE_HOME
        NumberKind.Work -> Phone.TYPE_WORK
        NumberKind.Other -> Phone.TYPE_OTHER
    }

    fun addCall(
        date: Long,
        number: String = "7075550190",
        type: Int = Calls.INCOMING_TYPE,
        presentation: Int = Calls.PRESENTATION_ALLOWED,
        new: Int = 0,
        read: Int = 1,
    ): Columns {
        val call: Columns = mutableMapOf(
            Calls._ID to ++nextRow,
            Calls.NUMBER to number,
            Calls.NUMBER_PRESENTATION to presentation,
            Calls.TYPE to type,
            Calls.DATE to date,
            Calls.DURATION to 0L,
            Calls.NEW to new,
            Calls.IS_READ to read,
        )
        calls += call
        announce(calls = true)
        return call
    }

    /** Tells those watching that a table changed. */
    fun announce(calls: Boolean) {
        observers.filter { it.first == calls }.forEach { it.second() }
    }

    override fun blocker(table: Table, write: Boolean): UnavailableReason? {
        val group = if (table == Table.Calls) "CALL_LOG" else "CONTACTS"
        val permission = "android.permission.${if (write) "WRITE" else "READ"}_$group"
        return if (permission in denied) UnavailableReason.PermissionMissing(permission) else null
    }

    override fun <T : Any> read(query: ProviderQuery, map: (Row) -> T?): DataResult<List<T>> {
        blocker(query.table)?.let { return DataResult.Unavailable(it) }
        if (failing) return DataResult.Unavailable(UnavailableReason.ProviderFailed)
        reads += query
        val rows = rows(query.table).filter(matcher(query.selection, query.args))
        val sorted = when (query.table) {
            Table.Calls -> rows.sortedWith(
                compareByDescending<Columns> { it.long(Calls.DATE) }.thenByDescending { it.long(Calls._ID) },
            )

            else -> rows
        }
        val page = if (ignoresPaging) sorted else sorted.drop(query.offset).take(query.limit)
        return DataResult.Ready(page.mapNotNull { map(FakeRow(it)) })
    }

    private fun rows(table: Table): List<Columns> = when (table) {
        Table.Contacts -> contacts

        is Table.ContactByKey -> {
            val key = movedKeys[table.lookupKey] ?: table.lookupKey
            contacts.filter { it[Contacts.LOOKUP_KEY] == key }
        }

        is Table.Contact -> contacts.filter { it[Contacts._ID] == table.rowId }

        Table.Phones -> phones

        // Android ignores formatting here.
        is Table.PhoneLookup -> {
            val wanted = PhoneNumber(table.number).normalized()
            val owners = phones.filter { PhoneNumber(it[Phone.NUMBER] as String).normalized() == wanted }
                .map { it[Phone.CONTACT_ID] }
            contacts.filter { it[Contacts._ID] in owners }
                .map { mutableMapOf(PhoneLookup.LOOKUP_KEY to it[Contacts.LOOKUP_KEY]) }
        }

        Table.Calls -> calls
    }

    private fun matcher(selection: String?, args: List<String>): (Columns) -> Boolean {
        if (selection == null) return { true }
        val column = selection.substringBefore(' ')
        return when {
            selection == "$column != ?" -> { row -> row[column].toString() != args.single() }

            selection.startsWith("$column IN (") && selection.count { it == '?' } == args.size ->
                { row -> row[column].toString() in args }

            else -> error("Unexpected selection: $selection")
        }
    }

    override fun update(table: Table, values: Map<String, Int>, selection: String?, args: List<String>): WriteResult {
        blocker(table, write = true)?.let { return WriteResult.Unavailable(it) }
        if (failing) return WriteResult.Unavailable(UnavailableReason.ProviderFailed)
        val rows = rows(table).filter(matcher(selection, args))
        rows.forEach { it.putAll(values) }
        announce(table == Table.Calls)
        return WriteResult.Done(rows.size)
    }

    override fun delete(table: Table, selection: String, args: List<String>): WriteResult {
        blocker(table, write = true)?.let { return WriteResult.Unavailable(it) }
        if (failing) return WriteResult.Unavailable(UnavailableReason.ProviderFailed)
        check(table == Table.Calls) { "Only calls are deleted" }
        val wanted = matcher(selection, args)
        val before = calls.size
        calls.removeAll(wanted)
        announce(calls = true)
        return WriteResult.Done(before - calls.size)
    }

    override fun observe(table: Table, onChange: () -> Unit): AutoCloseable? {
        if (blocker(table) != null) return null
        val observer = (table == Table.Calls) to onChange
        observers += observer
        return AutoCloseable { observers -= observer }
    }

    private fun Columns.long(column: String) = (this[column] as Number).toLong()

    private class FakeRow(private val columns: Columns) : Row {
        override fun text(column: String): String? = columns[column]?.toString()

        override fun number(column: String): Long? = (columns[column] as? Number)?.toLong()
    }
}
