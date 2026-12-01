package dev.smartdialer.platform.telecom.incall

import dev.smartdialer.model.GestureSettings
import dev.smartdialer.platform.telecom.gestures.CallGestures
import dev.smartdialer.platform.telecom.screening.CallSignals
import dev.smartdialer.platform.telecom.screening.CallTreatment
import dev.smartdialer.platform.telecom.screening.DeadlineScreening
import dev.smartdialer.platform.telecom.screening.EmergencyGuard
import dev.smartdialer.platform.telecom.screening.SCREENING_LIMIT
import dev.smartdialer.platform.telecom.screening.ScreenedCall
import dev.smartdialer.platform.telecom.screening.ScreenedDirection
import dev.smartdialer.platform.telecom.screening.ScreeningJournal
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

/**
 * What happens to calls once they reach the in-call service: hidden callers, whom screening never
 * sees, are judged by the same rules; the call screen learns what is known about each caller; and
 * the sensors follow the ringing call. Main thread only.
 */
internal class InCallCoordinator<K : Any>(
    private val screening: DeadlineScreening,
    /** What is known about a caller, without acting on it. */
    private val signalsFor: suspend (ScreenedCall) -> CallSignals,
    private val journal: ScreeningJournal,
    private val emergency: EmergencyGuard,
    private val gestures: CallGestures,
    private val gestureSettings: suspend () -> GestureSettings,
    /** Ends the noise of the ringing call. The call goes on ringing. */
    private val silenceRinger: () -> Unit,
    /** Runs on the main thread and ends with [release]. */
    private val scope: CoroutineScope,
    /** Where lookups with a time limit run. It needs a supervisor job. */
    private val lookups: CoroutineScope,
    private val log: (String) -> Unit = {},
) {
    private val calls = LinkedHashMap<K, ObservedCall<K>>()
    private val arrived = mutableSetOf<K>()
    private val silenced = mutableSetOf<K>()
    private var ringing: K? = null
    private var settingsLoad: Job? = null

    private val known = MutableStateFlow<Map<K, CallSignals>>(emptyMap())

    /** What to show about each caller who has rung. */
    val signals: StateFlow<Map<K, CallSignals>> = known.asStateFlow()

    fun added(call: ObservedCall<K>) {
        calls[call.key] = call
        val facts = call.facts()
        if (facts.call.direction == ScreenedDirection.Outgoing) facts.call.number?.let(emergency::noteDialed)
        refresh()
    }

    fun changed() = refresh()

    fun removed(key: K) {
        calls.remove(key)
        arrived.remove(key)
        silenced.remove(key)
        known.update { it - key }
        refresh()
    }

    /** The user silenced the ringing call, with a key or by turning the phone over. */
    fun silenced() {
        ringing?.let { silenced.add(it) }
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
        silenced.clear()
        ringing = null
        settingsLoad?.cancel()
        gestures.stop()
        known.value = emptyMap()
    }

    private fun refresh() {
        val ringingCalls = calls.values.filter { it.facts().ringingIn }
        // A call whose caller cannot be read yet is looked at again when it changes.
        ringingCalls.filter { it.facts().call.party != null && arrived.add(it.key) }.forEach(::arrive)
        val now = ringingCalls.firstOrNull()?.key
        if (now == ringing) return
        ringing = now
        settingsLoad?.cancel()
        gestures.stop()
        if (now == null) return
        settingsLoad = scope.launch {
            // Without the settings the sensors stay off.
            val settings = lookUp("gesture settings", gestureSettings) ?: return@launch
            if (ringing != now) return@launch
            gestures.update(now, settings)
            if (now in silenced) gestures.flipNotNeeded()
        }
    }

    private fun arrive(call: ObservedCall<K>) {
        val facts = call.facts().call
        emergency.noteCallback(facts)
        val remembered = try {
            journal.find(facts.createdAt, facts.number)
        } catch (e: RuntimeException) {
            log("The journal cannot be read: ${e.javaClass.simpleName}")
            null
        }
        publish(call.key, remembered?.signals ?: CallSignals(facts.verification))
        when {
            remembered != null -> Unit

            facts.hidden -> screening.start(facts, ScreeningSource.InCall) { verdict ->
                scope.launch { apply(call.key, verdict) }
            }

            facts.number != null -> scope.launch {
                val found = lookUp("caller") { signalsFor(facts) } ?: return@launch
                publish(call.key, found)
            }
        }
    }

    /** Acts on the decision about a hidden caller, if the call still rings. */
    private fun apply(key: K, verdict: ScreeningVerdict) {
        val call = calls[key]?.takeIf { it.facts().ringingIn } ?: return
        publish(key, verdict.signals)
        when (verdict.treatment) {
            CallTreatment.Block -> call.rejectUnwanted()

            CallTreatment.Silence -> {
                silenced.add(key)
                if (ringing == key) gestures.flipNotNeeded()
                silenceRinger()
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
}
