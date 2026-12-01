package dev.smartdialer.platform.telecom

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.telecom.Call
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
import dev.smartdialer.platform.telecom.screening.CallScreener
import dev.smartdialer.platform.telecom.screening.DeadlineScreening
import dev.smartdialer.platform.telecom.screening.EmergencyGuard
import dev.smartdialer.platform.telecom.screening.PreferencesStore
import dev.smartdialer.platform.telecom.screening.ScreeningJournal
import dev.smartdialer.platform.telecom.screening.ScreeningRecord
import dev.smartdialer.platform.telecom.screening.ScreeningRole
import dev.smartdialer.platform.telecom.screening.ScreeningVerdict
import dev.smartdialer.platform.telecom.screening.screenedCall
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
class CallModule(context: Context, private val data: CallData) {
    private val app = context.applicationContext
    internal val time: TimeSource = SystemTimeSource(SystemClock::elapsedRealtimeNanos)
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val log: (String) -> Unit = { Log.w(TAG, it) }
    private val store = PreferencesStore(app, "platform_telecom")
    private val journal = ScreeningJournal(store, time)
    private val emergency = EmergencyGuard(store, AndroidEmergencyNumbers(app), time)

    private val contactCheck = AndroidContactCheck(app, Dispatchers.IO)

    private val screener = CallScreener(
        data = data,
        contacts = contactCheck,
        emergency = emergency,
        recentCalls = AndroidRecentCalls(app, Dispatchers.IO),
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
     * Whether [call] may be a call back after an emergency call: Android marks it as one, or says
     * the last callback was lately, or this module's own record of emergency calls is recent. Null
     * when that cannot be told. Reads a few small saved values and never throws.
     */
    fun mayBeEmergencyCallback(call: Call): Boolean? = try {
        emergency.callbackExpected(screenedCall(call.details, time.now()))
    } catch (e: Exception) {
        log("Emergency callbacks cannot be told apart: ${e.javaClass.simpleName}")
        null
    }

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
     * For one binding of the in-call service. [silenceRinger] must end the app's own ringing, if it
     * rings; Android's ringer is silenced here. Call on the main thread.
     */
    fun inCallSession(silenceRinger: () -> Unit = {}): InCallSession {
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
            gestures = gestures,
            gestureSettings = data::gestureSettings,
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
