package dev.smartdialer.domain.capability

import dev.smartdialer.model.ModelKind

/** Whether a feature, or one thing it needs, can be used right now. */
sealed interface CapabilityState {
    /** It works. */
    data object Available : CapabilityState

    /** It is switched on but cannot work now. [fix] is null when the user can do nothing here. */
    data class Paused(val reason: PauseReason, val fix: Fix? = null) : CapabilityState

    /** It is switched off in the app: "Not enabled yet". */
    data object NotEnabled : CapabilityState
}

/** Why a feature is paused. The UI words it. */
sealed interface PauseReason {
    /** Not known: the check has not answered yet, or it failed. */
    data object Unknown : PauseReason

    /** The app is not the default phone app. */
    data object NotDefaultDialer : PauseReason

    /** An Android permission has not been granted. */
    data object PermissionMissing : PauseReason

    /** Shizuku is not running. */
    data object ShizukuNotRunning : PauseReason

    /** The app cannot hear this phone's calls. */
    data object NoCallAudio : PauseReason

    /** The app cannot speak into this phone's calls. */
    data object NoSpeechIntoCalls : PauseReason

    /** A model the feature needs has not been imported. */
    data object ModelMissing : PauseReason

    /** The required [feature] is itself paused. */
    data class DependencyPaused(val feature: FeatureId) : PauseReason
}

/** What the user can do about a pause. Only data: `app` turns it into an Android screen. */
sealed interface Fix {
    /** Ask to become the default phone app. */
    data object BecomeDefaultDialer : Fix

    /** Ask for these Android permissions, given by their manifest names. */
    data class GrantPermissions(val permissions: Set<String>) : Fix

    /** Explain how to start Shizuku, or open it. */
    data object StartShizuku : Fix

    /** Run the test of what this phone allows with call audio. */
    data object RunAudioTest : Fix

    /** Import a model of this [kind]. */
    data class ImportModel(val kind: ModelKind) : Fix
}
