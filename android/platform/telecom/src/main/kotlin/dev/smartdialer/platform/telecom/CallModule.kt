package dev.smartdialer.platform.telecom

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.telecom.Call
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.util.Log
import dev.smartdialer.domain.platform.SystemTimeSource
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.domain.rules.ContactStatus
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.platform.telecom.gestures.AndroidGestureSensors
import dev.smartdialer.platform.telecom.gestures.AndroidWakeHold
import dev.smartdialer.platform.telecom.gestures.CallGestures
import dev.smartdialer.platform.telecom.incall.InCallCoordinator
import dev.smartdialer.platform.telecom.incall.InCallSession
import dev.smartdialer.platform.telecom.screening.AndroidContactCheck
import dev.smartdialer.platform.telecom.screening.AndroidEmergencyNumbers
import dev.smartdialer.platform.telecom.screening.AndroidRecentCalls
import dev.smartdialer.platform.telecom.screening.CallEmergency
import dev.smartdialer.platform.telecom.screening.CallScreener
import dev.smartdialer.platform.telecom.screening.DeadlineScreening
import dev.smartdialer.platform.telecom.screening.EmergencyDecisions
import dev.smartdialer.platform.telecom.screening.EmergencyGuard
import dev.smartdialer.platform.telecom.screening.PreferencesStore
import dev.smartdialer.platform.telecom.screening.ScreeningJournal
import dev.smartdialer.platform.telecom.screening.ScreeningRecord
import dev.smartdialer.platform.telecom.screening.ScreeningRole
import dev.smartdialer.platform.telecom.screening.ScreeningVerdict
import dev.smartdialer.platform.telecom.screening.emergencyCallsAreLogged
import dev.smartdialer.platform.telecom.screening.screenedCall
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.time.Duration
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

private const val TAG = "SmartDialerCalls"

/**
 * The application implements this, so that the screening service can reach the module however the
 * process was started. Make the module lazily:
 * `override val callModule by lazy { CallModule(this, myCallData) }`.
 */
interface CallModuleOwner {
    val callModule: CallModule
}

/** The rules' answer for one ringing call, and its caller's place in the contacts. */
data class CallJudgement(val verdict: ScreeningVerdict, val contact: ContactStatus)

/**
 * Screening, caller signals and gestures, wired to the phone. The process keeps one. Making it reads
 * nothing and starts nothing.
 */
