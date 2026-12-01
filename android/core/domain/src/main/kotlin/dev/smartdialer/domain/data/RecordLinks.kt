// Which entry of the call history each saved record is about. The app saves a record while a call
// is live, before Android has written the call to its log, so the two have different ids. They are
// matched by who the call was with and when.

package dev.smartdialer.domain.data

import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.Party
import dev.smartdialer.model.SavedCall
import java.time.Duration
import java.time.Instant

/** The log dates a call from its start, which may be a little after the record's own clock. */
private val CLOCKS_APART: Duration = Duration.ofSeconds(5)

/** The longest a call rings, or is dialed, before it connects. */
private val LONGEST_BEFORE_CONNECTING: Duration = Duration.ofMinutes(3)

/** Fewer digits than this at the end of a number do not tell two numbers to be the same. */
private const val ENOUGH_DIGITS = 7

private val NEVER_CONNECTED = setOf(CallKind.Missed, CallKind.Rejected, CallKind.Blocked)

/**
 * For each record of [saved] that is about one of [calls], the id of that call. A record whose id is
 * a call's own belongs to it. Any other belongs to the latest call with the same number that began
 * at or shortly before the record's time and could have connected. A hidden number matches only a
 * hidden number. What matches nothing is left out.
 */
fun linkRecords(calls: List<CallEntry>, saved: Map<CallId, SavedCall>): Map<CallId, CallId> {
    val listed = calls.map { it.id }.toSet()
    val byNumberEnd = calls
        .filter(::couldHaveRecords)
        .groupBy { numberEnd(it.party) }
    return saved.mapNotNull { (id, record) ->
        if (id in listed) return@mapNotNull id to id
        val found = byNumberEnd[numberEnd(record.party)].orEmpty()
            .filter { sameParty(it.party, record.party) }
            .filter {
                val after = Duration.between(it.startedAt, record.startedAt)
                after >= CLOCKS_APART.negated() && after <= LONGEST_BEFORE_CONNECTING
            }
            .maxByOrNull { it.startedAt }
        found?.let { id to it.id }
    }.toMap()
}

/**
 * The times a record of one of [calls] may be dated at when it is not saved under the call's own
 * id. Spans that touch are joined; they are given oldest first.
 */
fun linkSpans(calls: List<CallEntry>): List<ClosedRange<Instant>> {
    val spans = mutableListOf<ClosedRange<Instant>>()
    calls.filter(::couldHaveRecords).map { it.startedAt }.sorted().forEach { start ->
        val from = start.minus(CLOCKS_APART)
        val to = start.plus(LONGEST_BEFORE_CONNECTING)
        val last = spans.lastOrNull()
        if (last != null && from <= last.endInclusive) {
            spans[spans.lastIndex] = last.start..maxOf(to, last.endInclusive)
        } else {
            spans.add(from..to)
        }
    }
    return spans
}

private fun couldHaveRecords(call: CallEntry) = !(call.kind in NEVER_CONNECTED && call.duration.isZero)

private fun digits(party: Party): String? = (party as? Party.Known)?.number?.normalized()?.raw

private fun numberEnd(party: Party): String? = digits(party)?.takeLast(ENOUGH_DIGITS)

private fun sameParty(one: Party, other: Party): Boolean {
    val first = digits(one)
    val second = digits(other)
    if (first == null || second == null) return first == second
    val shorter = minOf(first.length, second.length)
    return first == second || (shorter >= ENOUGH_DIGITS && (first.endsWith(second) || second.endsWith(first)))
}
