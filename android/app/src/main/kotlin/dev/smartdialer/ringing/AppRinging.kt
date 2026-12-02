// The whole joint between the call service and feature:sound's ringer: what the ringer is told
// about a call, when it is called, and what rings should it fail. See `Ringer` for the contract.

package dev.smartdialer.ringing

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import android.provider.Settings
import android.telecom.Call
import android.util.Log
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.feature.sound.device.DoNotDisturbRinging
import dev.smartdialer.feature.sound.device.RingVia
import dev.smartdialer.feature.sound.device.SystemRingButtons
import dev.smartdialer.feature.sound.device.SystemRingButtonsFor
import dev.smartdialer.feature.sound.device.inProcessCallSignal
import dev.smartdialer.feature.sound.device.ringerModeBySwitch
import dev.smartdialer.feature.sound.ring.RingProblem
import dev.smartdialer.feature.sound.ring.Ringer
import dev.smartdialer.feature.sound.ring.RingingCall
import dev.smartdialer.feature.sound.ring.androidRinger
import dev.smartdialer.model.CallId
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.phone.LiveCalls
import dev.smartdialer.phone.NotificationAction
import dev.smartdialer.phone.answerIntent
import dev.smartdialer.phone.buttonIntent
import dev.smartdialer.phone.callKey
import dev.smartdialer.phone.noteRingingNotificationFailure
import dev.smartdialer.phone.screenIntent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val TAG = "SmartDialerRinging"

/** How loud an alarm that stands in for a ringtone is when the volumes cannot be compared. */
private const val UNKNOWN_ALARM_SHARE = 0.1f

/** The longest an ordinary call waits for the saved ringing choices before it rings. */
internal const val CHOICES_WAIT_MILLIS = 1_000L

/**
 * The longest a call waits to hear whether it may be a callback after an emergency, before it rings
 * as if it may be.
 */
internal const val EMERGENCY_WAIT_MILLIS = 1_000L

/** One call of the service that stands on its own, as the ringing needs it. */
internal class RingingFacts(
    val id: CallId,
    /** `Call.STATE_*`. */
    val state: Int,
    val number: PhoneNumber? = null,
    val silentRingingRequested: Boolean = false,
    val suppressedByDoNotDisturb: Boolean? = null,
    /**
     * False only when every check says so; null while that is not known. Asked once, when the call
     * starts to ring. It must read nothing.
     */
    val emergencyCallback: () -> Boolean? = { null },
    /** Waits for the answer where [emergencyCallback] has none yet. */
    val emergencyDecision: (suspend () -> Boolean?)? = null,
)

/** What Android's extras of a call ask of the ringer: silence, and what Do Not Disturb says. */
internal fun ringingFacts(
    id: CallId,
    state: Int,
    number: PhoneNumber?,
    extras: Bundle?,
    emergencyCallback: () -> Boolean?,
    emergencyDecision: (suspend () -> Boolean?)? = null,
): RingingFacts {
    val knowsDoNotDisturb = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
        extras?.containsKey(Call.EXTRA_IS_SUPPRESSED_BY_DO_NOT_DISTURB) == true
    return RingingFacts(
        id = id,
        state = state,
        number = number,
        silentRingingRequested = extras?.getBoolean(Call.EXTRA_SILENT_RINGING_REQUESTED) == true,
        suppressedByDoNotDisturb = if (knowsDoNotDisturb) {
            extras.getBoolean(Call.EXTRA_IS_SUPPRESSED_BY_DO_NOT_DISTURB)
        } else {
            null
        },
        emergencyCallback = emergencyCallback,
        emergencyDecision = emergencyDecision,
    )
}

private val notInProgress =
    setOf(Call.STATE_RINGING, Call.STATE_SIMULATED_RINGING, Call.STATE_DISCONNECTING, Call.STATE_DISCONNECTED)

