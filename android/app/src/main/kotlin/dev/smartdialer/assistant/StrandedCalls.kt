// A call the assistant had when the app's process ended. The caller is then on an answered call with
// the microphone off and nobody there. When Android hands the call to a new process, the assistant
// is not started again on it: the user is rung and the call shown, and if nobody comes it is ended.
// An emergency call is given the microphone and never ended.
//
// This relies on Android binding the call service again after the process ends, which has not been
// tried on a phone. Where Android hands the call to the phone's own dialer instead, that shows it.

package dev.smartdialer.assistant

import android.content.Context
import android.util.Log
import dev.smartdialer.domain.assistant.AssistantFailure
import dev.smartdialer.domain.assistant.AssistantLimits
import dev.smartdialer.domain.assistant.RingReason
import dev.smartdialer.domain.assistant.UserAlert
import dev.smartdialer.domain.telecom.ActionResult
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.domain.telecom.TelecomGateway
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.PhoneCall
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Duration
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

private const val TAG = "SmartDialerAssistant"

/** How long a call marked as the assistant's may still show as ringing in a new process. */
internal val ANSWER_GRACE: Duration = Duration.ofSeconds(3)

/** How long an ended call may take to go before the user is rung again. */
private val END_LIMIT: Duration = Duration.ofSeconds(10)

/**
 * Which call the assistant has, as it is kept on disk. [createdAt] is Android's own time of the
 * call's creation, which stays the same across processes. Nothing about the other person is kept.
 */
internal interface OwnedCallMarker {
    fun read(): Long?

    /** True only when it is on disk as this returns. Slow: never called on the main thread. */
    fun write(createdAt: Long): Boolean

    /** Slow, like [write]. */
    fun clear()
}

/** [OwnedCallMarker] in a preference file of its own. */
internal class PreferenceOwnedCallMarker(context: Context) : OwnedCallMarker {
    // Opened when first used, which is off the main thread.
    private val saved by lazy { context.getSharedPreferences("assistant_owned_call", Context.MODE_PRIVATE) }

    override fun read(): Long? = if (saved.contains(KEY)) saved.getLong(KEY, 0) else null

    // Committed, not applied: the process may end at any moment after this.
    override fun write(createdAt: Long): Boolean = saved.edit().putLong(KEY, createdAt).commit()

    override fun clear() {
        saved.edit().remove(KEY).commit()
    }

    private companion object {
        const val KEY = "created_at"
    }
}

/** What the stranded call rules work with. */
internal class StrandedWorld(
    /** The phone itself, never the controls the user's screens are given. */
    val phone: TelecomGateway,
    val alert: UserAlert,
    /** Android's creation time of a live call, or null when the call is not there. */
    val createdAt: (CallId) -> Long?,
    /** An emergency call, or one that may be a call back after one. In doubt, true. */
    val emergency: (PhoneCall) -> Boolean,
    /** Which call is held here may have changed. */
    val changed: () -> Unit,
)

/**
 * Make it before the assistant can mark a call, and use it on the main thread with a [scope] on that
 * thread. [start] once or more.
 */
