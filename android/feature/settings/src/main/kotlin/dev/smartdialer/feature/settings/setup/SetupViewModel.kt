// The setup checklist. It always shows the phone's real state, also when opened from a sample page.

package dev.smartdialer.feature.settings.setup

import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.capability.FeatureRegistry
import dev.smartdialer.domain.capability.Fix
import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.domain.speech.ModelStore
import dev.smartdialer.feature.settings.common.SettingsViewModel
import dev.smartdialer.model.ModelKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** How one thing on the checklist stands. */
internal sealed interface SetupStatus {
    data object Ready : SetupStatus

    /** The phone has not been asked yet, or did not answer. */
    data object Checking : SetupStatus

    /** Switched off in this version of the app. */
    data object NotEnabled : SetupStatus

    /** Something is wrong. [fix] is null when the user can do nothing from here. */
    data class Needed(val reason: PauseReason, val fix: Fix?) : SetupStatus
}

/** How many kinds of model are imported, of how many. */
internal data class ModelCount(val imported: Int, val total: Int = ModelKind.entries.size)

internal data class SetupState(
    val phoneApp: SetupStatus,
    val contacts: SetupStatus,
    val notifications: SetupStatus,
    val shizuku: SetupStatus,
    val audioTest: SetupStatus,
    /** Null when there is no model store yet. */
    val models: ModelCount?,
)

/** A feature's state as one line of the checklist. */
internal fun setupStatus(state: CapabilityState): SetupStatus = when (state) {
    CapabilityState.Available -> SetupStatus.Ready

    CapabilityState.NotEnabled -> SetupStatus.NotEnabled

    is CapabilityState.Paused -> if (state.reason == PauseReason.Unknown) {
        SetupStatus.Checking
    } else {
        SetupStatus.Needed(state.reason, state.fix)
    }
}

/** Whether Shizuku runs, as far as the state of the call audio feature tells. */
internal fun shizukuStatus(callAudio: CapabilityState): SetupStatus {
    val paused = callAudio as? CapabilityState.Paused
    val reason = paused?.reason
    return when {
        // Shizuku runs and has not allowed the app.
        reason == PauseReason.PermissionMissing && paused.fix == Fix.StartShizuku -> setupStatus(callAudio)

        // These are found by using Shizuku, so it runs.
        reason == PauseReason.NoCallAudio || reason == PauseReason.NoSpeechIntoCalls -> SetupStatus.Ready

        reason == null || reason == PauseReason.ShizukuNotRunning -> setupStatus(callAudio)

        else -> SetupStatus.Checking
    }
}

/**
 * [notificationsAllowed] asks the phone; the page calls [refresh] when it returns to the screen.
 * [notificationPermission] is what to ask for when they are not allowed.
 */
internal class SetupViewModel(
    features: FeatureRegistry,
    private val notificationsAllowed: () -> Boolean,
    private val notificationPermission: String,
    models: ModelStore?,
) : SettingsViewModel() {
    private val calls = features.state(FeatureId.Calls)
    private val recents = features.state(FeatureId.Recents)
    private val callAudio = features.state(FeatureId.CallAudio)
    private val notifications = MutableStateFlow(notificationsAllowed())

    private val modelCount: Flow<ModelCount?> = models?.models()
        ?.map<_, ModelCount?> { all -> ModelCount(all.map { it.kind }.distinct().size) }
        ?.catch { emit(null) }
        ?: flowOf(null)

    val state: StateFlow<SetupState> =
        combine(calls, recents, callAudio, notifications, modelCount, ::checklist).asState(
            checklist(calls.value, recents.value, callAudio.value, notifications.value, null),
        )

    fun refresh() {
        notifications.value = notificationsAllowed()
    }

    private fun checklist(
        calls: CapabilityState,
        recents: CapabilityState,
        callAudio: CapabilityState,
        notificationsOn: Boolean,
        models: ModelCount?,
    ) = SetupState(
        phoneApp = setupStatus(calls),
        contacts = setupStatus(recents),
        notifications = if (notificationsOn) {
            SetupStatus.Ready
        } else {
            val fix = Fix.GrantPermissions(setOf(notificationPermission))
            SetupStatus.Needed(PauseReason.PermissionMissing, fix)
        },
        shizuku = shizukuStatus(callAudio),
        audioTest = setupStatus(callAudio),
        models = models,
    )
}