/**
 * Keeps the ringer in step with the calls. Main thread only.
 *
 * @param ringer the app's ringer, made when first needed
 * @param backup rings when the app's ringer cannot be made, fails, or announces nothing
 * @param ready returns once the saved choices can be read
 * @param scope runs on the main thread
 * @param log is told of failures; it is given no number
 */
internal class CallRinging(
    ringer: () -> Ringer,
    backup: () -> Ringer,
    private val ready: suspend () -> Unit,
    private val scope: CoroutineScope,
    private val log: (String) -> Unit = { Log.w(TAG, it) },
) {
    private val primary = lazy(ringer)
    private val other = lazy(backup)

    /** The calls that ring now, with what was said about each once the ringer was asked. */
    private val ringing = LinkedHashMap<CallId, RingingCall?>()

    /** The calls that stay quiet. Kept while the service lives, also should a call leave [ringing] for a time. */
    private val silenced = mutableSetOf<CallId>()

    /** Those of [silenced] that only a rule silenced, not the user. */
    private val ruleSilenced = mutableSetOf<CallId>()
    private val waiting = HashMap<CallId, Job>()

    /** Call after anything about the calls changed. */
    fun update(calls: List<RingingFacts>) {
        val now = calls.filter { it.state == Call.STATE_RINGING }
        val gone = ringing.keys - now.map { it.id }.toSet()
        gone.toList().forEach(::forget)
        // Android may mark a call after it began to ring. One taken for ordinary until then rings
        // anew, as the possible callback it is, even if a rule had silenced it.
        now.filter { ringing[it.id]?.emergencyCallback == false && callbackOf(it) != false }.forEach {
            forget(it.id)
            if (ruleSilenced.remove(it.id)) silenced.remove(it.id)
        }
        // Telecom can now identify the line carrying a call that was ringing protectively.
        now.filter {
            val previous = ringing[it.id] ?: return@filter false
            it.id !in silenced && it.id !in waiting && previous.emergencyCallback != false && callbackOf(it) == false
        }.forEach { forget(it.id) }
        // What was known when a call began to ring may have changed: a call that waited behind
        // another is now the only one, or Do Not Disturb changed its mind. It rings anew, unless
        // the user silenced it.
        now.filter { it.id !in silenced && ringing[it.id]?.staleFor(it, calls) == true }.forEach { forget(it.id) }
        val fresh = now.filter { it.id !in ringing }
        // After one stops, another that still rings takes its turn.
        val again = if (gone.isEmpty()) emptyList() else now.filter { it.id in ringing && it.id !in silenced }
        (again + fresh).forEach { ring(it, calls) }
    }

    /** The user, with a key, a button or by turning the phone over, silenced all that rings. */
    fun silence() {
        silenced.addAll(ringing.keys)
        ruleSilenced.clear()
        waiting.values.forEach { it.cancel() }
        waiting.clear()
        made { it.silence() }
    }

    /**
     * A rule silenced the one call [id], which may not even be known here yet. It goes on ringing
     * without noise. Every other call rings as before: one that had no turn gets it now.
     */
    fun silence(id: CallId) {
        if (!silenced.add(id)) return
        ruleSilenced.add(id)
        waiting.remove(id)?.cancel()
        // Only ends noise if it is this call's.
        made { it.stop(id) }
        ringing.entries
            .filter { (other, _) -> other !in silenced && other !in waiting }
            .mapNotNull { it.value }
            .forEach(::start)
    }

    /** The service is going away. Safe to repeat. */
    fun stopAll() {
        waiting.values.forEach { it.cancel() }
        waiting.clear()
        ringing.clear()
        silenced.clear()
        ruleSilenced.clear()
        made { it.stop() }
    }

    /** The app's ringer announces nothing for [call], so the backup tries. */
    fun alertFailed(call: CallId) {
        if (call in silenced) return
        val request = ringing[call] ?: return
        safely { other.value.ring(request) }
    }

    fun isAlerting(call: CallId): Boolean = ringing[call] != null && call !in silenced

    // Not from [silenced]: a call left out for a while, as for the assistant, stays quiet.
    private fun forget(call: CallId) {
        ringing.remove(call)
        waiting.remove(call)?.cancel()
        made { it.stop(call) }
    }

    // Null, which counts as "it may be", whenever it cannot be told.
    private fun callbackOf(facts: RingingFacts): Boolean? = try {
        facts.emergencyCallback()
    } catch (_: RuntimeException) {
        null
    }

    private fun othersInProgress(facts: RingingFacts, calls: List<RingingFacts>) =
        calls.any { it.id != facts.id && it.state !in notInProgress }

    /** Whether what the ringer was told about [now] when it began no longer holds. */
    private fun RingingCall.staleFor(now: RingingFacts, calls: List<RingingFacts>) =
        otherCallInProgress != othersInProgress(now, calls) ||
            suppressedByDoNotDisturb != now.suppressedByDoNotDisturb

    private fun ring(facts: RingingFacts, calls: List<RingingFacts>) {
        val callback = callbackOf(facts)
        val request = RingingCall(
            id = facts.id,
            number = facts.number,
            silentRingingRequested = facts.silentRingingRequested,
            suppressedByDoNotDisturb = facts.suppressedByDoNotDisturb,
            otherCallInProgress = othersInProgress(facts, calls),
            emergencyCallback = callback,
        )
        ringing[facts.id] = request
        waiting.remove(facts.id)?.cancel()
        if (facts.id in silenced) return
        val decision = facts.emergencyDecision.takeIf { callback == null }
        // A call that may be a callback after an emergency waits for nothing more.
        if (callback != false && decision == null) {
            start(request)
            return
        }
        val job = scope.launch {
            // Waited for at the same time as the decision, so that a cold start waits only once.
            val choices = launch { waitForChoices() }
            val answer = if (decision == null) callback else decided(decision)
            // A call that may be a callback after an emergency does without them.
            if (answer == false) choices.join() else choices.cancel()
            if (facts.id !in ringing || facts.id in silenced) return@launch
            val asked = request.copy(emergencyCallback = answer)
            ringing[facts.id] = asked
            waiting.remove(facts.id)
            start(asked)
        }
        if (job.isActive) waiting[facts.id] = job
    }

    // What cannot be told counts as a possible callback.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun decided(decision: suspend () -> Boolean?): Boolean? = try {
        withTimeoutOrNull(EMERGENCY_WAIT_MILLIS) { decision() }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (e: Throwable) {
        log("Emergency callbacks could not be told apart: ${e.javaClass.simpleName}")
        null
    }

    // Choices that cannot be waited for are done without: the call rings either way.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun waitForChoices() {
        try {
            withTimeoutOrNull(CHOICES_WAIT_MILLIS) { ready() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Throwable) {
            log("The ringing choices could not be read: ${e.javaClass.simpleName}")
        }
    }

    private fun start(call: RingingCall) {
        if (!safely { primary.value.ring(call) }) safely { other.value.ring(call) }
    }

    /** Does [action] to every ringer that exists. */
    private fun made(action: (Ringer) -> Unit) {
        listOf(primary, other).filter { it.isInitialized() }.forEach { safely { action(it.value) } }
    }

    // A call must alert whatever fails on the way.
    @Suppress("TooGenericExceptionCaught")
    private fun safely(action: () -> Unit): Boolean = try {
        action()
        true
    } catch (e: Exception) {
        log("Ringing failed: ${e.javaClass.simpleName}")
        false
    }
}

