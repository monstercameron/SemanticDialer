package dev.smartdialer.platform.telecom.incall

import android.telecom.PhoneAccountHandle
import dev.smartdialer.model.GestureSettings
import dev.smartdialer.platform.telecom.gestures.CallGestures
import dev.smartdialer.platform.telecom.screening.CallSignals
import dev.smartdialer.platform.telecom.screening.CallTreatment
import dev.smartdialer.platform.telecom.screening.DeadlineScreening
import dev.smartdialer.platform.telecom.screening.EmergencyDecisions
import dev.smartdialer.platform.telecom.screening.EmergencyGuard
import dev.smartdialer.platform.telecom.screening.EmergencyStanding
import dev.smartdialer.platform.telecom.screening.RememberedCall
import dev.smartdialer.platform.telecom.screening.SCREENING_LIMIT
import dev.smartdialer.platform.telecom.screening.ScreenedCall
import dev.smartdialer.platform.telecom.screening.ScreenedDirection
import dev.smartdialer.platform.telecom.screening.ScreeningJournal
import dev.smartdialer.platform.telecom.screening.ScreeningOutcome
import dev.smartdialer.platform.telecom.screening.ScreeningSource
import dev.smartdialer.platform.telecom.screening.ScreeningVerdict
import dev.smartdialer.platform.telecom.within
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the in-call service sees of one call. */
internal data class InCallFacts(val call: ScreenedCall, val ringing: Boolean) {
    val ringingIn: Boolean get() = ringing && call.direction != ScreenedDirection.Outgoing
}

/** One call of the in-call service. */
internal interface ObservedCall<K : Any> {
    val key: K

    fun facts(): InCallFacts

    /** Rejects the call as unwanted. */
    fun rejectUnwanted()
}

/** What the sensors were last set up for. */
private data class Watched<K>(val first: K?, val ringing: Map<K, PhoneAccountHandle?>, val marked: Boolean)

/**
 * What happens to calls once they reach the in-call service: hidden callers, whom screening never
 * sees, are judged by the same rules; the call screen learns what is known about each caller; and
 * the sensors follow the ringing call. Main thread only, and nothing is read from disk on it.
 */
