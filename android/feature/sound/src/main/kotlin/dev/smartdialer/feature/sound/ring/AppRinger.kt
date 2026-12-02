package dev.smartdialer.feature.sound.ring

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.util.Log
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.feature.sound.device.AndroidBackupRingtone
import dev.smartdialer.feature.sound.device.AndroidContactRingtones
import dev.smartdialer.feature.sound.device.BackupRingtone
import dev.smartdialer.feature.sound.device.CallSignal
import dev.smartdialer.feature.sound.device.ContactRingtones
import dev.smartdialer.feature.sound.device.PhoneAudio
import dev.smartdialer.feature.sound.device.PlaybackDevices
import dev.smartdialer.feature.sound.device.RingVia
import dev.smartdialer.feature.sound.device.SystemRingButtonsFor
import dev.smartdialer.feature.sound.device.androidPlayback
import dev.smartdialer.feature.sound.device.inProcessCallSignal
import dev.smartdialer.feature.sound.model.deviceUri
import dev.smartdialer.feature.sound.model.plain
import dev.smartdialer.feature.sound.pattern.chosen
import dev.smartdialer.feature.sound.pattern.fallbackPattern
import dev.smartdialer.feature.sound.pattern.toWaveform
import dev.smartdialer.feature.sound.pattern.vibrates
import dev.smartdialer.model.CallId
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.RingMode
import dev.smartdialer.model.RingSettings
import dev.smartdialer.model.Tone
import dev.smartdialer.model.VibrationPattern
import dev.smartdialer.model.soundVideo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** The longest a call waits for the user's choices before ringing with everyone's. */
private const val CHOICES_TIMEOUT_MILLIS = 1_500L

/** The longest a call waits for Do Not Disturb's answer before staying silent. */
private const val DND_TIMEOUT_MILLIS = 5_000L

/** The longest a ringtone's address is looked for before ringing with another. */
private const val TONE_TIMEOUT_MILLIS = 1_000L

/** How long a ringtone may take to be heard before another takes its place. */
internal const val START_CHECK_MILLIS = 2_000L

/** A ringtone between two rounds gets this long to come back. */
internal const val START_RECHECK_MILLIS = 500L

/** How long Android has to take the notification it is asked to ring with before that is a problem. */
internal const val SYSTEM_RING_CHECK_MILLIS = 1_500L

private const val RAMP_STEP_MILLIS = 200L

/** How loud an alarm that stands in for a ringtone is when the volumes cannot be compared. */
internal const val UNKNOWN_ALARM_SHARE = 0.1f

private const val TAG = "SmartDialerRinger"

/** What one call rings with. */
private data class Choices(
    val settings: RingSettings = RingSettings(),
    val pattern: VibrationPattern = fallbackPattern,
    /** Whether this person may ring while the phone is silent or on vibrate. */
    val ringThroughSilent: Boolean = false,
    /** Whether the user chose a ringtone for this person in the app. */
    val ownTone: Boolean = false,
    /** Who is calling, or null while that is not known. */
    val person: PersonId? = null,
    /** The app's catalog of tones. */
    val tones: List<Tone> = emptyList(),
)

/** A ringtone to play, from [startMillis] on. */
private data class Source(val uri: String, val startMillis: Long = 0)

/** What a call rings with: a sound at [uri] from [startMillis] on, a vibration, both or neither. */
internal data class Heard(
    val uri: String?,
    val startMillis: Long,
    val pattern: VibrationPattern?,
    val startQuiet: Boolean,
)

/** How the app's own sound is made: as an alarm or not, and [volume], the most it is played at. */
private data class Output(val asAlarm: Boolean, val volume: Float)