/** What the phone's own settings say while a call rings, as Android reports them. */
internal data class PhoneSettingsNow(
    /** `AudioManager.getRingerMode`, which under Do Not Disturb may say silent whatever the switch says. */
    val reportedMode: Int?,
    /** `Settings.Global.MODE_RINGER`, the system's own record of the switch. */
    val savedMode: Int?,
    /** `NotificationManager.getCurrentInterruptionFilter`. */
    val interruptionFilter: Int?,
    val ringVolumeZero: Boolean = false,
    /** What can announce a call that Do Not Disturb does not hold back. */
    val via: RingVia = RingVia.Ringtone,
)

/** What the last-resort ringer does for a call, and [via] what. */
internal data class LastResort(
    val vibrate: Boolean = false,
    val sound: Boolean = false,
    val via: RingVia = RingVia.Ringtone,
)

private val doNotDisturbFilters = setOf(
    NotificationManager.INTERRUPTION_FILTER_PRIORITY,
    NotificationManager.INTERRUPTION_FILTER_ALARMS,
    NotificationManager.INTERRUPTION_FILTER_NONE,
)

/**
 * Whether the last-resort ringer vibrates and sounds for [call]. Under Do Not Disturb it rings only
 * a caller Android says is let through, and by the ringer switch, which Android may then report as
 * silent; [PhoneSettingsNow.via] says what such a caller is announced with, as for the app's ringer.
 * A request to ring silently counts only where the call cannot be an emergency callback.
 */
