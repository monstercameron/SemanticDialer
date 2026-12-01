// The place each call in the history was tagged with. Android's call log has no room for it. The
// tags are not part of the export file.

package dev.smartdialer.storage.db

import dev.smartdialer.model.CallId
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.PlaceTag
import kotlinx.coroutines.flow.Flow
import java.time.Instant

/** How many calls keep their tag. Android trims its call log, so older ones have no call to show. */
internal const val KEPT_CALL_PLACES = 2_000

/** One call's tag, with every id the call log may give that call. The first names the row. */
private data class CallPlace(val calls: List<CallId>, val place: PlaceTag)

private val callPlaceLayout = Layout<CallPlace>(
    { saved ->
        mapOf(
            "calls" to saved.calls.map { it.value },
            "place" to saved.place.place.value,
            "name" to saved.place.name,
        )
    },
    {
        // Rows written before one row held a whole call name a single id.
        val calls = if ("calls" in it) it.texts("calls") else listOf(it.text("call"))
        require(calls.isNotEmpty()) { "A tag names no call." }
        CallPlace(calls.map(::CallId), PlaceTag(PlaceId(it.text("place")), it.text("name")))
    },
)

internal class RealCallPlaces(private val core: Core, private val kept: Int = KEPT_CALL_PLACES) : CallPlaceStore {
    private fun item(call: CallId) = core.cipher.hash("callPlace", call.value)

    private val saved = Table(core, Tables.CALL_PLACE, callPlaceLayout, { item(it.calls.first()) })

    /** Whether older rows, one for each id, have been joined since the database was opened. */
    @Volatile
    private var joined = false

    override fun tags(): Flow<Map<CallId, PlaceTag>> = core.watch(Tables.CALL_PLACE) {
        saved.list().flatMap { row -> row.calls.map { it to row.place } }.toMap()
    }

    override suspend fun tag(calls: Set<CallId>, startedAt: Instant, place: PlaceTag) {
        if (calls.isEmpty()) return
        calls.forEach { refuseSample(it.value) }
        core.write {
            // Before anything is counted, so that the limit counts calls.
            if (!joined) joinOlderRows()
            val time = startedAt.toEpochMilli()
            // What is saved of this call already, found by its start or by the id naming the row.
            val near = core.db.select(Tables.CALL_PLACE, mapOf("time" to time, "live" to 1L)) +
                calls.flatMap { core.db.select(Tables.CALL_PLACE, mapOf("item" to item(it), "live" to 1L)) }
            val own = near.distinctBy { it.id }.mapNotNull { row ->
                saved.read(row)?.takeIf { tagged -> tagged.calls.any(calls::contains) }?.let { row to it }
            }
            keepAsOne(own, CallPlace((own.flatMap { it.second.calls } + calls).distinct(), place), time)
            val newestFirst = listOf(Order("time", descending = true), Order("id", descending = true))
            core.db.select(Tables.CALL_PLACE, mapOf("live" to 1L), newestFirst, ONE_OF, offset = kept)
                // A row that cannot be read is never removed.
                .forEach { if (saved.read(it) != null) core.db.delete(Tables.CALL_PLACE, mapOf("id" to it.id)) }
        }
        joined = true
    }

    /**
     * Saves [tagged], whose first id is that of the first of [rows] when there are any, and removes
     * the other rows, whose ids it holds.
     */
    private fun keepAsOne(rows: List<Pair<Record, CallPlace>>, tagged: CallPlace, time: Long) {
        rows.drop(1).forEach { (row, _) -> core.db.delete(Tables.CALL_PLACE, mapOf("id" to row.id)) }
        saved.put(tagged, mapOf("time" to time))
    }

    /**
     * Inside a write: puts the ids that older versions saved in rows of their own, with the same
     * start and the same tag, into one row for the call. No id or tag is lost.
     */
    private fun joinOlderRows() {
        core.db.select(Tables.CALL_PLACE, mapOf("live" to 1L))
            .mapNotNull { row -> saved.read(row)?.let { row to it } }
            .groupBy { (row, tagged) -> row.long("time") to tagged.place }
            .values.filter { it.size > 1 }
            .forEach { rows ->
                val (first, tagged) = rows.first()
                val ids = rows.flatMap { it.second.calls }.distinct()
                keepAsOne(rows, tagged.copy(calls = ids), first.long("time"))
            }
    }
}
