package dev.smartdialer.platform.telecom.screening

import dev.smartdialer.domain.lists.ImportedListId
import dev.smartdialer.domain.lists.ListMatch
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.domain.rules.RuleReason
import dev.smartdialer.model.CallerVerification
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RuleAction
import dev.smartdialer.model.RuleId
import dev.smartdialer.platform.telecom.KeyValueStore
import java.time.Duration
import java.time.Instant

/** Which service decided: screening before the call rang, or the in-call service while it rang. */
enum class ScreeningSource { Screening, InCall }

/** What was done to one call. It holds no number; join it to the call history by [createdAt]. */
data class ScreeningRecord(
    val createdAt: Instant,
    val decidedAt: Instant,
    val treatment: CallTreatment,
    val reason: RuleReason?,
    val wanted: RuleAction,
    val outcome: ScreeningOutcome,
    /** Android's call history has no place for this, so it is kept here. */
    val verification: CallerVerification,
    val likelySpam: Boolean,
    val source: ScreeningSource,
    /** The do-not-call registry that lists the number, to say so again about a call that still rings. */
    val doNotCall: ListMatch? = null,
)

/** A decision with what is only kept while the process lives. */
data class RememberedCall(val record: ScreeningRecord, val signals: CallSignals, val number: PhoneNumber?)

private const val KEY = "journal"

/** The fields of one saved line, and of one that also names a do-not-call registry. */
private const val FIELDS = 9
private const val FIELDS_REGISTERED = 12

/** How long a decision can be found by the number alone. */
private val BY_NUMBER: Duration = Duration.ofMinutes(1)

/**
 * What this module did to recent calls. The in-call service finds the decision about a ringing call
 * here. Safe to use from any thread.
 */
class ScreeningJournal(
    private val store: KeyValueStore,
    private val time: TimeSource,
    private val capacity: Int = 100,
) {
    private val fresh = ArrayDeque<RememberedCall>()

    /** Keeps [call] in memory. Quick, so that it can come before Android is answered. */
    fun remember(call: RememberedCall) {
        synchronized(fresh) {
            fresh.addFirst(call)
            while (fresh.size > capacity) fresh.removeLast()
        }
    }

    /** Saves what is remembered. Writes a file: call it off the main thread. */
    @Synchronized
    fun persist() = store.write(KEY, merged().joinToString("\n", transform = ::encode))

    /** The newest first. Reads a file: call it off the main thread. */
    @Synchronized
    fun recent(): List<ScreeningRecord> = merged()

    /**
     * The decision about a call, of those made in this process: the one made at [createdAt], or
     * else one made just now about [number]. Reads no file, so a ringing call can ask on any thread.
     */
    fun findFresh(createdAt: Instant, number: PhoneNumber?): RememberedCall? = synchronized(fresh) {
        val wanted = number?.normalized()
        val now = time.now()
        fresh.firstOrNull { it.record.createdAt == createdAt }
            ?: fresh.firstOrNull {
                wanted != null &&
                    it.number?.normalized() == wanted &&
                    Duration.between(it.record.decidedAt, now).abs() <= BY_NUMBER
            }
    }

    /**
     * The decision about a call: as [findFresh], or else the one saved for [createdAt], which is
     * all that can find it after the process has ended. Reads a file: call it off the main thread.
     */
    fun find(createdAt: Instant, number: PhoneNumber?): RememberedCall? {
        findFresh(createdAt, number)?.let { return it }
        val saved = saved().firstOrNull { it.createdAt == createdAt } ?: return null
        val signals = CallSignals(saved.verification, saved.likelySpam, doNotCall = saved.doNotCall)
        return RememberedCall(saved, signals, null)
    }

    private fun saved(): List<ScreeningRecord> = store.read(KEY).orEmpty().lines().mapNotNull(::decode)

    private fun merged(): List<ScreeningRecord> = (synchronized(fresh) { fresh.map { it.record } } + saved())
        .distinctBy { it.createdAt to it.source }
        .sortedByDescending { it.decidedAt }
        .take(capacity)
}

private val simpleReasons = listOf(
    RuleReason.EmergencyCallback,
    RuleReason.EmergencyNumber,
    RuleReason.Contact,
    RuleReason.ContactsUnavailable,
    RuleReason.BlockedNumber,
    RuleReason.HiddenNumber,
    RuleReason.LikelySpam,
    RuleReason.UnknownCaller,
    RuleReason.NothingMatched,
)

private const val RULE = "Rule:"

private fun encodeReason(reason: RuleReason?): String = when (reason) {
    null -> ""
    is RuleReason.Rule -> RULE + reason.id.value.filterNot { it == '\t' || it == '\n' || it == '\r' }
    else -> reason.toString()
}

private fun decodeReason(text: String): RuleReason? = if (text.startsWith(RULE)) {
    RuleReason.Rule(RuleId(text.removePrefix(RULE)))
} else {
    simpleReasons.firstOrNull { it.toString() == text }
}

private fun encode(record: ScreeningRecord): String = listOf(
    record.createdAt.toEpochMilli(),
    record.decidedAt.toEpochMilli(),
    record.treatment.name,
    encodeReason(record.reason),
    record.wanted.name,
    record.outcome.name,
    record.verification.name,
    record.likelySpam,
    record.source.name,
).plus(record.doNotCall?.let(::registry).orEmpty()).joinToString("\t")

// The registry's file, which holds no number of the call: only exact numbers count as registered.
private fun registry(match: ListMatch): List<Any> = listOf(
    match.list.value,
    match.importedAt.toEpochMilli(),
    match.sourceName.filterNot { it == '\t' || it == '\n' || it == '\r' },
)

/** Null for a line that cannot be read. */
private fun decode(line: String): ScreeningRecord? {
    val parts = line.split('\t')
    if (parts.size != FIELDS && parts.size != FIELDS_REGISTERED) return null
    return try {
        ScreeningRecord(
            createdAt = Instant.ofEpochMilli(parts[0].toLong()),
            decidedAt = Instant.ofEpochMilli(parts[1].toLong()),
            treatment = CallTreatment.valueOf(parts[2]),
            reason = decodeReason(parts[3]),
            wanted = RuleAction.valueOf(parts[4]),
            outcome = ScreeningOutcome.valueOf(parts[5]),
            verification = CallerVerification.valueOf(parts[6]),
            likelySpam = parts[7].toBooleanStrict(),
            source = ScreeningSource.valueOf(parts[8]),
            doNotCall = if (parts.size == FIELDS) {
                null
            } else {
                ListMatch(
                    ImportedListId(parts[9].toLong()),
                    parts[11],
                    Instant.ofEpochMilli(parts[10].toLong()),
                    label = null,
                    byPrefix = false,
                )
            },
        )
    } catch (_: IllegalArgumentException) {
        null
    }
}
