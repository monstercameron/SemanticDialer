// Whether the assistant, or typing, can work on a call now. Anything not proven is a reason not to.

package dev.smartdialer.assistant

import dev.smartdialer.domain.assistant.AssistantMode
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.model.ModelKind
import dev.smartdialer.platform.audio.CallOutput
import dev.smartdialer.platform.audio.shizuku.ShizukuState

/** What is true now of the phone and the app, each asked when needed. */
internal class AbilityFacts(
    val feature: (FeatureId) -> CapabilityState,
    /** The saved data can be read and written. */
    val savedData: () -> Boolean,
    val shizuku: () -> ShizukuState,
    /** The call audio test is using a call. */
    val testing: () -> Boolean,
    /** Where the call is heard now. */
    val output: () -> CallOutput,
    /** A test on this phone heard the caller with this output, and Shizuku is ready. */
    val hears: (CallOutput) -> Boolean,
    /** A test on this phone proved speech into the call with this output, and Shizuku is ready. */
    val speaks: (CallOutput) -> Boolean,
    /** The kinds of model that are imported. */
    val models: () -> Set<ModelKind>,
)

/** The reason behind [state], following what it depends on, or null when it works. */
internal fun rootPause(state: CapabilityState, feature: (FeatureId) -> CapabilityState): PauseReason? = when (state) {
    CapabilityState.Available -> null

    CapabilityState.NotEnabled -> PauseReason.Unknown

    is CapabilityState.Paused -> when (val reason = state.reason) {
        // Requirements never form a circle, so this ends.
        is PauseReason.DependencyPaused -> rootPause(feature(reason.feature), feature) ?: PauseReason.Unknown

        else -> reason
    }
}

private fun AbilityFacts.phone(feature: FeatureId): PauseReason? {
    rootPause(this.feature(feature), this.feature)?.let { return it }
    return when {
        shizuku() == ShizukuState.NoPermission -> PauseReason.PermissionMissing

        shizuku() != ShizukuState.Ready -> PauseReason.ShizukuNotRunning

        // The test has the call's audio.
        testing() -> PauseReason.Unknown

        else -> null
    }
}

/** Why the assistant cannot work in [mode] on the call in front now, or null when it can. */
internal fun assistantBlocker(facts: AbilityFacts, mode: AssistantMode): PauseReason? {
    val feature = if (mode == AssistantMode.Screening) FeatureId.ManualScreening else FeatureId.TakeMessage
    facts.phone(feature)?.let { return it }
    val output = facts.output()
    val models = facts.models()
    return when {
        !facts.savedData() -> PauseReason.Unknown
        !facts.hears(output) -> PauseReason.NoCallAudio
        !facts.speaks(output) -> PauseReason.NoSpeechIntoCalls
        ModelKind.Voice !in models || ModelKind.LiveTranscription !in models -> PauseReason.ModelMissing
        else -> null
    }
}

/** Why typed words cannot be spoken into the call in front now, or null when they can. */
internal fun typingBlocker(facts: AbilityFacts, emergency: Boolean): PauseReason? {
    if (emergency) return PauseReason.Unknown
    facts.phone(FeatureId.TypeToSpeak)?.let { return it }
    return when {
        !facts.speaks(facts.output()) -> PauseReason.NoSpeechIntoCalls
        ModelKind.Voice !in facts.models() -> PauseReason.ModelMissing
        else -> null
    }
}
