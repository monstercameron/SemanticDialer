package dev.smartdialer.platform.audio.capability

import dev.smartdialer.domain.capability.CapabilityProbe
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.Fix
import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.platform.audio.AudioFailure
import dev.smartdialer.platform.audio.CallOutput
import dev.smartdialer.platform.audio.privileged.CaptureRoute
import dev.smartdialer.platform.audio.privileged.CaptureSide
import dev.smartdialer.platform.audio.privileged.SpeechRoute
import dev.smartdialer.platform.audio.probe.AbilityResult
import dev.smartdialer.platform.audio.probe.AudioAbility
import dev.smartdialer.platform.audio.probe.ProbeResults
import dev.smartdialer.platform.audio.shizuku.ShizukuState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** What the tests on this phone say about one ability. Anything but [Works] counts as no. */
enum class AbilityStatus {
    NotTested,

    /** Tested before a system update: the test has to be run again. */
    UpdatedSinceTest,
    Works,
    DoesNotWork,
}

/** The routes that tests have proven. Live use takes no other. */
internal interface ProvenRoutes {
    fun captureRoute(side: CaptureSide, output: CallOutput): CaptureRoute?

    fun speechRoute(output: CallOutput): SpeechRoute?

    /** Real use found that a proven ability does not work after all. */
    fun disprove(ability: AudioAbility, output: CallOutput, failure: AudioFailure)
}

/**
 * What this phone is known to be able to do with call audio. It only becomes able through a test of
 * this module on this build of the system ([dev.smartdialer.platform.audio.probe.AudioProbe]).
 */
class PhoneAudioCapabilities internal constructor(
    private val store: ProbeResults,
    private val shizuku: StateFlow<ShizukuState>,
) {
    /** Every stored result, of this build and of earlier ones. */
    val results: StateFlow<List<AbilityResult>> get() = store.all

    fun status(ability: AudioAbility, output: CallOutput): AbilityStatus {
        val matching = store.all.value.filter { it.ability == ability && it.output == output }
        val current = matching.firstOrNull { it.build == store.build }
        return when {
            current != null -> if (current.works) AbilityStatus.Works else AbilityStatus.DoesNotWork
            matching.isNotEmpty() -> AbilityStatus.UpdatedSinceTest
            else -> AbilityStatus.NotTested
        }
    }

    private fun usable(ability: AudioAbility, output: CallOutput) =
        shizuku.value == ShizukuState.Ready && status(ability, output) == AbilityStatus.Works

    /**
     * The one source of `ConsentInput.canSpeakNotice`: true only when a test with the call heard on
     * [output] proved that the other person hears speech sent into the call, and Shizuku is ready.
     */
    fun canSpeakNotice(output: CallOutput): Boolean = usable(AudioAbility.SpeakToCaller, output)

    /** Both sides of a call heard on [output] can be captured. */
    fun canRecord(output: CallOutput): Boolean =
        usable(AudioAbility.HearCaller, output) && usable(AudioAbility.CaptureOwn, output)

    /** The caller alone can be heard, as for a message. */
    fun canHearCaller(output: CallOutput): Boolean = usable(AudioAbility.HearCaller, output)

    private fun route(ability: AudioAbility, output: CallOutput): String? = store.all.value.firstOrNull {
        it.ability == ability && it.output == output && it.build == store.build && it.works
    }?.route

    /** What live capture and speech may use. */
    internal val routes: ProvenRoutes = object : ProvenRoutes {
        override fun captureRoute(side: CaptureSide, output: CallOutput): CaptureRoute? {
            val ability = if (side == CaptureSide.Caller) AudioAbility.HearCaller else AudioAbility.CaptureOwn
            val name = route(ability, output) ?: return null
            return CaptureRoute.entries.firstOrNull { it.name == name }
        }

        override fun speechRoute(output: CallOutput): SpeechRoute? {
            val name = route(AudioAbility.SpeakToCaller, output) ?: return null
            return SpeechRoute.entries.firstOrNull { it.name == name }
        }

        override fun disprove(ability: AudioAbility, output: CallOutput, failure: AudioFailure) =
            store.disprove(ability, output, failure)
    }

    /** Whether Shizuku is ready. Call audio needs it on every use. */
    fun shizukuProbe(): CapabilityProbe = CapabilityProbe {
        shizuku.map { pause(it) ?: CapabilityState.Available }.distinctUntilChanged()
    }

    /** Whether some tested output can record both sides. Which one is checked during the call. */
    fun recordingProbe(): CapabilityProbe =
        proven(PauseReason.NoCallAudio, listOf(AudioAbility.HearCaller, AudioAbility.CaptureOwn))

    fun hearingProbe(): CapabilityProbe = proven(PauseReason.NoCallAudio, listOf(AudioAbility.HearCaller))

    fun speechProbe(): CapabilityProbe = proven(PauseReason.NoSpeechIntoCalls, listOf(AudioAbility.SpeakToCaller))

    private fun proven(reason: PauseReason, needed: List<AudioAbility>) = CapabilityProbe {
        val state: Flow<CapabilityState> = combine(shizuku, store.all) { now, _ ->
            pause(now) ?: if (CallOutput.entries.any { output ->
                    needed.all { status(it, output) == AbilityStatus.Works }
                }
            ) {
                CapabilityState.Available
            } else {
                CapabilityState.Paused(reason, Fix.RunAudioTest)
            }
        }
        state.distinctUntilChanged()
    }

    /** The domain has one fix for Shizuku; [ShizukuState] tells the UI which step is missing. */
    private fun pause(state: ShizukuState): CapabilityState.Paused? = when (state) {
        ShizukuState.Ready -> null

        ShizukuState.NoPermission -> CapabilityState.Paused(PauseReason.PermissionMissing, Fix.StartShizuku)

        ShizukuState.NotInstalled, ShizukuState.NotRunning, ShizukuState.Outdated ->
            CapabilityState.Paused(PauseReason.ShizukuNotRunning, Fix.StartShizuku)
    }
}