/**
 * The ringer for the call service. [repositories] must be the real ones; [scope] lives as long as
 * the process. [toneFile] gives an address the player can open for the file of one of the app's own
 * tones, or null; without it such a tone rings as the phone's default. [systemRingButtons] gives the
 * buttons of the notification Android rings with under Do Not Disturb; without them the local
 * fallback rings and [onProblem] is told. [videoSound] does the same
 * for a portrait's video, giving null for one that is gone or has no sound; the call then rings as
 * if the sound had not been chosen. [onProblem] is told, on the main thread, when a call cannot be
 * announced as chosen.
 *
 * The ringer works on a thread of its own, not the main thread: a call that wakes a cold app also
 * starts its call screen, which keeps the main thread busy for seconds (measured: the sound came
 * 8 s after ringing began, 4.5 s of them waiting to get back to the main thread, then more for the
 * player's own steps). Nothing here draws or touches a view.
 */
fun androidRinger(
    context: Context,
    repositories: Repositories,
    scope: CoroutineScope,
    dispatchers: AppDispatchers,
    toneFile: suspend (FileRef) -> String? = { null },
    videoSound: suspend (FileRef) -> String? = { null },
    systemRingButtons: SystemRingButtonsFor = SystemRingButtonsFor { null },
    onProblem: (CallId, RingProblem) -> Unit = { _, problem -> Log.w(TAG, "Ringing: $problem") },
): Ringer {
    val app = context.applicationContext
    return AppRinger(
        repositories,
        androidPlayback(app, dispatchers, systemRingButtons),
        AndroidContactRingtones(app),
        AndroidBackupRingtone(app),
        scope,
        dispatchers,
        toneFile,
        onProblem,
        videoSound,
        ringThread,
        inProcessCallSignal(app),
    )
}

/** One thread, with the priority of audio, for the ringer of every ringing call. */
private val ringThread: CoroutineDispatcher by lazy {
    val thread = HandlerThread("SmartDialerRinger", Process.THREAD_PRIORITY_URGENT_AUDIO).apply { start() }
    Handler(thread.looper).asCoroutineDispatcher("SmartDialerRinger")
}

/**
 * [Ringer] over the repositories and the phone. A failure does not make it silent: choices that
 * cannot be read become the defaults, and a sound that cannot be played, or does not start, becomes
 * the system's default ringtone. When that does not play either, the phone vibrates.
 */
