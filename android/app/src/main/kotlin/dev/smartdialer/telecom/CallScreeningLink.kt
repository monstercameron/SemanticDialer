// The call service's side of platform:telecom: screening of hidden callers, what is known about
// each caller, and the sensors while a call rings.

package dev.smartdialer.telecom

import android.telecom.Call
import android.util.Log
import dev.smartdialer.model.CallId
import dev.smartdialer.platform.telecom.CallModule
import dev.smartdialer.platform.telecom.incall.InCallSession
import dev.smartdialer.platform.telecom.screening.CallSignals
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private const val TAG = "SmartDialerScreening"

/** What the call screen reads of the call service's screening. Empty while there is no call. */
internal object ScreeningBoard {
    private val found = MutableStateFlow<Map<CallId, CallSignals>>(emptyMap())
    private val blocked = MutableStateFlow(false)
    private val warned = MutableStateFlow<Set<CallId>>(emptySet())

    /** What is known about each caller who has rung. */
    val signals: StateFlow<Map<CallId, CallSignals>> = found.asStateFlow()

    /** The calls marked as likely spam. */
    val spam: StateFlow<Set<CallId>> = warned.asStateFlow()

    /** While true, the ringing screen ignores touches: something covers the phone. */
    val touchBlocked: StateFlow<Boolean> = blocked.asStateFlow()

    fun show(signals: Map<CallId, CallSignals>) {
        found.value = signals
        warned.value = signals.filterValues { it.likelySpam }.keys
    }

    fun cover(covered: Boolean) {
        blocked.value = covered
    }

    fun clear() {
        show(emptyMap())
        cover(false)
    }
}

/**
 * One binding of the call service. Nothing here ever throws into the service: without it calls are
 * only not screened and the sensors stay off. Call it on the main thread.
 */
internal class CallScreeningLink(
    private val module: () -> CallModule,
    /** The app's id of a call, or null for a call it does not hold. */
    private val idOf: (Call) -> CallId?,
    /** Ends the app's noise for one ringing call, as a rule asks. */
    private val silenceCall: (CallId) -> Unit,
    /** Ends all of the app's ringing, as the user asks by turning the phone over. */
    private val silenceRinger: () -> Unit,
    private val scope: () -> CoroutineScope,
) {
    private var session: InCallSession? = null
    private var following: CoroutineScope? = null

    fun callAdded(call: Call) = safely { bound().callAdded(call) }

    fun callRemoved(call: Call) = safely { session?.callRemoved(call) }

    fun silenced() = safely { session?.silenceRinger() }

    fun release() = safely {
        following?.cancel()
        following = null
        val old = session
        session = null
        ScreeningBoard.clear()
        old?.release()
    }

    private fun bound(): InCallSession = session ?: module().inCallSession(
        silenceCall = { call -> idOf(call)?.let(silenceCall) },
        silenceRinger = silenceRinger,
    ).also { made ->
        session = made
        val follow = scope().also { following = it }
        follow.launch {
            made.signals.collect { all ->
                ScreeningBoard.show(all.mapNotNull { (call, known) -> idOf(call)?.let { it to known } }.toMap())
            }
        }
        follow.launch { made.touchBlocked.collect(ScreeningBoard::cover) }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun safely(action: () -> Unit) {
        try {
            action()
        } catch (e: Exception) {
            Log.w(TAG, "A call could not be screened: ${e.javaClass.simpleName}")
        }
    }
}
