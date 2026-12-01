package dev.smartdialer.feature.everyday

import dev.smartdialer.domain.data.personId
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.VoiceMessage
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** The part of a list a moment belongs under. */
internal enum class DayGroup { Today, Yesterday, Older }

internal fun dayGroup(at: Instant, now: Instant, zone: ZoneId): DayGroup {
    val date = at.atZone(zone).toLocalDate()
    val today = now.atZone(zone).toLocalDate()
    return when (date) {
        today -> DayGroup.Today
        today.minusDays(1) -> DayGroup.Yesterday
        else -> DayGroup.Older
    }
}

/** Calls in a row with the same person, of the same kind and on the same day, newest first. */
internal data class CallRun(val calls: List<CallEntry>) {
    val latest: CallEntry get() = calls.first()
    val count: Int get() = calls.size
}

/**
 * Joins a list that is newest first into runs. Hidden callers are never joined, as they may be
 * different people.
 */
internal fun callRuns(calls: List<CallEntry>, zone: ZoneId): List<CallRun> {
    val runs = mutableListOf<MutableList<CallEntry>>()
    for (call in calls) {
        val previous = runs.lastOrNull()?.last()
        val person = call.party.personId
        val joins = previous != null && person != null && previous.party.personId == person &&
            previous.kind == call.kind &&
            previous.startedAt.atZone(zone).toLocalDate() == call.startedAt.atZone(zone).toLocalDate()
        if (joins) runs.last().add(call) else runs.add(mutableListOf(call))
    }
    return runs.map { CallRun(it) }
}

private val earliest: Duration = Duration.ofMinutes(-1)
private val latestAfter: Duration = Duration.ofMinutes(10)

/**
 * The message left on [call]: the one that names it, or, for a missed or declined call, one from the
 * same person that arrived just after it and names no call.
 */
internal fun messageFor(call: CallEntry, messages: List<VoiceMessage>): VoiceMessage? =
    messages.firstOrNull { it.call == call.id } ?: messages.firstOrNull { message ->
        val after = Duration.between(call.startedAt, message.receivedAt)
        (call.kind == CallKind.Missed || call.kind == CallKind.Rejected) &&
            message.call == null &&
            message.party.personId != null && message.party.personId == call.party.personId &&
            after >= earliest && after <= latestAfter
    }
