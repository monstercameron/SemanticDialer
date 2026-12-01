package dev.smartdialer.feature.settings.assistant

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PhoneMissed
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.feature.settings.R
import dev.smartdialer.feature.settings.common.Footnote
import dev.smartdialer.feature.settings.common.SettingsScaffold
import dev.smartdialer.feature.settings.common.pageViewModel
import dev.smartdialer.feature.settings.common.rememberGate
import dev.smartdialer.ui.a11y.Announcement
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
    val model = pageViewModel { TakeMessageViewModel(store, canRecord = sample) }
    val state by model.state.collectAsState()
    val saveFailed by model.saveFailed.collectAsState()
    val settings = state.settings
    DisposableEffect(model) { onDispose { model.stopAll() } }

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
        GreetingSection(GreetingSlot.Everyone, state, model)
        SegmentedGroup(title = stringResource(R.string.settings_message_contacts)) {
            SwitchRow(
                stringResource(R.string.settings_message_contacts_switch),
                settings.contactsGreetingOn,
                model::setContactsGreetingOn,
                supporting = stringResource(R.string.settings_message_optional),
                icon = Icons.Rounded.Contacts,
            )
        }
        if (settings.contactsGreetingOn) GreetingSection(GreetingSlot.Contacts, state, model)
        Footnote(
            stringResource(
                if (model.canRecord) R.string.settings_message_simulated else R.string.settings_message_no_recorder,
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
