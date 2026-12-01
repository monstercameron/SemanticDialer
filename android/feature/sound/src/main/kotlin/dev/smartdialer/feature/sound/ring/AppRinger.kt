package dev.smartdialer.feature.sound.ring

import android.content.Context
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.feature.sound.device.PlaybackDevices
import dev.smartdialer.feature.sound.device.androidPlayback
import dev.smartdialer.feature.sound.model.deviceUri
import dev.smartdialer.feature.sound.pattern.chosen
import dev.smartdialer.feature.sound.pattern.fallbackPattern
import dev.smartdialer.feature.sound.pattern.toWaveform
import dev.smartdialer.feature.sound.pattern.vibrates
import dev.smartdialer.model.CallId
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.RingSettings
import dev.smartdialer.model.VibrationPattern
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The longest a call waits for the user's choices before ringing with everyone's. */
private const val CHOICES_TIMEOUT_MILLIS = 1_500L

/** The longest a call waits for Do Not Disturb's answer before staying silent. */
private const val DND_TIMEOUT_MILLIS = 5_000L

private const val RAMP_STEP_MILLIS = 200L

/** What one call rings with. */
private data class Choices(val settings: RingSettings, val pattern: VibrationPattern)

/**
 * The ringer for the call service. [repositories] must be the real ones; [scope] lives as long as
 * the process.
 */
fun androidRinger(
    context: Context,
    repositories: Repositories,
    scope: CoroutineScope,
    dispatchers: AppDispatchers,
): Ringer {
    val devices = androidPlayback(context.applicationContext, dispatchers)
    return AppRinger(repositories, devices, scope, dispatchers)
}

/**
 * [Ringer] over the repositories and the phone. It is never silent because something failed: choices
 * that cannot be read become the defaults, a sound that cannot be played becomes the phone's default
 * ringtone, and when that fails too the phone vibrates.
 */
internal class AppRinger(
    private val repositories: Repositories,
    private val devices: PlaybackDevices,
    private val scope: CoroutineScope,
    private val dispatchers: AppDispatchers,
) : Ringer {
    private var current: CallId? = null
    private var silenced = false
    private var job: Job? = null
    private var ramp: Job? = null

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
        devices.player.stop()
        devices.vibrator.cancel()
    }

    private suspend fun start(call: RingingCall) {
        val choices = withTimeoutOrNull(CHOICES_TIMEOUT_MILLIS) { readChoices(call) }
            ?: Choices(RingSettings(), fallbackPattern)
        val phone = devices.phone.now()
        val allowed = when {
            call.suppressedByDoNotDisturb != null -> !call.suppressedByDoNotDisturb

            !phone.doNotDisturb -> true

            else -> withTimeoutOrNull(DND_TIMEOUT_MILLIS) {
                devices.phone.doNotDisturbAllows(call.number)
            } ?: false
        }
        if (silenced || current != call.id) return
        // The switches may have moved while we waited.
        val plan = planRing(
            mode = choices.settings.mode,
            phone = devices.phone.now(),
            allowedByDoNotDisturb = allowed,
            silentRequested = call.silentRingingRequested,
            otherCall = call.otherCallInProgress,
        )
        // A call that makes no noise leaves the ringer free for the next one.
        if (plan.quiet) current = null
        if (plan.vibrate) vibrate(choices.pattern)
        if (plan.sound) {
            val tone = choices.settings.tone.deviceUri() ?: devices.defaultTone
            sound(tone, choices)
        }
    }

    private fun sound(uri: String, choices: Choices) {
        val startQuiet = choices.settings.startQuiet

        fun instead() {
            if (uri != devices.defaultTone) sound(devices.defaultTone, choices) else vibrate(choices.pattern)
        }
        ramp?.cancel()
        val started = devices.player.play(uri, looping = true, volume = ringVolume(0, startQuiet)) { failed ->
            if (failed && current != null && !silenced) instead()
        }
        if (!started) {
            instead()
        } else if (startQuiet) {
            ramp = scope.launch(dispatchers.main) {
                var elapsed = 0L
                while (elapsed < RAMP_MILLIS) {
                    delay(RAMP_STEP_MILLIS)
                    elapsed += RAMP_STEP_MILLIS
                    devices.player.setVolume(ringVolume(elapsed, true))
                }
            }
        }
    }

    private fun vibrate(pattern: VibrationPattern) {
        if (!devices.vibrator.present) return
        val strength = devices.vibrator.strengthControl
        val waveform = pattern.toWaveform(strength) ?: fallbackPattern.toWaveform(strength) ?: return
        devices.vibrator.vibrate(waveform, repeat = true)
    }

    /** The person's choices over everyone's. A part that cannot be read keeps its default. */
    private suspend fun readChoices(call: RingingCall): Choices {
        val everyone = attempt { repositories.settings.ring.value.value } ?: RingSettings()
        val person = call.person ?: call.number?.let { number ->
            attempt { repositories.contacts.lookup(number)?.id } ?: PersonId.ofNumber(number)
        }
        val own = person?.let { attempt { repositories.personPrefs.prefs(it).first() } }
        val settings = if (own == null) everyone else everyone.withChoicesOf(own.sound)
        val patterns = attempt { repositories.sounds.catalog().first().patterns }.orEmpty()
        val pattern = patterns.chosen(settings.pattern)
        return Choices(settings, if (pattern.vibrates) pattern else fallbackPattern)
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
}
