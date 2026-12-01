package dev.smartdialer.androiddata.calllog

import dev.smartdialer.domain.data.personId
import dev.smartdialer.model.CallEntry
import java.time.LocalDate
import java.time.ZoneId

/** Calls in a row with the same person and of the same kind, newest first. Never empty. */
data class CallGroup(val calls: List<CallEntry>) {
    val latest: CallEntry get() = calls.first()
    val count: Int get() = calls.size
}

/** The calls of one day. */
data class CallDay(val date: LocalDate, val groups: List<CallGroup>)

/**
 * Splits a list that is newest first into days of [zone] and, within a day, into groups. Hidden
 * callers are never grouped, as they may be different people.
 */
fun groupByDay(calls: List<CallEntry>, zone: ZoneId): List<CallDay> {
    val days = mutableListOf<Pair<LocalDate, MutableList<MutableList<CallEntry>>>>()
    for (call in calls) {
        val date = call.startedAt.atZone(zone).toLocalDate()
        if (days.lastOrNull()?.first != date) days.add(date to mutableListOf())
        val groups = days.last().second
        val previous = groups.lastOrNull()?.last()
        val person = call.party.personId
        if (previous != null && person != null && previous.party.personId == person && previous.kind == call.kind) {
            groups.last().add(call)
        } else {
            groups.add(mutableListOf(call))
        }
    }
    return days.map { (date, groups) -> CallDay(date, groups.map(::CallGroup)) }
}
