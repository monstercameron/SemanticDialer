package dev.smartdialer.platform.telecom.incall

import android.telecom.Call
import android.util.Log
import dev.smartdialer.platform.telecom.gestures.CallGestures
import dev.smartdialer.platform.telecom.screening.CallSignals
import dev.smartdialer.platform.telecom.screening.screenedCall
import kotlinx.coroutines.flow.StateFlow
import java.time.Instant

private const val TAG = "SmartDialerInCall"

/**
 * One binding of the app's in-call service. The service makes one with
 * `CallModule.inCallSession` and tells it everything listed on its functions. Call it on the main
 * thread. Nothing here ever throws into the service.
 */
class InCallSession internal constructor(
    private val coordinator: InCallCoordinator<Call>,
    gestures: CallGestures,
    private val now: () -> Instant,
    private val closed: () -> Unit,
) {
    private val watched = mutableSetOf<Call>()
    private var released = false

    /** What to show about each caller who has rung: verification, likely spam, a listed name. */
    val signals: StateFlow<Map<Call, CallSignals>> = coordinator.signals

    /** While true, the ringing screen must ignore touches on Answer and Decline. */
    val touchBlocked: StateFlow<Boolean> = gestures.touchBlocked

    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) = safely { coordinator.changed() }

        override fun onDetailsChanged(call: Call, details: Call.Details) = safely { coordinator.changed() }
    }

    /** From `InCallService.onCallAdded`. It may reject a hidden caller a moment later. */
    fun callAdded(call: Call) = safely {
        if (released || !watched.add(call)) return@safely
        call.registerCallback(callback)
        coordinator.added(Observed(call))
    }

    /** From `InCallService.onCallRemoved`. */
    fun callRemoved(call: Call) = safely {
        if (!watched.remove(call)) return@safely
        call.unregisterCallback(callback)
        coordinator.removed(call)
    }

    /** From `InCallService.onSilenceRinger`. */
    fun silenceRinger() = safely { coordinator.silenced() }

    /** From `onUnbind` and `onDestroy`. Safe to repeat; the session is of no further use. */
    fun release() = safely {
        if (released) return@safely
        released = true
        watched.forEach { it.unregisterCallback(callback) }
        watched.clear()
        coordinator.release()
        closed()
    }

    private inner class Observed(override val key: Call) : ObservedCall<Call> {
        override fun facts() = InCallFacts(
            screenedCall(key.details, now()),
            ringing = key.details.state == Call.STATE_RINGING,
        )

        override fun rejectUnwanted() = key.reject(Call.REJECT_REASON_UNWANTED)
    }

    private fun safely(action: () -> Unit) {
        try {
            action()
        } catch (e: RuntimeException) {
            Log.w(TAG, "A call could not be followed", e)
        }
    }
}