internal class AppRinger(
    private val repositories: Repositories,
    private val devices: PlaybackDevices,
    private val contactTones: ContactRingtones,
    private val backup: BackupRingtone,
    private val scope: CoroutineScope,
    private val dispatchers: AppDispatchers,
    private val toneFile: suspend (FileRef) -> String? = { null },
    private val onProblem: (CallId, RingProblem) -> Unit = { _, _ -> },
    private val videoSound: suspend (FileRef) -> String? = { null },
    /** Where the ringer works, one thread; null for the main thread, where every call is direct. */
    ringThread: CoroutineDispatcher? = null,
    private val callSignal: CallSignal? = null,
) : Ringer {
    private val work: CoroutineDispatcher = ringThread ?: dispatchers.main
    private val direct = ringThread == null

    // Everything below that changes what the ringer holds runs on [work], so that calls from the main
    // thread and the ringer's own steps never overlap.
    private fun onWorkThread(action: () -> Unit) {
        if (direct) action() else scope.launch(work) { action() }
    }

    private var current: CallId? = null
    private var silenced = false
    private var job: Job? = null
    private var ramp: Job? = null

    /** Looks whether the sound that was started is heard. */
    private var check: Job? = null

    /** Whether this ringer has the phone vibrating for the current call. */
    private var vibrating = false

    override fun ring(call: RingingCall) = onWorkThread { begin(call) }

    private fun begin(call: RingingCall) {
        if (current != null) return
        current = call.id
        silenced = false
        job = scope.launch(work) { start(call) }
    }

    override fun silence() = onWorkThread {
        silenced = true
        quiet()
    }

    override fun stop(call: CallId?) = onWorkThread {
        if (call == null || call == current) {
            current = null
            quiet()
        }
    }

    private fun quiet() {
        job?.cancel()
        ramp?.cancel()
        check?.cancel()
        attemptNow { devices.player.stop() }
        attemptNow { devices.vibrator.cancel() }
        attemptNow { backup.cancel() }
        attemptNow { devices.systemRing.cancel() }
        attemptNow { callSignal?.stop() }
        vibrating = false
    }

    // What has to be read is read off this thread, which has to stay free to start the sound.
    private suspend fun start(call: RingingCall) {
        val (choices, allowed) = withContext(dispatchers.compute) {
            val choices = withTimeoutOrNull(CHOICES_TIMEOUT_MILLIS) { readChoices(call) } ?: Choices()
            choices to allowedByDoNotDisturb(call)
        }
        if (silenced || current != call.id) return
        // The switches may have moved while we waited.
        val plan = planRing(
            mode = choices.settings.mode,
            phone = phoneNow(),
            allowedByDoNotDisturb = allowed,
            silentRequested = call.silentRingingRequested,
            otherCall = call.otherCallInProgress,
            emergencyCallback = call.emergencyCallback,
            ringThroughSilent = choices.ringThroughSilent,
        )
        when {
            // A call that makes no noise leaves the ringer free for the next one.
            plan.quiet -> current = null

            plan.via == RingVia.System -> askAndroid(call, plan)

            else -> announce(call, choices, plan)
        }
    }

    private suspend fun allowedByDoNotDisturb(call: RingingCall): Boolean = when {
        call.suppressedByDoNotDisturb != null -> !call.suppressedByDoNotDisturb

        !phoneNow().doNotDisturb -> true

        else -> withTimeoutOrNull(DND_TIMEOUT_MILLIS) {
            attempt { devices.phone.doNotDisturbAllows(call.number) }
        } ?: false
    }

    /**
     * What [call] would ring with, found as for a real call, for a preview. Nothing is played and
     * the ringer's own state does not change.
     */
    suspend fun heardBy(call: RingingCall): Heard = withContext(dispatchers.compute) {
        val choices = readChoices(call)
        val mode = choices.settings.mode
        val source = if (mode == RingMode.Both || mode == RingMode.Ring) toneFor(call, choices) else null
        Heard(
            uri = source?.uri,
            startMillis = source?.startMillis ?: 0,
            pattern = choices.pattern.takeIf { mode == RingMode.Both || mode == RingMode.Vibrate },
            startQuiet = choices.settings.startQuiet,
        )
    }

    /** Nothing the app plays or vibrates would get through, so Android is asked to ring. */
    private fun askAndroid(call: RingingCall, plan: RingPlan) {
        val asked = attemptNow { devices.systemRing.start(call.id, call.number, plan.sound, plan.vibrate) }
        if (asked != true) {
            ringLocally(call, plan)
            return
        }
        // Android drops a notification it dislikes without saying so. Whether it then sounds is not
        // told at all (its cooldown), so only a notification that is not there can be reported.
        check = scope.launch(work) {
            delay(SYSTEM_RING_CHECK_MILLIS)
            if (attemptNow { devices.systemRing.isUp } != true) ringLocally(call, plan)
        }
    }

    private fun ringLocally(call: RingingCall, plan: RingPlan) {
        if (silenced || current != call.id || phoneNow().via == RingVia.Nothing) return
        attemptNow { devices.systemRing.cancel() }
        if (callSignal != null) {
            attemptNow { callSignal.start(sound = plan.sound, vibrate = true) }
            report(call.id, RingProblem.RingingNotificationUnavailable)
        } else {
            report(call.id, RingProblem.NoAlert)
        }
    }

    /** The app's own vibration and sound, as [plan] says. */
    private suspend fun announce(call: RingingCall, choices: Choices, plan: RingPlan) {
        val output = Output(plan.asAlarm, if (plan.heldToRingVolume) alarmShare() else 1f)
        if (plan.vibrate) vibrate(choices.pattern, output.asAlarm)
        if (plan.sound) {
            val source = withContext(dispatchers.compute) { toneFor(call, choices) }
            if (silenced || current != call.id) return
            sound(call.id, source, choices, output)
        } else if (!vibrating) {
            report(call.id, RingProblem.NoAlert)
        }
    }

    /**
     * The sound of this person's portrait video where chosen, which plays instead of any ringtone;
     * else the app's choice for them, else the contact's own ringtone, else everyone's choice.
     */
    private suspend fun toneFor(call: RingingCall, choices: Choices): Source {
        quickly { videoRingtone(call, choices.person) }?.let { return it }
        val number = call.number
        if (!choices.ownTone && number != null) {
            val contacts = quickly { contactTones.of(number) }
            if (!contacts.isNullOrBlank()) return Source(contacts)
        }
        val chosen = choices.settings.tone.plain()
        val tone = choices.tones.firstOrNull { it.id.plain() == chosen }
        val file = tone?.file
        // Without a file of the user's it may be one of the app's own, even if the catalog is lost.
        val own = quickly { if (file != null) toneFile(file) else devices.builtIn.uri(chosen) }
        val uri = own ?: chosen.deviceUri()
        // A start time belongs to its tone, not to the default that stands in for it.
        return if (uri == null) {
            Source(devices.defaultTone)
        } else {
            Source(uri, tone?.startAt?.toMillis()?.coerceAtLeast(0) ?: 0)
        }
    }

    /**
     * The video that rings for this caller, from its chosen moment: that of the contact's portrait,
     * else of one saved for the number, as the call screen chooses it. Null where neither asks for
     * its sound, or the video cannot be heard.
     */
    private suspend fun videoRingtone(call: RingingCall, known: PersonId?): Source? {
        val saved = repositories.portraits.saved().first()
        val ofNumber = call.number?.let(PersonId::ofNumber)
        val person = known ?: call.person ?: call.number?.let { number ->
            attempt { repositories.contacts.lookup(number)?.id }
        }
        val media = listOfNotNull(person, ofNumber).firstNotNullOfOrNull { saved[it] }?.soundVideo ?: return null
        val uri = videoSound(media.file) ?: return null
        return Source(uri, media.videoStart.toMillis().coerceAtLeast(0))
    }

    /** What [read] gives, or null when it fails or is slow, even if it cannot be interrupted. */
    private suspend fun <T> quickly(read: suspend () -> T?): T? {
        val reading = scope.async(dispatchers.io) { attempt(read) }
        return try {
            withTimeoutOrNull(TONE_TIMEOUT_MILLIS) { reading.await() }
        } finally {
            reading.cancel()
        }
    }

    private fun sound(call: CallId, source: Source, choices: Choices, output: Output) {
        val startQuiet = choices.settings.startQuiet

        fun instead() = systemRingtone(call, choices.pattern, output)
        val started = attemptNow {
            devices.player.play(
                source.uri,
                looping = true,
                volume = ringVolume(0, startQuiet) * output.volume,
                startMillis = source.startMillis,
                asAlarm = output.asAlarm,
            ) { failed ->
                if (failed && current == call && !silenced) instead()
            }
        } == true
        if (!started) {
            instead()
            return
        }
        check = scope.launch(work) {
            if (!heard { devices.player.isPlaying }) instead()
        }
        if (startQuiet) getLouder(output.volume)
    }

    /** Whether what [playing] looks at has started, allowing it some time. */
    private suspend fun heard(playing: () -> Boolean): Boolean {
        delay(START_CHECK_MILLIS)
        if (attemptNow(playing) == true) return true
        delay(START_RECHECK_MILLIS)
        return attemptNow(playing) == true
    }

    private fun getLouder(most: Float) {
        ramp = scope.launch(work) {
            var elapsed = 0L
            while (elapsed < RAMP_MILLIS) {
                delay(RAMP_STEP_MILLIS)
                elapsed += RAMP_STEP_MILLIS
                attemptNow { devices.player.setVolume(ringVolume(elapsed, true) * most) }
            }
        }
    }

    /** Puts the system's default ringtone in place of ours, which is given up. */
    private fun systemRingtone(call: CallId, pattern: VibrationPattern, output: Output) {
        check?.cancel()
        ramp?.cancel()
        // Never two ringtones.
        attemptNow { devices.player.stop() }
        if (attemptNow { backup.start(output.asAlarm, output.volume) } != true) {
            vibrateInstead(call, pattern, output.asAlarm)
            return
        }
        check = scope.launch(work) {
            if (!heard { backup.isPlaying }) vibrateInstead(call, pattern, output.asAlarm)
        }
    }

    /** No sound can be had, so the phone vibrates, whatever the person's mode. */
    private fun vibrateInstead(call: CallId, pattern: VibrationPattern, asAlarm: Boolean) {
        attemptNow { backup.cancel() }
        if (!vibrating) vibrate(pattern, asAlarm)
        val alerting = vibrating
        // Told last, so that an app that stops the ringer in answer leaves nothing running.
        report(call, RingProblem.SoundFailed)
        if (!alerting) report(call, RingProblem.NoAlert)
    }

    private fun vibrate(pattern: VibrationPattern, asAlarm: Boolean) {
        vibrating = attemptNow {
            val strength = devices.vibrator.strengthControl
            val waveform = pattern.toWaveform(strength) ?: fallbackPattern.toWaveform(strength)
            if (waveform == null || !devices.vibrator.present) {
                false
            } else {
                devices.vibrator.vibrate(waveform, repeat = true, asAlarm = asAlarm)
                true
            }
        } == true
    }

    /** The phone's sound settings, or those of a phone that rings when they cannot be read. */
    private fun phoneNow(): PhoneAudio = attemptNow { devices.phone.now() } ?: PhoneAudio()

    private fun alarmShare(): Float = attemptNow { devices.phone.alarmShareOfRing() } ?: UNKNOWN_ALARM_SHARE

    // The app's answer to a problem shows a screen and starts other ringers, so it is told on the main thread.
    private fun report(call: CallId, problem: RingProblem) {
        if (direct) {
            attemptNow { onProblem(call, problem) }
        } else {
            scope.launch(dispatchers.main) { attemptNow { onProblem(call, problem) } }
        }
    }

    /** The person's choices over everyone's. A part that cannot be read keeps its default. */
    private suspend fun readChoices(call: RingingCall): Choices {
        val everyone = attempt { repositories.settings.ring.value.value } ?: RingSettings()
        val person = call.person ?: call.number?.let { number ->
            attempt { repositories.contacts.lookup(number)?.id } ?: PersonId.ofNumber(number)
        }
        val own = person?.let { attempt { repositories.personPrefs.prefs(it).first() } }
        val settings = if (own == null) everyone else everyone.withChoicesOf(own.sound)
        val catalog = attempt { repositories.sounds.catalog().first() }
        val pattern = catalog?.patterns.orEmpty().chosen(settings.pattern)
        return Choices(
            settings = settings,
            pattern = if (pattern.vibrates) pattern else fallbackPattern,
            ringThroughSilent = own?.sound?.ringThroughSilent == true,
            ownTone = own?.sound?.tone != null,
            person = person,
            tones = catalog?.tones.orEmpty(),
        )
    }

    // Whatever goes wrong with the data, the phone still has to ring.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun <T> attempt(read: suspend () -> T): T? = try {
        read()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    // One part of the phone that fails must not keep the others from announcing the call.
    @Suppress("TooGenericExceptionCaught")
    private fun <T> attemptNow(action: () -> T): T? = try {
        action()
    } catch (_: Exception) {
        null
    }
}
