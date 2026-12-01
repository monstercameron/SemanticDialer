package dev.smartdialer.feature.sound.ring

import android.content.Context
import android.util.Log
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.feature.sound.device.AndroidBackupRingtone
import dev.smartdialer.feature.sound.device.AndroidContactRingtones
import dev.smartdialer.feature.sound.device.BackupRingtone
import dev.smartdialer.feature.sound.device.ContactRingtones
import dev.smartdialer.feature.sound.device.PhoneAudio
import dev.smartdialer.feature.sound.device.PlayStart
import dev.smartdialer.feature.sound.device.PlaybackDevices
import dev.smartdialer.feature.sound.device.RingerSwitch
import dev.smartdialer.feature.sound.device.androidPlayback
import dev.smartdialer.feature.sound.model.deviceUri
import dev.smartdialer.feature.sound.model.plain
import dev.smartdialer.feature.sound.pattern.chosen
import dev.smartdialer.feature.sound.pattern.fallbackPattern
import dev.smartdialer.feature.sound.pattern.toWaveform
import dev.smartdialer.feature.sound.pattern.vibrates
import dev.smartdialer.model.CallId
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RingSettings
import dev.smartdialer.model.Tone
import dev.smartdialer.model.VibrationPattern
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The longest a call waits for the user's choices before ringing with everyone's. */
private const val CHOICES_TIMEOUT_MILLIS = 1_500L

/** The longest a call waits for Do Not Disturb's answer before staying silent. */
private const val DND_TIMEOUT_MILLIS = 5_000L

/** The longest a ringtone's address is looked for before ringing with another. */
private const val TONE_TIMEOUT_MILLIS = 1_000L

private const val RAMP_STEP_MILLIS = 200L

private const val TAG = "SmartDialerRinger"

/** What one call rings with. */
private data class Choices(
    val settings: RingSettings = RingSettings(),
    val pattern: VibrationPattern = fallbackPattern,
    /** Whether the user chose a ringtone for this person in the app. */
    val ownTone: Boolean = false,
    /** The app's catalog of tones. */
    val tones: List<Tone> = emptyList(),
)

/** A ringtone to play, from [startMillis] on. */
private data class Source(val uri: String, val startMillis: Long = 0)

/**
 * The ringer for the call service. [repositories] must be the real ones; [scope] lives as long as
 * the process. [toneFile] gives an address the player can open for the file of one of the app's own
 * tones, or null; without it such a tone rings as the phone's default. [onProblem] is told, on the
 * main thread, when a call cannot be announced as chosen.
 */
fun androidRinger(
    context: Context,
    repositories: Repositories,
    scope: CoroutineScope,
    dispatchers: AppDispatchers,
    toneFile: suspend (FileRef) -> String? = { null },
    onProblem: (CallId, RingProblem) -> Unit = { _, problem -> Log.w(TAG, "Ringing: $problem") },
): Ringer {
    val app = context.applicationContext
    return AppRinger(
        repositories,
        androidPlayback(app, dispatchers),
        AndroidContactRingtones(app),
        AndroidBackupRingtone(app),
        scope,
        dispatchers,
        toneFile,
        onProblem,
    )
}

