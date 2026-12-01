package dev.smartdialer.storage.export

import dev.smartdialer.storage.db.Order
import dev.smartdialer.storage.db.SettingStore
import dev.smartdialer.storage.db.Table

/** Everything saved that can be read, and how many saved items cannot. */
internal class Snapshot(val bundle: Bundle, val unreadable: Int)

private fun <T : Any> SettingStore<T>.current() = SettingValue(this, load())

/** All saved data as it is at one moment. Call inside a transaction, between writes. */
internal fun TransferSource.snapshot(): Snapshot {
    var unreadable = 0

    fun <T : Any> all(table: Table<T>, order: List<Order> = listOf(Order("id"))): List<T> {
        val rows = core.db.select(table.name, mapOf("live" to 1L), order)
        val items = rows.mapNotNull(table::read)
        unreadable += rows.size - items.size
        return items
    }

    // A group never saved is left out. One saved but unreadable goes as the app is using it now.
    val saved = settings.all.filter { it.everSaved() }
    unreadable += saved.count { it.readable() == null }
    val bundle = Bundle(
        settings = saved.map { it.current() },
        consents = all(records.consents),
        notes = all(records.notes),
        lines = all(records.lines),
        recordings = all(records.recordings),
        messages = all(records.messages),
        prefs = all(choices.prefs),
        portraits = all(choices.portraits),
        places = all(choices.places, listOf(Order("position"), Order("id"))),
        blocking = all(choices.blocking),
        tones = all(choices.tones),
        patterns = all(choices.patterns),
    )
    return Snapshot(bundle, unreadable)
}