class CallModule internal constructor(
    context: Context,
    private val data: CallData,
    historyCoversEmergencyCalls: (PhoneAccountHandle?) -> Boolean,
) {
    constructor(context: Context, data: CallData) :
        this(context, data, { emergencyCallsAreLogged(context.applicationContext, it) })

    private val app = context.applicationContext
    internal val time: TimeSource = SystemTimeSource(SystemClock::elapsedRealtimeNanos)
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val log: (String) -> Unit = { Log.w(TAG, it) }
    private val store = PreferencesStore(app, "platform_telecom")
    private val journal = ScreeningJournal(store, time)
    private val emergency = EmergencyGuard(store, AndroidEmergencyNumbers(app), time)

    private val contactCheck = AndroidContactCheck(app, Dispatchers.IO)

    private val recentCalls = AndroidRecentCalls(app, Dispatchers.IO)

    // One for the process, so that every part sees the same decision about a call.
    private val decisions = EmergencyDecisions(emergency, recentCalls, time, background, historyCoversEmergencyCalls)

    private val screener = CallScreener(
        data = data,
        contacts = contactCheck,
        emergency = emergency,
        decisions = decisions,
        recentCalls = recentCalls,
        time = time,
        scope = background,
    )

    // A thread of its own, so that a deadline holds however busy the others are.
    private val deadlines by lazy { ExecutorScheduler() }

    internal val screening by lazy {
        DeadlineScreening(
            decide = screener::screen,
            journal = journal,
            time = time,
            scope = background,
            timer = deadlines,
            decided = data::screened,
            log = log,
        )
    }

    /** The call screening role, which the app should ask for. */
    val screeningRole by lazy { ScreeningRole(app) }

    /**
     * Call for every number just before placing a call to it, so that calls back after an emergency
     * call are not blocked. Returns at once and cannot delay the call.
     */
    fun noteDialing(number: PhoneNumber) {
        background.launch { emergency.noteDialed(number) }
    }

    /**
     * The decision whether [call] is, or may be, an emergency call or a call back after one: from
     * Android's marks, this module's record of emergency calls, the phone's emergency numbers and
     * the call history. Screening, ringing, the screens, the sensors and recording all go by it.
     * Returns at once and reads nothing on the calling thread; it is undecided for a moment. Call
     * again when the call's details change, since Android may mark it later.
     */
    fun emergencyOf(call: Call): CallEmergency = decisions.of(screenedCall(call.details, time.now()))

    /**
     * What the rules say about a ringing call and whether its caller is in the contacts, for the
     * app's assistant. It does nothing to the call. It takes as long as its lookups do and throws
     * when the choices cannot be read.
     */
    suspend fun judge(call: Call): CallJudgement {
        val seen = screenedCall(call.details, time.now())
        val verdict = screener.screen(seen)
        val number = seen.number
        val contact = if (number == null) ContactStatus.Unknown else contactCheck.check(number)
        return CallJudgement(verdict, contact)
    }

    /** What was done to recent calls, newest first. Reads a file: call it off the main thread. */
    fun recentScreenings(): List<ScreeningRecord> = journal.recent()

    /**
     * For one binding of the in-call service. [silenceCall] must end the app's own noise for one
     * ringing call, as a rule asks, and touch no other. [silenceRinger] must end all of the app's
     * ringing, which only the user's turning the phone over asks for; Android's ringer is silenced
     * here then too. Call on the main thread.
     */
    fun inCallSession(silenceCall: (Call) -> Unit = {}, silenceRinger: () -> Unit = {}): InCallSession {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val silence = {
            silenceRinger()
            silenceSystemRinger()
        }
        // The gestures and the coordinator need each other.
        lateinit var coordinator: InCallCoordinator<Call>
        val gestures = CallGestures(
            sensors = AndroidGestureSensors(app),
            wake = AndroidWakeHold(app),
            timer = HandlerScheduler(Handler(Looper.getMainLooper())),
            flipped = { coordinator.flipped() },
            log = log,
        )
        coordinator = InCallCoordinator(
            screening = screening,
            signalsFor = { screener.screen(it).signals },
            journal = journal,
            emergency = emergency,
            decisions = decisions,
            gestures = gestures,
            gestureSettings = data::gestureSettings,
            silenceCall = silenceCall,
            silenceRinger = silence,
            scope = scope,
            lookups = background,
            log = log,
        )
        return InCallSession(coordinator, gestures, time::now, closed = { scope.cancel(null) })
    }

    // The default phone app may do this without the permission the annotation names.
    @SuppressLint("MissingPermission")
    private fun silenceSystemRinger() {
        try {
            app.getSystemService(TelecomManager::class.java)?.silenceRinger()
        } catch (e: SecurityException) {
            log("Android's ringer may not be silenced: ${e.javaClass.simpleName}")
        }
    }
}

private class ExecutorScheduler : Scheduler {
    private val executor = ScheduledThreadPoolExecutor(1) { task ->
        Thread(task, "screening-deadline").apply { isDaemon = true }
    }.apply { removeOnCancelPolicy = true }

    override fun schedule(delay: Duration, task: () -> Unit): Cancellable {
        val pending = executor.schedule(task, delay.toMillis(), TimeUnit.MILLISECONDS)
        return Cancellable { pending.cancel(false) }
    }
}

private class HandlerScheduler(private val handler: Handler) : Scheduler {
    override fun schedule(delay: Duration, task: () -> Unit): Cancellable {
        val pending = Runnable(task)
        handler.postDelayed(pending, delay.toMillis())
        return Cancellable { handler.removeCallbacks(pending) }
    }
}