internal fun lastResort(call: RingingCall, phone: PhoneSettingsNow): LastResort {
    val doNotDisturb = phone.interruptionFilter in doNotDisturbFilters
    val maySilence = call.emergencyCallback == false
    val quiet = call.otherCallInProgress ||
        call.suppressedByDoNotDisturb == true ||
        (doNotDisturb && call.suppressedByDoNotDisturb != false) ||
        (call.silentRingingRequested && maySilence)
    if (quiet || phone.via == RingVia.Nothing) return LastResort()
    val mode = ringerModeBySwitch(phone.reportedMode, phone.savedMode, doNotDisturb, phone.ringVolumeZero)
    if (mode == AudioManager.RINGER_MODE_SILENT) return LastResort()
    return LastResort(vibrate = true, sound = mode == AudioManager.RINGER_MODE_NORMAL, via = phone.via)
}

/**
 * The last resort: the phone's default ringtone and a plain vibration, following the silent switch
 * and Do Not Disturb.
 */
internal class SystemRinger(context: Context, private val warn: () -> Unit) : Ringer {
    private val app = context.applicationContext
    private val audio = app.getSystemService(AudioManager::class.java)
    private val notifications = app.getSystemService(NotificationManager::class.java)
    private val vibrator = app.getSystemService(VibratorManager::class.java)?.defaultVibrator
    private val doNotDisturb = DoNotDisturbRinging(app)
    private val callSignal = inProcessCallSignal(app)
    private var current: CallId? = null
    private var tone: Ringtone? = null

    override fun ring(call: RingingCall) {
        if (current != null) return
        val does = lastResort(call, phoneNow())
        if (!does.vibrate && !does.sound) return
        current = call.id
        if (does.via == RingVia.System) {
            callSignal.start(sound = does.sound, vibrate = true)
            warn()
            return
        }
        val asAlarm = does.via == RingVia.Alarm
        if (does.vibrate) {
            attempt {
                vibrator?.vibrate(
                    VibrationEffect.createWaveform(longArrayOf(0, 1_000, 1_000), 0),
                    VibrationAttributes.createForUsage(
                        if (asAlarm) VibrationAttributes.USAGE_ALARM else VibrationAttributes.USAGE_RINGTONE,
                    ),
                )
            }
        }
        if (!does.sound) return
        attempt {
            val address: Uri = Settings.System.DEFAULT_RINGTONE_URI
            tone = RingtoneManager.getRingtone(app, address)?.apply {
                audioAttributes = AudioAttributes.Builder()
                    .setUsage(
                        if (asAlarm) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_NOTIFICATION_RINGTONE,
                    )
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                if (asAlarm) volume = attempt { doNotDisturb.alarmShareOfRing() } ?: UNKNOWN_ALARM_SHARE
                isLooping = true
                play()
            }
        }
    }

    override fun silence() {
        attempt { tone?.stop() }
        tone = null
        attempt { vibrator?.cancel() }
        callSignal.stop()
    }