internal class InCallCoordinator<K : Any>(
    private val screening: DeadlineScreening,
    /** What is known about a caller, without acting on it. */
    private val signalsFor: suspend (ScreenedCall) -> CallSignals,
    private val journal: ScreeningJournal,
    private val emergency: EmergencyGuard,
    /** The one decision of each call about emergency callbacks. */
    private val decisions: EmergencyDecisions,
    private val gestures: CallGestures,
    private val gestureSettings: suspend () -> GestureSettings,
    /** Ends the noise of one ringing call. It goes on ringing, and no other call is touched. */
    private val silenceCall: (K) -> Unit,
    /** Ends all ringing noise, because the user asked for that. */
    private val silenceRinger: () -> Unit,
    /** Runs on the main thread and ends with [release]. */
    private val scope: CoroutineScope,
    /** Where lookups with a time limit run, off the main thread. It needs a supervisor job. */
    private val lookups: CoroutineScope,
    private val log: (String) -> Unit = {},
) {
    private val calls = LinkedHashMap<K, ObservedCall<K>>()
    private val arrived = mutableSetOf<K>()
    private val awaitingAccount = mutableSetOf<K>()
    private val silenced = mutableSetOf<K>()
    private var watched = Watched<K>(null, emptyMap(), marked = false)
    private var settingsLoad: Job? = null

    private val known = MutableStateFlow<Map<K, CallSignals>>(emptyMap())

    /** What to show about each caller who has rung. */
    val signals: StateFlow<Map<K, CallSignals>> = known.asStateFlow()

    fun added(call: ObservedCall<K>) {
        calls[call.key] = call
        val facts = call.facts()
        if (facts.call.direction == ScreenedDirection.Outgoing) {
            facts.call.number?.let { number -> lookups.launch { emergency.noteDialed(number) } }
        }
        refresh()
    }

    fun changed() = refresh()

    fun removed(key: K) {
        calls.remove(key)
        arrived.remove(key)
        awaitingAccount.remove(key)
        silenced.remove(key)
        known.update { it - key }
        refresh()
    }

    /** The user silenced the ringing, with a key or by turning the phone over. */
    fun silenced() {
        silenced.addAll(watched.ringing.keys)
        gestures.flipNotNeeded()
    }

    /** The sensor saw the phone turned face down. */
    fun flipped() {
        silenced()
        silenceRinger()
    }

    /** The service is going away. */
    fun release() {
        calls.clear()
        arrived.clear()
        awaitingAccount.clear()
        silenced.clear()
        watched = Watched(null, emptyMap(), marked = false)
        settingsLoad?.cancel()
        gestures.stop()
        known.value = emptyMap()
    }

    private fun refresh() {
        val ringingCalls = calls.values.filter { it.facts().ringingIn }
        // A call whose caller cannot be read yet is looked at again when it changes.
        ringingCalls.filter { it.facts().call.party != null && arrived.add(it.key) }.forEach(::arrive)
        val standing = ringingCalls.map { decisions.of(it.facts().call) }
        ringingCalls.forEach(::screenWithAccount)
        val now = Watched(
            ringingCalls.firstOrNull()?.key,
            ringingCalls.associate { it.key to it.facts().call.account },
            standing.any { it.standing == EmergencyStanding.Possible },
        )
        if (now == watched) return
        watched = now
        settingsLoad?.cancel()
        gestures.stop()
        val first = now.first ?: return
        settingsLoad = scope.launch {
            // Nothing the sensors do may stand between the user and a call back after an emergency.
            if (standing.any { it.possible() }) return@launch
            // Without the settings the sensors stay off.
            val settings = lookUp("gesture settings", gestureSettings) ?: return@launch
            if (watched != now) return@launch
            gestures.update(first, settings)
            stopFlipIfAllSilent()
        }
    }

    private fun stopFlipIfAllSilent() {
        if (silenced.containsAll(watched.ringing.keys)) gestures.flipNotNeeded()
    }

    private fun arrive(call: ObservedCall<K>) {
        val facts = call.facts().call
        // Started now, so that it is under way before anything asks.
        decisions.of(facts)
        val fresh = journal.findFresh(facts.createdAt, facts.number)
        publish(call.key, fresh?.signals ?: CallSignals(facts.verification))
        if (fresh != null) {
            useRemembered(call, fresh)
            return
        }
        scope.launch {
            // What an earlier process decided is on disk.
            val saved = lookUp("journal") { Saved(journal.find(facts.createdAt, facts.number)) }?.call
            if (call.key !in calls) return@launch
            when {
                saved != null -> useRemembered(call, saved)

                facts.hidden -> screen(call.key, facts)

                facts.number != null -> {
                    val found = lookUp("caller") { signalsFor(facts) } ?: return@launch
                    publish(call.key, found)
                }
            }
        }
    }

    private fun useRemembered(call: ObservedCall<K>, saved: RememberedCall) {
        publish(call.key, saved.signals)
        if (saved.record.outcome == ScreeningOutcome.AwaitingAccount &&
            saved.record.createdAt == call.facts().call.createdAt
        ) {
            awaitingAccount += call.key
            screenWithAccount(call)
        }
    }

    private fun screenWithAccount(call: ObservedCall<K>) {
        val facts = call.facts()
        if (facts.ringingIn && facts.call.account != null && awaitingAccount.remove(call.key)) {
            screen(call.key, facts.call)
        }
    }

    private fun screen(key: K, facts: ScreenedCall) {
        screening.start(facts, ScreeningSource.InCall) { verdict ->
            scope.launch {
                val call = calls[key] ?: return@launch
                if (verdict.outcome == ScreeningOutcome.AwaitingAccount) {
                    awaitingAccount += key
                    screenWithAccount(call)
                } else {
                    apply(key, facts, verdict)
                }
            }
        }
    }

    /** Acts on the decision once there is enough evidence, if the call still rings. */
    private fun apply(key: K, screened: ScreenedCall, verdict: ScreeningVerdict) {
        val call = calls[key]?.takeIf { it.facts().ringingIn } ?: return
        val now = call.facts().call
        if (now.createdAt != screened.createdAt || now.party != screened.party) return
        publish(key, verdict.signals)
        // No rule touches a call that is, or may be, an emergency callback.
        if (decisions.of(now).standing != EmergencyStanding.RuledOut) return
        when (verdict.treatment) {
            CallTreatment.Block -> call.rejectUnwanted()

            CallTreatment.Silence -> {
                silenced.add(key)
                stopFlipIfAllSilent()
                silenceCall(key)
            }

            CallTreatment.Ring -> Unit
        }
    }

    private fun publish(key: K, signals: CallSignals) {
        if (key in calls) known.update { it + (key to signals) }
    }

    private suspend fun <T : Any> lookUp(what: String, block: suspend () -> T): T? = try {
        within(lookups, SCREENING_LIMIT, block)
    } catch (e: Exception) {
        log("The $what could not be read: ${e.javaClass.simpleName}")
        null
    }

    /** What the journal gave, which may be nothing. */
    private class Saved(val call: RememberedCall?)
}