internal class StrandedCalls(
    private val marker: OwnedCallMarker,
    private val world: StrandedWorld,
    private val scope: CoroutineScope,
    private val ringLimit: Duration = AssistantLimits().ringUser,
    private val log: (String) -> Unit = { Log.w(TAG, it) },
    /** Where the mark is read: off the main thread, since a ringing call must not wait for a file. */
    private val reading: CoroutineContext = EmptyCoroutineContext,
    /** Where the mark is written and cleared: off the main thread. */
    private val writing: CoroutineContext = EmptyCoroutineContext,
) : AssistantControls {
    /** Held for each change to the mark, so that changes are made in the order asked for. */
    private val changes = Mutex()

    /** What an earlier process left behind, once read and until it has been dealt with. */
    private var left: Long? = null

    /** Whether [left] holds what there is to hold: read, or replaced by a mark of this process. */
    private var known = false
    private var held: CallId? = null
    private var heardMuted = false
    private var waiting: Job? = null
    private var grace: Job? = null
    private var started = false

    /** Whether a call of an earlier process waits for the user. */
    val pending: Boolean get() = held != null

    fun holds(call: CallId): Boolean = held == call

    fun start() {
        if (started) return
        started = true
        scope.launch {
            val before = withContext(reading) { attempt { marker.read() } }
            if (!known) {
                left = before
                known = true
            }
            world.phone.calls.collect { calls -> follow(calls) }
        }
        scope.launch {
            world.phone.audio.collect { audio ->
                if (held == null) return@collect
                if (audio.muted) {
                    heardMuted = true
                } else if (heardMuted) {
                    // Turned on from outside the app: someone is there.
                    takeOver()
                }
            }
        }
    }

    /**
     * The assistant is about to answer [call]. True only once the mark is on disk; otherwise the
     * call must not be answered. The wait can be given up, and [released] then removes a mark that
     * still arrives.
     */
    suspend fun mark(call: CallId): Boolean {
        // Without a creation time, which Android may give as zero, a mark would name no call.
        val created = attempt { world.createdAt(call) }?.takeIf { it > 0 } ?: return false
        left = null
        known = true
        // A wait on an earlier process's mark must not go on to clear this one.
        grace?.cancel()
        grace = null
        return change { marker.write(created) }.await() == true
    }

    /** The assistant has let its call go. */
    fun released() {
        // Before the mark has been read, it may be one that still has to be dealt with.
        if (known && held == null && left == null) change { marker.clear() }
    }

    private fun follow(calls: List<PhoneCall>) {
        val mine = held
        if (mine != null) {
            val call = calls.firstOrNull { it.id == mine }
            if (call == null || call.state == CallState.Disconnected) {
                release(unmute = false)
            } else if (calls.any { it.state != CallState.Disconnected && world.emergency(it) }) {
                giveMicrophone()
            }
            return
        }
        val wanted = left ?: return
        val call = calls.firstOrNull { world.createdAt(it.id) == wanted } ?: return
        when (call.state) {
            // An emergency call is treated differently, so it is first known which this is. The
            // microphone stays as the earlier process left it for that moment.
            CallState.Active, CallState.Holding -> if (!call.emergencyUndecided) recover(call)

            // The answer may still be on its way. A call that goes on ringing rings as any other.
            CallState.Ringing -> if (grace == null) {
                grace = scope.launch {
                    delay(ANSWER_GRACE.toMillis())
                    forget()
                }
            }

            else -> forget()
        }
    }

    private fun recover(call: PhoneCall) {
        grace?.cancel()
        left = null
        held = call.id
        world.changed()
        if (world.emergency(call)) {
            world.phone.setMuted(false)
            ring(call.id, RingReason.Emergency)
            return
        }
        // Nothing of the room is heard until the user is there.
        world.phone.setMuted(true)
        heardMuted = world.phone.audio.value.muted
        val rung = ring(call.id, RingReason.Failed(AssistantFailure.Unexpected))
        waiting = scope.launch {
            if (rung) delay(ringLimit.toMillis())
            if (held == call.id) end(call.id)
        }
    }

    private suspend fun end(call: CallId) {
        if (world.phone.send(call, CallAction.End) == ActionResult.Requested) delay(END_LIMIT.toMillis())
        // Still here, so only the user can help.
        if (held == call) ring(call, RingReason.CouldNotEnd)
    }

    /** An emergency call needs the user, who gets the microphone. Nothing is ended from then on. */
    private fun giveMicrophone() {
        val job = waiting ?: return
        waiting = null
        job.cancel()
        heardMuted = false
        world.phone.setMuted(false)
    }

    private fun ring(call: CallId, reason: RingReason): Boolean = attempt { world.alert.ring(call, reason) } != null

    private fun takeOver() = release(unmute = true)

    private fun release(unmute: Boolean) {
        val call = held ?: return
        // Cleared first: what follows can run code that comes back here.
        held = null
        waiting?.cancel()
        waiting = null
        attempt { world.alert.stop(call) }
        if (unmute) world.phone.setMuted(false)
        forget()
        world.changed()
    }

    private fun forget() {
        left = null
        grace?.cancel()
        grace = null
        change { marker.clear() }
    }

    /** One change to the mark, made after those asked for before it. Null if it failed. */
    private fun <T> change(action: () -> T): Deferred<T?> = scope.async(start = CoroutineStart.UNDISPATCHED) {
        changes.withLock { withContext(writing) { attempt(action) } }
    }

    override fun onAnswer(call: CallId): Boolean {
        if (held == call) {
            takeOver()
            return true
        }
        // The user answers the marked call while it still rings: it is theirs.
        if (left != null && world.createdAt(call) == left) forget()
        return false
    }

    override fun onHangUp(call: CallId): Boolean {
        if (held == call) release(unmute = true)
        return false
    }

    override fun onDecline(call: CallId): Boolean = onHangUp(call)

    override fun onUnmute(): Boolean {
        if (held == null) return false
        takeOver()
        return true
    }

    @Suppress("TooGenericExceptionCaught")
    private fun <T> attempt(action: () -> T): T? = try {
        action()
    } catch (e: Exception) {
        log("Looking after a call of an earlier process failed in part: ${e.javaClass.simpleName}")
        null
    }
}

/** [controls] asked in turn, until one of them has dealt with the press. */
internal class ControlsInTurn(private val controls: List<AssistantControls>) : AssistantControls {
    override fun onAnswer(call: CallId) = controls.any { it.onAnswer(call) }

    override fun onHangUp(call: CallId) = controls.any { it.onHangUp(call) }

    override fun onDecline(call: CallId) = controls.any { it.onDecline(call) }

    override fun onUnmute() = controls.any { it.onUnmute() }
}
