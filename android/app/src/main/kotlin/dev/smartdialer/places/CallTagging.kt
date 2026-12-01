// Tags each real call with the saved place it was made at, so that the history can say where. Only
// the place's name and id are kept, never a position.

package dev.smartdialer.places

import dev.smartdialer.model.CallId
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.PlaceTag
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * What names a live call in Android's call log. [createdAt] and [connectedAt] are Android's, in
 * milliseconds, 0 when not known; [number] is as Android gives it, empty when hidden.
 */
internal data class CallStamp(val number: String, val createdAt: Long, val connectedAt: Long = 0)

/** Where the tags go. */
internal class TagWorld(
    val stamp: (CallId) -> CallStamp?,
    /** The tag for a call made now, or null when there is none to give. */
    val tagNow: suspend () -> PlaceTag?,
    /** The call log's id for a call of this time and number. */
    val logId: (Long, String) -> CallId,
    val save: suspend (Set<CallId>, Instant, PlaceTag) -> Unit,
)

/** Use it on the main thread, with a [scope] on that thread. [start] once. */
internal class CallTagger(
    private val calls: Flow<List<PhoneCall>>,
    private val world: TagWorld,
    private val scope: CoroutineScope,
) {
    private class Tagged(var stamp: CallStamp) {
        var tag: PlaceTag? = null
        var saved: Set<CallId> = emptySet()
    }

    private val tracked = HashMap<CallId, Tagged>()

    fun start() {
        scope.launch { calls.collect(::follow) }
    }

    private fun follow(now: List<PhoneCall>) {
        tracked.keys.retainAll(now.map { it.id }.toSet())
        // Android logs the members of a conference, not the conference.
        for (call in now.filterNot { it.isConference }) {
            val stamp = world.stamp(call.id) ?: continue
            val known = tracked[call.id]
            if (known == null) {
                val tagged = Tagged(stamp)
                tracked[call.id] = tagged
                // Goes on if the call ends before the position has been found.
                scope.launch {
                    quietly {
                        tagged.tag = world.tagNow()
                        save(tagged)
                    }
                }
            } else if (known.stamp != stamp) {
                known.stamp = stamp
                scope.launch { quietly { save(known) } }
            }
        }
    }

    private suspend fun save(call: Tagged) {
        val tag = call.tag ?: return
        val stamp = call.stamp
        // Android dates a log entry from the call's creation. The time it connected is kept too, in
        // case a phone does it that way; an id that matches no entry shows nothing.
        val ids = listOf(stamp.createdAt, stamp.connectedAt)
            .filter { it > 0 }
            .map { world.logId(it, stamp.number) }
            .toSet()
        if (ids.isEmpty() || ids == call.saved) return
        call.saved = ids
        world.save(ids, Instant.ofEpochMilli(stamp.createdAt.takeIf { it > 0 } ?: stamp.connectedAt), tag)
    }

    // A call without a tag is all that follows from a failure.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun quietly(action: suspend () -> Unit) {
        try {
            action()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Nothing to do, and nothing about the call may be logged.
        }
    }
}
