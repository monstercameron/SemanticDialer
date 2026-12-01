// The place each call in the history was tagged with. Android's call log has no room for it. The
// tags are not part of the export file.

package dev.smartdialer.storage.db

import dev.smartdialer.model.CallId
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.PlaceTag
import kotlinx.coroutines.flow.Flow
import java.time.Instant

/** Android trims its call log, so older tags than these have no call left to show them. */
internal const val KEPT_CALL_PLACES = 2_000

private data class CallPlace(val call: CallId, val place: PlaceTag)

private val callPlaceLayout = Layout<CallPlace>(
    { mapOf("call" to it.call.value, "place" to it.place.place.value, "name" to it.place.name) },
    { CallPlace(CallId(it.text("call")), PlaceTag(PlaceId(it.text("place")), it.text("name"))) },
)

internal class RealCallPlaces(private val core: Core, private val kept: Int = KEPT_CALL_PLACES) : CallPlaceStore {
    private fun item(saved: CallPlace) = core.cipher.hash("callPlace", saved.call.value)

    private val saved = Table(core, Tables.CALL_PLACE, callPlaceLayout, ::item)

    override fun tags(): Flow<Map<CallId, PlaceTag>> =
        core.watch(Tables.CALL_PLACE) { saved.list().associate { it.call to it.place } }

    override suspend fun tag(calls: Set<CallId>, startedAt: Instant, place: PlaceTag) = core.write {
        calls.forEach {
            refuseSample(it.value)
            saved.put(CallPlace(it, place), mapOf("time" to startedAt.toEpochMilli()))
        }
        val newestFirst = listOf(Order("time", descending = true), Order("id", descending = true))
        core.db.select(Tables.CALL_PLACE, order = newestFirst, limit = calls.size + 1, offset = kept)
            .forEach { core.db.delete(Tables.CALL_PLACE, mapOf("id" to it.id)) }
    }
}
