// The one decision, for each call, whether it is or may be an emergency call or a call back after
// one. Screening, ringing, the call screens, the sensors and recording all ask here, so that none of
// them can protect a call that another treats as ordinary.

package dev.smartdialer.platform.telecom.screening

import android.telecom.PhoneAccountHandle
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
import java.util.concurrent.CopyOnWriteArrayList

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

    /** The log was negative, but Telecom has not supplied the account and coverage is uncertain. */
    AccountUnknown,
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
 * [EmergencyStanding.Possible] it stays so, except when Telecom supplies a missing account.
 * Safe to use from any thread, and [standing] never waits or reads anything.
 */
class CallEmergency {
    private val settled = CompletableDeferred<EmergencyFinding>()
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    @Volatile
    private var protection: EmergencyFinding? = null

    @Volatile
    private var accountCheck: CompletableDeferred<EmergencyFinding>? = null

    /** Whether this decision protects the call for the rest of its lifetime. */
    val permanentlyPossible: Boolean
        get() = protection != null || when (accountResult ?: result) {
            EmergencyFinding.Callback, EmergencyFinding.Number, EmergencyFinding.Unknown -> true
            null, EmergencyFinding.AccountUnknown, EmergencyFinding.RuledOut -> false
        }

    @Volatile
    private var accountResult: EmergencyFinding? = null

    val standing: EmergencyStanding
        get() = when {
            protection != null -> EmergencyStanding.Possible
            !settled.isCompleted -> EmergencyStanding.Undecided
            permanentlyPossible -> EmergencyStanding.Possible
            accountCheck?.isCompleted == false -> EmergencyStanding.Undecided
            found() == EmergencyFinding.RuledOut -> EmergencyStanding.RuledOut
            else -> EmergencyStanding.Possible
        }

    @Volatile
    private var result: EmergencyFinding? = null

    // Set before [settled] completes, so it is there whenever that is completed.
    private fun found(): EmergencyFinding = accountResult ?: result ?: EmergencyFinding.Unknown

    /** Marks a callback that was confirmed after this decision was created. */
    fun mark(): Boolean = protect(EmergencyFinding.Callback)

    /** A follow-up history check could not establish that the call is ordinary. */
    internal fun uncertain() {
        protect(EmergencyFinding.Unknown)
    }

    private fun protect(answer: EmergencyFinding): Boolean {
        val notify = synchronized(this) {
            if (protection == EmergencyFinding.Callback || protection == answer) return false
            if (answer == EmergencyFinding.Unknown && permanentlyPossible) return false
            protection = answer
            settled.isCompleted
        }
        accountCheck?.complete(answer)
        if (notify) {
            listeners.forEach { it() }
        } else {
            settle(answer)
        }
        return true
    }

    /** The finding, waiting for it unless Android has already marked the call. */
    suspend fun finding(): EmergencyFinding {
        protection?.let { return it }
        val initial = settled.await()
        val answer = if (initial.canCheckAccount()) accountCheck?.await() ?: initial else initial
        return protection ?: answer
    }

    /** Whether the call may be an emergency call or callback, once that has been decided. */
    suspend fun possible(): Boolean = finding() != EmergencyFinding.RuledOut

    /** Reports the initial result and later changes. Returns a function that removes the listener. */
    fun onChecked(action: () -> Unit): () -> Unit {
        listeners.add(action)
        val initial = settled.invokeOnCompletion { action() }
        return {
            initial.dispose()
            listeners.remove(action)
        }
    }

    private fun EmergencyFinding.canCheckAccount() =
        this == EmergencyFinding.AccountUnknown || this == EmergencyFinding.RuledOut

    /** Installs one bounded recheck for an account that was absent at the first check. */
    internal fun checkAccount(scope: CoroutineScope, check: suspend () -> EmergencyFinding) {
        val pending = CompletableDeferred<EmergencyFinding>()
        accountCheck = pending
        scope.launch {
            val initial = settled.await()
            val recheck = initial.canCheckAccount()
            if (recheck && !pending.isCompleted) accountResult = check()
            if (pending.complete(accountResult ?: initial) && recheck) listeners.forEach { it() }
        }.invokeOnCompletion {
            if (!pending.isCompleted) {
                accountResult = EmergencyFinding.Unknown
                pending.complete(EmergencyFinding.Unknown)
                listeners.forEach { it() }
            }
        }
    }

    /** The initial checks are done. Only the first answer counts. */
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
    /** Some carriers exclude emergency calls from the log even when a query succeeds. */
    private val historyCoversEmergencyCalls: (PhoneAccountHandle?) -> Boolean,
    private val limit: Duration = EMERGENCY_LOOKUP_LIMIT,
) {
    /** Android's creation time and the number name a call to both of Android's services. */
    private data class Identity(val createdAt: Instant, val number: PhoneNumber?, val hidden: Boolean)

    private class Known(val decision: CallEmergency, var account: PhoneAccountHandle?)

    private val known = LinkedHashMap<Identity, Known>()

    /**
     * The decision about [call]. Returns at once and reads nothing on the calling thread. Whatever
     * Android marks the call with now counts, also when the call has been asked about before.
     */
    fun of(call: ScreenedCall): CallEmergency {
        val number = call.number?.let { if (it.readableForEmergency()) it.normalized() else it }
        val identity = Identity(call.createdAt, number, call.hidden)
        var fresh = false
        val decision = synchronized(known) {
            val previous = known[identity]
            if (previous == null) {
                fresh = true
                val first = CallEmergency()
                known[identity] = Known(first, call.account)
                while (known.size > REMEMBERED) known.remove(known.keys.first())
                first
            } else {
                val account = call.account
                if (account != null && previous.account == null) {
                    previous.account = account
                    previous.decision.checkAccount(scope) { check(call) }
                } else if (account != null && account != previous.account) {
                    // An account switch invalidates the earlier clearance.
                    previous.decision.uncertain()
                }
                previous.decision
            }
        }
        if (guard.markedAsCallback(call) && decision.mark()) {
            // So that later calls ring too.
            scope.launch { guard.noteCallback(call) }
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
        if (!call.hidden && call.number?.readableForEmergency() != true) return EmergencyFinding.Unknown
        val now = time.now()
        val found = guard.latestInHistory(recentCalls.since(now - guard.window), now)
        if (found == null) {
            return when {
                historyCoversEmergencyCalls(call.account) -> EmergencyFinding.RuledOut
                call.account == null -> EmergencyFinding.AccountUnknown
                else -> EmergencyFinding.Unknown
            }
        }
        guard.noteFound(found.startedAt)
        return EmergencyFinding.Callback
    }
}
