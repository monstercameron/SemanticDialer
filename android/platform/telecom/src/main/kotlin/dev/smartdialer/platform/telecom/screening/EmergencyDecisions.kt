// The one decision, for each call, whether it is or may be an emergency call or a call back after
// one. Screening, ringing, the call screens, the sensors and recording all ask here, so that none of
// them can protect a call that another treats as ordinary.

package dev.smartdialer.platform.telecom.screening

import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.platform.telecom.within
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant

/** How long the saved record and the call history may take before a call counts as a possible callback. */
val EMERGENCY_LOOKUP_LIMIT: Duration = Duration.ofSeconds(2)

/** How many calls' decisions are kept. */
private const val REMEMBERED = 32

/** What one call turned out to be. */
enum class EmergencyFinding {
    /** A call back after an emergency call, or one made within that time. */
    Callback,

    /** The other party is an emergency number. */
    Number,

    /** Every check says it is neither. */
    RuledOut,

    /** A check could not be made. The call counts as one that may be a callback. */
    Unknown,
}

/** Where a call's decision stands. Anything but [RuledOut] protects the call. */
enum class EmergencyStanding {
    /** Still being looked into: for a moment after the call arrives. */
    Undecided,
    Possible,
    RuledOut,
}

/**
 * One call's decision. It only ever becomes stricter: once [standing] is
 * [EmergencyStanding.Possible] it stays so. Safe to use from any thread, and [standing] never
 * waits or reads anything.
 */
class CallEmergency {
    private val settled = CompletableDeferred<EmergencyFinding>()

    @Volatile
    private var marked = false

    val standing: EmergencyStanding
        get() = when {
            marked -> EmergencyStanding.Possible
            !settled.isCompleted -> EmergencyStanding.Undecided
            found() == EmergencyFinding.RuledOut -> EmergencyStanding.RuledOut
            else -> EmergencyStanding.Possible
        }

    @Volatile
    private var result: EmergencyFinding? = null

    // Set before [settled] completes, so it is there whenever that is completed.
    private fun found(): EmergencyFinding = result ?: EmergencyFinding.Unknown

    /** Android marks the call. */
    fun mark() {
        marked = true
    }

    /** The finding, waiting for it unless Android has already marked the call. */
    suspend fun finding(): EmergencyFinding {
        if (marked) return EmergencyFinding.Callback
        val answer = settled.await()
        return if (marked) EmergencyFinding.Callback else answer
    }

    /** Whether the call may be an emergency call or callback, once that has been decided. */
    suspend fun possible(): Boolean = finding() != EmergencyFinding.RuledOut

    /** Runs [action], on any thread, when the checks are done; at once if they already are. */
    fun onChecked(action: () -> Unit) {
        settled.invokeOnCompletion { action() }
    }

    /** The checks are done. Only the first answer counts. */
    fun settle(answer: EmergencyFinding) {
        synchronized(this) {
            if (result != null) return
            result = answer
        }
        settled.complete(answer)
    }
}

/**
 * Makes each call's decision once, from what Android says about the call, the app's own record of
 * emergency calls, the phone's list of emergency numbers and the call history, which also knows of
 * emergency calls made before the app was installed or running.
 */
class EmergencyDecisions(
    private val guard: EmergencyGuard,
    private val recentCalls: RecentCalls,
    private val time: TimeSource,
    /** Where the saved values and the history are read: off the main thread, with a supervisor job. */
    private val scope: CoroutineScope,
    private val limit: Duration = EMERGENCY_LOOKUP_LIMIT,
) {
    /** Android's creation time and the number name a call to both of Android's services. */
    private data class Identity(val createdAt: Instant, val number: PhoneNumber?)

    private val known = LinkedHashMap<Identity, CallEmergency>()

    /**
     * The decision about [call]. Returns at once and reads nothing on the calling thread. Whatever
     * Android marks the call with now counts, also when the call has been asked about before.
     */
    fun of(call: ScreenedCall): CallEmergency {
        val identity = Identity(call.createdAt, call.number?.let(PhoneNumber::normalized))
        var fresh = false
        val decision = synchronized(known) {
            known[identity] ?: CallEmergency().also {
                fresh = true
                known[identity] = it
                while (known.size > REMEMBERED) known.remove(known.keys.first())
            }
        }
        if (guard.markedAsCallback(call)) {
            val news = decision.standing != EmergencyStanding.Possible
            decision.mark()
            // So that later calls ring too.
            if (news) scope.launch { guard.noteCallback(call) }
        }
        if (fresh) {
            val checking = scope.launch { decision.settle(check(call)) }
            // Checks that never ran, because the scope has ended, protect the call.
            checking.invokeOnCompletion { decision.settle(EmergencyFinding.Unknown) }
        }
        return decision
    }

    // Whatever fails or is too slow, the call is protected.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun check(call: ScreenedCall): EmergencyFinding = try {
        within(scope, limit) { look(call) } ?: EmergencyFinding.Unknown
    } catch (_: Throwable) {
        currentCoroutineContext().ensureActive()
        EmergencyFinding.Unknown
    }

    private suspend fun look(call: ScreenedCall): EmergencyFinding {
        if (guard.callbackExpected(call)) return EmergencyFinding.Callback
        if (call.number?.let(guard::isEmergencyNumber) == true) return EmergencyFinding.Number
        val found = guard.latestInHistory(recentCalls.since(time.now() - guard.window))
            ?: return EmergencyFinding.RuledOut
        guard.noteFound(found.startedAt)
        return EmergencyFinding.Callback
    }
}