    override fun stop(call: CallId?) {
        if (current == null || (call != null && call != current)) return
        current = null
        silence()
    }

    // What cannot be read is left out; an ordinary phone then rings.
    private fun phoneNow() = PhoneSettingsNow(
        reportedMode = attempt { audio?.ringerMode },
        savedMode = attempt { Settings.Global.getInt(app.contentResolver, Settings.Global.MODE_RINGER) },
        interruptionFilter = attempt { notifications?.currentInterruptionFilter },
        ringVolumeZero = attempt { audio?.getStreamVolume(AudioManager.STREAM_RING) == 0 } == true,
        via = attempt { doNotDisturb.via() } ?: RingVia.Ringtone,
    )

    @Suppress("TooGenericExceptionCaught")
    private fun <T> attempt(action: () -> T): T? = try {
        action()
    } catch (e: Exception) {
        Log.w(TAG, "The backup ringer failed: ${e.javaClass.simpleName}")
        null
    }
}

/**
 * Rings for a call the assistant had answered and gives back to the user. Android no longer counts
 * it as ringing, so the call service's ringing leaves it alone; [ringing] is one of its own, and
 * rings with the same ringer, the caller's own sounds and the call's own flags.
 *
 * @param facts what is known of a live call, as one that rings; null when the call is not there
 */
internal class CallAlertRinger(private val ringing: CallRinging, private val facts: (CallId) -> RingingFacts?) {
    private var current: CallId? = null

    fun ring(call: CallId) {
        current = call
        // A call that cannot be described rings all the same.
        ringing.update(listOf(facts(call) ?: RingingFacts(call, Call.STATE_RINGING)))
    }

    /** Ends the ringing for [call], and for no other. */
    fun stop(call: CallId) {
        if (current != call) return
        current = null
        ringing.update(emptyList())
    }
}

/**
 * The buttons of the notification Android rings with under Do Not Disturb: those of the call's own
 * notifications, so that Answer and Decline do what they say and a tap opens the call screen.
 */
internal fun systemRingButtons(context: Context) = SystemRingButtonsFor { id ->
    callKey(id)?.let(LiveCalls::byKey)?.let { call ->
        SystemRingButtons(
            open = screenIntent(context, call.key),
            answer = answerIntent(context, call.key),
            decline = buttonIntent(context, NotificationAction.Decline, call),
        )
    }
}

/**
 * The ringing of the real phone.
 *
 * @param repositories the real ones
 * @param processScope lives as long as the process
 * @param toneFile an address the player can open for a file of the app's own tones
 * @param videoSound an address the player can open for a portrait video that has sound
 * @param showCallScreen called when nothing sounds or vibrates for a call that should
 */
internal fun androidCallRinging(
    context: Context,
    repositories: () -> Repositories,
    processScope: CoroutineScope,
    dispatchers: AppDispatchers,
    ready: suspend () -> Unit,
    toneFile: suspend (FileRef) -> String?,
    videoSound: suspend (FileRef) -> String?,
    showCallScreen: () -> Unit,
): CallRinging {
    fun warn() {
        processScope.launch(dispatchers.io) { noteRingingNotificationFailure(context) }
        showCallScreen()
    }

    lateinit var ringing: CallRinging
    ringing = CallRinging(
        ringer = {
            deleteOldRingChannel(context)
            androidRinger(
                context,
                repositories(),
                processScope,
                dispatchers,
                toneFile,
                videoSound,
                systemRingButtons(context),
            ) { call, problem ->
                Log.w(TAG, "Ringing: $problem")
                if (ringing.isAlerting(call)) {
                    when (problem) {
                        RingProblem.NoAlert -> {
                            ringing.alertFailed(call)
                            showCallScreen()
                        }

                        RingProblem.RingingNotificationUnavailable -> warn()

                        RingProblem.SoundFailed -> Unit
                    }
                }
            }
        },
        backup = { SystemRinger(context, ::warn) },
        ready = ready,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    )
    return ringing
}
