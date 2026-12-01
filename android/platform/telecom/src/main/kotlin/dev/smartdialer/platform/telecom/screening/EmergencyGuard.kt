package dev.smartdialer.platform.telecom.screening

import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.platform.telecom.KeyValueStore
import java.time.Duration
import java.time.Instant

/**
 * How long after an emergency call, or an emergency callback, every call rings. Android pauses its
 * own blocked numbers for a time the carrier sets, two hours unless it says otherwise.
 */
val EMERGENCY_PAUSE: Duration = Duration.ofHours(2)

private const val KEY = "emergency"

/** Notices emergency calls, so that nothing stands between the user and a call back. */
class EmergencyGuard(
    private val store: KeyValueStore,
    private val numbers: EmergencyNumbers,
    private val time: TimeSource,
    val window: Duration = EMERGENCY_PAUSE,
) {
    /** Throws when the phone cannot tell. */
    fun isEmergencyNumber(number: PhoneNumber): Boolean = numbers.isEmergency(number)

    /** Call for every number about to be called. Never throws, so it cannot get in a call's way. */
    fun noteDialed(number: PhoneNumber) {
        try {
            if (numbers.isEmergency(number)) note(time.now())
        } catch (_: Exception) {
            // The call history is the second way to learn of it.
        }
    }

    /** Remembers what Android said about [call], so that later calls ring too. Never throws. */
    fun noteCallback(call: ScreenedCall) {
        val at = when {
            call.emergencyCallbackMode -> time.now()
            else -> call.lastEmergencyCallbackAt?.takeIf(::recent)
        } ?: return
        try {
            note(at)
        } catch (_: Exception) {
            // Android says so again with the next call.
        }
    }

    /** Whether [call] may be a call back after an emergency. Throws when that cannot be read. */
    fun callbackExpected(call: ScreenedCall): Boolean = markedAsCallback(call) ||
        store.read(KEY)?.toLongOrNull()?.let { recent(Instant.ofEpochMilli(it)) } == true

    /** Whether Android itself marks [call] as a callback. */
    fun markedAsCallback(call: ScreenedCall): Boolean =
        call.emergencyCallbackMode || call.lastEmergencyCallbackAt?.let(::recent) == true

    /**
     * The newest call in [calls] that shows an emergency number called lately, or null. Throws when
     * the phone cannot tell.
     */
    fun latestInHistory(calls: List<CallEntry>): CallEntry? = calls.filter {
        val number = (it.party as? Party.Known)?.number
        it.kind == CallKind.Outgoing && number != null && recent(it.startedAt) && numbers.isEmergency(number)
    }.maxByOrNull { it.startedAt }

    /** Remembers an emergency call found in the call history, made [at] that time. Never throws. */
    fun noteFound(at: Instant) {
        try {
            note(at)
        } catch (_: Exception) {
            // The history still shows it.
        }
    }

    // A time ahead of the clock counts too: the clock may have been set back.
    private fun recent(at: Instant) = Duration.between(at, time.now()).abs() <= window

    private fun note(at: Instant) = store.write(KEY, at.toEpochMilli().toString())
}
