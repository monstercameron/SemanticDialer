package dev.smartdialer.platform.audio.capability

import dev.smartdialer.domain.capability.CapabilityProbe
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.Fix
import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.platform.audio.AudioCall
import dev.smartdialer.platform.audio.AudioFailure
import dev.smartdialer.platform.audio.CallOutput
import dev.smartdialer.platform.audio.LiveAudioCalls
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

    /**
     * Tested with this SIM, network and output, but before the system or Shizuku changed: the test
     * has to be run again.
     */
    ChangedSinceTest,
    Works,
    DoesNotWork,
}

/** What is proven for one call as it is now, and what needs testing. */
data class CallQualification(
    /** Null while any part is unknown, and then nothing counts for the call. */
    val setup: CallSetup?,
    /** The parts that are unknown. */
    val unknown: Set<SetupPart>,
    val abilities: Map<AudioAbility, AbilityStatus>,
)

/** The routes that tests have proven. Live use takes no other. */
internal interface ProvenRoutes {
    /** The configuration of [call] now, or null while any part of it is unknown. */
    fun setup(call: AudioCall): CallSetup?

    /** Changes when Shizuku's server does, which changes every configuration. */
    val server: StateFlow<String?>

    fun captureRoute(side: CaptureSide, setup: CallSetup): CaptureRoute?

    fun speechRoute(setup: CallSetup): SpeechRoute?

    /** Real use found that a proven ability does not work after all. */
    fun disprove(ability: AudioAbility, setup: CallSetup, failure: AudioFailure)
}

/**
 * What this phone is known to be able to do with call audio. It only becomes able through a test of
 * this module ([dev.smartdialer.platform.audio.probe.AudioProbe]), and only for calls in exactly
 * the configuration that was tested ([CallSetup]).
 */
class PhoneAudioCapabilities internal constructor(
    private val store: ProbeResults,
    private val shizuku: StateFlow<ShizukuState>,
    private val setups: CallSetups,
    private val calls: LiveAudioCalls,
) {
    /** Every stored result, whether or not it counts now. */
    val results: StateFlow<List<AbilityResult>> get() = store.all

    /** Whether [result] was made on the system and Shizuku of now. */
    fun countsNow(result: AbilityResult): Boolean = setups.current(result.setup)

    fun status(ability: AudioAbility, setup: CallSetup): AbilityStatus {
        val matching = store.all.value.filter { it.ability == ability && it.setup.sameLine(setup) }
        val exact = matching.firstOrNull { it.setup == setup }
        return when {
            exact != null -> if (exact.works) AbilityStatus.Works else AbilityStatus.DoesNotWork
            matching.isNotEmpty() -> AbilityStatus.ChangedSinceTest
            else -> AbilityStatus.NotTested
        }
    }

    /** What is proven for [call] as it is now. */
    fun qualification(call: AudioCall): CallQualification {
        val setup = setups.of(call)
        return CallQualification(
            setup,
            setups.missing(call),
            AudioAbility.entries.associateWith { ability ->
                setup?.let { status(ability, it) } ?: AbilityStatus.NotTested
            },
        )
    }

    /**
     * The tested configurations in which all of [abilities] work on the system and Shizuku of now.
     * This says what was proven, not that a call there is now is in one of them.
     */
    fun proven(vararg abilities: AudioAbility): List<CallSetup> = store.all.value
        .filter { it.works && countsNow(it) }
        .groupBy({ it.setup }, { it.ability })
        .filterValues { it.containsAll(abilities.toList()) }
        .keys.toList()

    /**
     * Whether every call that [output] is a question about now is heard there, in a configuration in
     * which all of [abilities] work. Those are the connected calls that are not held, or, while
     * there is none, as when one rings, every call. No call means no.
     */
    private fun usable(output: CallOutput, vararg abilities: AudioAbility): Boolean {
        if (shizuku.value != ShizukuState.Ready) return false
        val all = calls.calls.value
        val asked = all.filter { it.connected && !it.held }.ifEmpty { all }
        return asked.isNotEmpty() && asked.all { call ->
            val setup = setups.of(call)
            call.output == output && setup != null && abilities.all { status(it, setup) == AbilityStatus.Works }
        }
    }

    /**
     * The one source of `ConsentInput.canSpeakNotice`: true only when a test proved that the other
     * person hears speech sent into a call configured as the one now heard on [output], and Shizuku
     * is ready.
     */
    fun canSpeakNotice(output: CallOutput): Boolean = usable(output, AudioAbility.SpeakToCaller)

    /** Both sides of the call now heard on [output] can be captured. */
    fun canRecord(output: CallOutput): Boolean = usable(output, AudioAbility.HearCaller, AudioAbility.CaptureOwn)

    /** The caller alone can be heard on the call now on [output], as for a message. */
    fun canHearCaller(output: CallOutput): Boolean = usable(output, AudioAbility.HearCaller)

    private fun route(ability: AudioAbility, setup: CallSetup): String? {
        if (!setups.current(setup)) return null
        return store.all.value.firstOrNull { it.ability == ability && it.setup == setup && it.works }?.route
    }

    /** What live capture and speech may use. */
    internal val routes: ProvenRoutes = object : ProvenRoutes {
        override fun setup(call: AudioCall): CallSetup? = setups.of(call)

        override val server: StateFlow<String?> get() = setups.server

        override fun captureRoute(side: CaptureSide, setup: CallSetup): CaptureRoute? {
            val ability = if (side == CaptureSide.Caller) AudioAbility.HearCaller else AudioAbility.CaptureOwn
            val name = route(ability, setup) ?: return null
            return CaptureRoute.entries.firstOrNull { it.name == name }
        }

        override fun speechRoute(setup: CallSetup): SpeechRoute? {
            val name = route(AudioAbility.SpeakToCaller, setup) ?: return null
            return SpeechRoute.entries.firstOrNull { it.name == name }
        }

        override fun disprove(ability: AudioAbility, setup: CallSetup, failure: AudioFailure) =
            store.disprove(ability, setup, failure)
    }

    /** Whether Shizuku is ready. Call audio needs it on every use. */
    fun shizukuProbe(): CapabilityProbe = CapabilityProbe {
        shizuku.map { pause(it) ?: CapabilityState.Available }.distinctUntilChanged()
    }

    /** Whether some tested kind of call can record both sides. Each call is checked when it is used. */
    fun recordingProbe(): CapabilityProbe =
        proven(PauseReason.NoCallAudio, AudioAbility.HearCaller, AudioAbility.CaptureOwn)

    fun hearingProbe(): CapabilityProbe = proven(PauseReason.NoCallAudio, AudioAbility.HearCaller)

    fun speechProbe(): CapabilityProbe = proven(PauseReason.NoSpeechIntoCalls, AudioAbility.SpeakToCaller)

    private fun proven(reason: PauseReason, vararg needed: AudioAbility) = CapabilityProbe {
        val state: Flow<CapabilityState> = combine(shizuku, setups.server, store.all) { now, _, _ ->
            pause(now) ?: if (proven(*needed).isNotEmpty()) {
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