/**
 * [Ringer] over the repositories and the phone. A failure does not make it silent: choices that
 * cannot be read become the defaults, and a sound that cannot be played becomes the phone's default
 * ringtone. When that fails too, or Android refuses audio focus, the phone vibrates and the system
 * is asked to play the ringtone.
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
) : Ringer {
    private var current: CallId? = null
    private var silenced = false
    private var job: Job? = null
    private var ramp: Job? = null

    /** Whether this ringer has the phone vibrating for the current call. */
    private var vibrating = false

    override fun ring(call: RingingCall) {
        if (current != null) return
        current = call.id
        silenced = false
        job = scope.launch(dispatchers.main) { start(call) }
    }

    override fun silence() {
        silenced = true
        quiet()
    }

    override fun stop(call: CallId?) {
        if (call != null && call != current) return
        current = null
        quiet()
    }

    private fun quiet() {
        job?.cancel()
        ramp?.cancel()
        attemptNow { devices.player.stop() }
        attemptNow { devices.vibrator.cancel() }
        attemptNow { backup.cancel() }
        vibrating = false
    }

    private suspend fun start(call: RingingCall) {
        val choices = withTimeoutOrNull(CHOICES_TIMEOUT_MILLIS) { readChoices(call) } ?: Choices()
        val phone = phoneNow()
        val allowed = when {
            call.suppressedByDoNotDisturb != null -> !call.suppressedByDoNotDisturb

            !phone.doNotDisturb -> true

            else -> withTimeoutOrNull(DND_TIMEOUT_MILLIS) {
                attempt { devices.phone.doNotDisturbAllows(call.number) }
            } ?: false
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
        )
        // A call that makes no noise leaves the ringer free for the next one.
        if (plan.quiet) {
            current = null
            return
        }
        if (plan.vibrate) vibrate(choices.pattern)
        if (plan.sound) {
            sound(call.id, toneFor(call, choices), choices)
        } else if (!vibrating) {
            report(call.id, RingProblem.NoAlert)
        }
    }

    /** The app's choice for this person, else the contact's own ringtone, else everyone's choice. */
    private suspend fun toneFor(call: RingingCall, choices: Choices): Source {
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

    /** What [read] gives, or null when it fails or is slow, even if it cannot be interrupted. */
    private suspend fun <T> quickly(read: suspend () -> T?): T? {
        val reading = scope.async(dispatchers.io) { attempt(read) }
        return try {
            withTimeoutOrNull(TONE_TIMEOUT_MILLIS) { reading.await() }
        } finally {
            reading.cancel()
        }
    }

    private fun sound(call: CallId, source: Source, choices: Choices) {
        val startQuiet = choices.settings.startQuiet

        fun instead() {
            if (source.uri != devices.defaultTone) {
                sound(call, Source(devices.defaultTone), choices)
            } else {
                backUp(call, choices.pattern, RingProblem.SoundFailed)
            }
        }
        ramp?.cancel()
        val started = attemptNow {
            devices.player.play(
                source.uri,
                looping = true,
                volume = ringVolume(0, startQuiet),
                startMillis = source.startMillis,
            ) { failed ->
                if (failed && current == call && !silenced) instead()
            }
        } ?: PlayStart.Failed
        when {
            started == PlayStart.Failed -> instead()

            // Never two ringtones: ours stops once the system is playing one, and goes on otherwise.
            started == PlayStart.Refused && backUp(call, choices.pattern, RingProblem.SoundRefused) ->
                attemptNow { devices.player.stop() }

            startQuiet -> getLouder()
        }
    }

    private fun getLouder() {
        ramp = scope.launch(dispatchers.main) {
            var elapsed = 0L
            while (elapsed < RAMP_MILLIS) {
                delay(RAMP_STEP_MILLIS)
                elapsed += RAMP_STEP_MILLIS
                attemptNow { devices.player.setVolume(ringVolume(elapsed, true)) }
            }
        }
    }

    /**
     * Vibrates and has the system play the ringtone, because ours cannot be relied on. Returns
     * whether the system was asked to play it.
     */
    private fun backUp(call: CallId, pattern: VibrationPattern, problem: RingProblem): Boolean {
        if (!vibrating) vibrate(pattern)
        // The switches may have moved since the sound was started.
        val phone = phoneNow()
        val maySound = phone.ringer == RingerSwitch.Normal && !phone.ringVolumeZero
        val backedUp = maySound && attemptNow { backup.start() } == true
        val alerting = vibrating || backedUp
        // Told last, so that an app that stops the ringer in answer leaves nothing running.
        report(call, problem)
        if (!alerting) report(call, RingProblem.NoAlert)
        return backedUp
    }

    private fun vibrate(pattern: VibrationPattern) {
        vibrating = attemptNow {
            val strength = devices.vibrator.strengthControl
            val waveform = pattern.toWaveform(strength) ?: fallbackPattern.toWaveform(strength)
            if (waveform == null || !devices.vibrator.present) {
                false
            } else {
                devices.vibrator.vibrate(waveform, repeat = true)
                true
            }
        } == true
    }

    /** The phone's sound settings, or those of a phone that rings when they cannot be read. */
    private fun phoneNow(): PhoneAudio = attemptNow { devices.phone.now() } ?: PhoneAudio()

    private fun report(call: CallId, problem: RingProblem) {
        attemptNow { onProblem(call, problem) }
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
            ownTone = own?.sound?.tone != null,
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
