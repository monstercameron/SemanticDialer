package dev.smartdialer.feature.sound.model

import androidx.annotation.StringRes
import dev.smartdialer.feature.sound.R
import dev.smartdialer.feature.sound.device.PlaybackDevices
import dev.smartdialer.feature.sound.device.RingerSwitch
import dev.smartdialer.feature.sound.pattern.toWaveform
import dev.smartdialer.feature.sound.pattern.vibrates
import dev.smartdialer.feature.sound.ring.RAMP_MILLIS
import dev.smartdialer.feature.sound.ring.ringVolume
import dev.smartdialer.model.VibrationPattern
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val RAMP_STEP_MILLIS = 200L

/** Why a preview does less than was asked. */
internal enum class PreviewNotice(@param:StringRes val text: Int) {
    PhoneSilent(R.string.sound_preview_silent),
    DoNotDisturb(R.string.sound_preview_do_not_disturb),
    VolumeOff(R.string.sound_preview_volume_off),
    VibrateOnly(R.string.sound_preview_vibrate_only),
    NoToneAudio(R.string.sound_preview_no_audio),
    DefaultInstead(R.string.sound_preview_default_instead),
    ToneFailed(R.string.sound_preview_failed),
    NoVibrator(R.string.sound_preview_no_vibrator),
    Empty(R.string.sound_preview_empty),
}

/**
 * What is playing. [key] names it, or is null when nothing is. [step] is the step the melody has
 * reached, or -1. [notice] belongs to [noticeKey], which may be something that could not start.
 */
internal data class PreviewState(
    val key: String? = null,
    val step: Int = -1,
    val notice: PreviewNotice? = null,
    val noticeKey: String? = null,
) {
    fun noticeFor(item: String): PreviewNotice? = notice.takeIf { noticeKey == item }
}

/**
 * A sound to preview; a null [uri] is a tone that has no audio. [standIn] says that [uri] is the
 * phone's default ringtone, played because the chosen tone has no audio of its own. It starts, and
 * each repeat starts, at [startMillis].
 */
internal data class ToneRequest(val uri: String?, val standIn: Boolean = false, val startMillis: Long = 0)

/** Something to play: a [tone], a melody [pattern], or both, called [key]. */
internal data class PreviewRequest(
    val key: String,
    val tone: ToneRequest? = null,
    val pattern: VibrationPattern? = null,
    val loopTone: Boolean = false,
    val startQuiet: Boolean = false,
)

/**
 * Plays one thing at a time. It makes no noise while the phone is silent or on Do Not Disturb, and
 * no sound while it is on vibrate. A melody still shows its moving step then.
 */
internal class PreviewController(private val devices: PlaybackDevices, private val scope: CoroutineScope) {
    private val mutable = MutableStateFlow(PreviewState())
    val state: StateFlow<PreviewState> = mutable.asStateFlow()

    private var steps: Job? = null
    private var ramp: Job? = null

    /** Stops [request] when it is playing, and plays it otherwise. */
    fun toggle(request: PreviewRequest) {
        if (state.value.key == request.key) stop() else start(request)
    }

    /** Plays [request] from its start in place of what plays under the same key, if it does. */
    fun replace(request: PreviewRequest) {
        if (state.value.key == request.key) start(request)
    }

    fun stop() {
        release()
        mutable.value = PreviewState()
    }

    private fun release() {
        steps?.cancel()
        ramp?.cancel()
        devices.player.stop()
        devices.vibrator.cancel()
    }

    private fun start(request: PreviewRequest) {
        release()
        val phone = devices.phone.now()
        val blocked = when {
            phone.doNotDisturb -> PreviewNotice.DoNotDisturb
            phone.ringer == RingerSwitch.Silent -> PreviewNotice.PhoneSilent
            else -> null
        }
        var notice = blocked
        var sounds = false
        val tone = request.tone
        if (tone != null && blocked == null) {
            when {
                phone.ringer == RingerSwitch.Vibrate -> notice = PreviewNotice.VibrateOnly

                phone.ringVolumeZero -> notice = PreviewNotice.VolumeOff

                tone.uri == null -> notice = PreviewNotice.NoToneAudio

                else -> {
                    sounds = devices.player.play(
                        tone.uri,
                        looping = request.loopTone,
                        volume = ringVolume(0, request.startQuiet),
                        startMillis = tone.startMillis,
                    ) { failed -> toneEnded(request, failed) }
                    notice = when {
                        !sounds -> PreviewNotice.ToneFailed
                        tone.standIn -> PreviewNotice.DefaultInstead
                        else -> notice
                    }
                }
            }
        }
        val pattern = request.pattern
        val waveform = pattern?.toWaveform(devices.vibrator.strengthControl)
        if (pattern != null && waveform == null) notice = notice ?: PreviewNotice.Empty
        if (waveform != null) {
            if (!devices.vibrator.present) {
                notice = notice ?: PreviewNotice.NoVibrator
            } else if (blocked == null) {
                devices.vibrator.vibrate(waveform, repeat = true)
            }
        }
        val playing = sounds || waveform != null
        mutable.value = PreviewState(
            key = request.key.takeIf { playing },
            notice = notice,
            noticeKey = request.key,
        )
        if (pattern != null && pattern.vibrates) showSteps(pattern)
        if (sounds && request.startQuiet) getLouder()
    }

    private fun showSteps(pattern: VibrationPattern) {
        val millis = pattern.step.toMillis().coerceAtLeast(1)
        steps = scope.launch {
            var index = 0
            while (true) {
                mutable.update { it.copy(step = index) }
                index = (index + 1) % pattern.steps.size
                delay(millis)
            }
        }
    }

    private fun getLouder() {
        ramp = scope.launch {
            var elapsed = 0L
            while (elapsed < RAMP_MILLIS) {
                delay(RAMP_STEP_MILLIS)
                elapsed += RAMP_STEP_MILLIS
                devices.player.setVolume(ringVolume(elapsed, true))
            }
        }
    }

    private fun toneEnded(request: PreviewRequest, failed: Boolean) {
        if (state.value.key != request.key) return
        val notice = PreviewNotice.ToneFailed.takeIf { failed }
        if (request.pattern?.vibrates == true) {
            if (notice != null) mutable.update { it.copy(notice = notice) }
        } else {
            release()
            mutable.value = PreviewState(notice = notice, noticeKey = request.key)
        }
    }
}
