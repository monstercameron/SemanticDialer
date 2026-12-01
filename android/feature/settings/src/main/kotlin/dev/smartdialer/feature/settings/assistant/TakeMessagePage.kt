package dev.smartdialer.feature.settings.assistant

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PhoneMissed
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.feature.settings.R
import dev.smartdialer.feature.settings.common.Footnote
import dev.smartdialer.feature.settings.common.SettingsScaffold
import dev.smartdialer.feature.settings.common.pageViewModel
import dev.smartdialer.feature.settings.common.rememberGate
import dev.smartdialer.feature.settings.ports.LocalSettingsPorts
import dev.smartdialer.ui.a11y.Announcement
import dev.smartdialer.ui.a11y.announceChanges
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.components.SwitchRow
import dev.smartdialer.ui.nav.LocalRepositories
import dev.smartdialer.ui.nav.LocalRoute
import dev.smartdialer.ui.nav.Navigator

/** How long a missed call rings before the app answers it, in seconds. */
private const val ANSWER_AFTER_SECONDS = 25

@Composable
internal fun TakeMessagePage(navigator: Navigator, modifier: Modifier) {
    val store = LocalRepositories.current.settings.takeMessage
    val sample = LocalRoute.current.origin == DataOrigin.Sample
    val studio = LocalSettingsPorts.current.greetings(LocalRoute.current.origin)
    val model = pageViewModel { TakeMessageViewModel(store, canRecord = sample || studio != null, studio) }
    val state by model.state.collectAsState()
    val saveFailed by model.saveFailed.collectAsState()
    val settings = state.settings
    DisposableEffect(model) { onDispose { model.stopAll() } }
    // Leaving the app stops the microphone: nothing is recorded out of sight.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, model) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) model.stopAll() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    // The greeting that waits for the microphone permission.
    var asking by rememberSaveable { mutableStateOf<GreetingSlot?>(null) }
    var refused by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        refused = !granted
        asking?.takeIf { granted }?.let(model::toggleRecording)
        asking = null
    }
    val record: (GreetingSlot) -> Unit = { slot ->
        val needed = model.permissionNeeded()
        if (needed == null) {
            refused = false
            model.toggleRecording(slot)
        } else {
            asking = slot
            permission.launch(needed)
        }
    }

    SettingsScaffold(
        stringResource(R.string.settings_message_title),
        navigator,
        modifier,
        gate = rememberGate(FeatureId.TakeMessage),
        saveFailed = saveFailed,
    ) {
        SegmentedGroup {
            SwitchRow(
                stringResource(R.string.settings_message_missed),
                settings.onMissed,
                model::setOnMissed,
                supporting = pluralStringResource(
                    R.plurals.settings_message_answer_after,
                    ANSWER_AFTER_SECONDS,
                    ANSWER_AFTER_SECONDS,
                ),
                icon = Icons.AutoMirrored.Rounded.PhoneMissed,
            )
            SwitchRow(
                stringResource(R.string.settings_message_declined),
                settings.onDeclined,
                model::setOnDeclined,
                icon = Icons.Rounded.CallEnd,
            )
        }
        GreetingSection(GreetingSlot.Everyone, state, model, record)
        SegmentedGroup(title = stringResource(R.string.settings_message_contacts)) {
            SwitchRow(
                stringResource(R.string.settings_message_contacts_switch),
                settings.contactsGreetingOn,
                model::setContactsGreetingOn,
                supporting = stringResource(R.string.settings_message_optional),
                icon = Icons.Rounded.Contacts,
            )
        }
        if (settings.contactsGreetingOn) GreetingSection(GreetingSlot.Contacts, state, model, record)
        val problem = when (state.audio.problem) {
            null -> if (refused) R.string.settings_message_no_microphone else null
            GreetingProblem.CannotRecord -> R.string.settings_message_cannot_record
            GreetingProblem.NotSaved -> R.string.settings_message_not_saved
            GreetingProblem.CannotPlay -> R.string.settings_message_cannot_play
        }
        if (problem != null) Footnote(stringResource(problem), Modifier.announceChanges())
        Footnote(
            stringResource(
                when {
                    model.records -> R.string.settings_message_real
                    model.canRecord -> R.string.settings_message_simulated
                    else -> R.string.settings_message_no_recorder
                },
            ),
        )
        // The timer stays silent; starting and stopping are said once.
        Announcement(
            when {
                state.audio.recording != null -> stringResource(R.string.settings_message_recording_started)
                state.audio.stopped -> stringResource(R.string.settings_message_recording_stopped)
                else -> ""
            },
        )
    }
}
