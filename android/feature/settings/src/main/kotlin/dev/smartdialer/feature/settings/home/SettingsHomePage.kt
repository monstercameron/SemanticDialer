package dev.smartdialer.feature.settings.home

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Quickreply
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material.icons.rounded.Voicemail
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.capability.Fix
import dev.smartdialer.feature.settings.R
import dev.smartdialer.feature.settings.common.BlockGap
import dev.smartdialer.feature.settings.common.Chevron
import dev.smartdialer.feature.settings.common.SettingsScaffold
import dev.smartdialer.feature.settings.common.notEnabledHere
import dev.smartdialer.feature.settings.common.pageViewModel
import dev.smartdialer.feature.settings.common.rememberGate
import dev.smartdialer.model.UnknownCallerAction
import dev.smartdialer.ui.components.CapabilityNotice
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.components.featureNameRes
import dev.smartdialer.ui.format.CountOf
import dev.smartdialer.ui.format.countText
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.LocalFix
import dev.smartdialer.ui.nav.LocalRepositories
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page
import dev.smartdialer.ui.R as UiR

@Composable
internal fun SettingsHomePage(navigator: Navigator, modifier: Modifier) {
    val repositories = LocalRepositories.current
    val model = pageViewModel { SettingsHomeViewModel(repositories.settings, repositories.rules) }
    val state by model.state.collectAsState()
    val saveFailed by model.saveFailed.collectAsState()
    var editingReplies by rememberSaveable { mutableStateOf(false) }
    val defaults = stringArrayResource(R.array.settings_default_replies).toList()
    val callsGate = rememberGate(FeatureId.Calls)
    val needsDefaultDialer = (callsGate?.state as? CapabilityState.Paused)?.fix == Fix.BecomeDefaultDialer

    SettingsScaffold(
        stringResource(R.string.settings_home_title),
        navigator,
        modifier,
        large = true,
        saveFailed = saveFailed,
    ) {
        if (needsDefaultDialer && callsGate != null) {
            CapabilityNotice(
                FeatureId.Calls,
                callsGate.state,
                LocalFix.current,
                Modifier.padding(bottom = BlockGap),
                allowDismissDefaultDialer = false,
            )
        }
        SegmentedGroup(title = stringResource(R.string.settings_home_calls)) {
            LinkRow(
                navigator,
                Page.ScreeningSettings,
                stringResource(R.string.settings_screening_title),
                Icons.Rounded.SupportAgent,
                unlessOff(FeatureId.ManualScreening, screeningSummary(state.unknownCallers)),
            )
            LinkRow(
                navigator,
                Page.TakeMessage,
                stringResource(R.string.settings_message_title),
                Icons.Rounded.Voicemail,
                unlessOff(FeatureId.TakeMessage, stringResource(state.message.label)),
            )
            LinkRow(
                navigator,
                Page.RecordingSettings,
                stringResource(R.string.settings_recording_title),
                Icons.Rounded.RadioButtonChecked,
                unlessOff(FeatureId.Recording, stringResource(state.recording.label)),
            )
            LinkRow(
                navigator,
                Page.RecordingRules,
                stringResource(R.string.settings_recording_rules),
                Icons.Rounded.Gavel,
                stringResource(R.string.settings_home_recording_rules_supporting),
            )
            LinkRow(
                navigator,
                Page.Blocking,
                stringResource(R.string.settings_blocking_title),
                Icons.Rounded.Block,
                state.ruleCount?.let { unlessOff(FeatureId.Blocking, countText(CountOf.Rules, it)) },
            )
            ListRow(
                stringResource(R.string.settings_replies_title),
                supporting = if (state.replies.isEmpty()) {
                    stringResource(R.string.settings_replies_defaults)
                } else {
                    stringResource(R.string.settings_replies_own)
                },
                icon = Icons.Rounded.Quickreply,
                trailing = { Chevron() },
                onClick = { editingReplies = true },
            )
        }
        HearingSection()
        PhoneAndSystem(navigator)
        WatchAndCarSection()
    }

    if (editingReplies) {
        RepliesDialog(
            replies = state.replies.ifEmpty { defaults },
            onDismiss = { editingReplies = false },
            onSave = {
                model.saveReplies(it, defaults)
                editingReplies = false
            },
        )
    }
}

@Composable
private fun PhoneAndSystem(navigator: Navigator) {
    SegmentedGroup(title = stringResource(R.string.settings_home_phone)) {
        LinkRow(
            navigator,
            Page.Places,
            stringResource(R.string.settings_home_places),
            Icons.Rounded.LocationOn,
            stringResource(R.string.settings_home_places_supporting),
        )
        LinkRow(
            navigator,
            Page.Sounds,
            stringResource(R.string.settings_home_sounds),
            Icons.Rounded.NotificationsActive,
            stringResource(R.string.settings_home_sounds_supporting),
        )
        LinkRow(
            navigator,
            Page.Gestures,
            stringResource(R.string.settings_gestures_title),
            Icons.Rounded.ScreenRotation,
            stringResource(R.string.settings_home_gestures_supporting),
        )
        LinkRow(
            navigator,
            Page.Portraits,
            stringResource(R.string.settings_home_portraits),
            Icons.Rounded.PhotoLibrary,
            stringResource(R.string.settings_home_portraits_supporting),
        )
        LinkRow(
            navigator,
            Page.Appearance,
            stringResource(R.string.settings_appearance_title),
            Icons.Rounded.Palette,
            stringResource(R.string.settings_home_appearance_supporting),
        )
    }
    SegmentedGroup(title = stringResource(R.string.settings_home_system)) {
        LinkRow(
            navigator,
            Page.OfflineData,
            stringResource(R.string.settings_data_title),
            Icons.Rounded.Download,
            stringResource(R.string.settings_home_data_supporting),
        )
        LinkRow(
            navigator,
            Page.Setup,
            stringResource(R.string.settings_home_setup),
            Icons.Rounded.CheckCircle,
            null,
        )
    }
}

/** [summary], unless this is a real page and the feature it is about is not enabled. */
@Composable
private fun unlessOff(feature: FeatureId, summary: String): String = if (notEnabledHere(feature)) {
    stringResource(UiR.string.ui_capability_not_enabled_title, stringResource(featureNameRes(feature)))
} else {
    summary
}

@Composable
private fun screeningSummary(action: UnknownCallerAction): String = stringResource(
    when (action) {
        UnknownCallerAction.Screen -> R.string.settings_home_unknown_screen
        UnknownCallerAction.Ask -> R.string.settings_home_unknown_ask
        UnknownCallerAction.Ring -> R.string.settings_home_unknown_ring
    },
)

private val MessageSummary.label: Int
    get() = when (this) {
        MessageSummary.MissedAndDeclined -> R.string.settings_home_message_both
        MessageSummary.Missed -> R.string.settings_home_message_missed
        MessageSummary.Declined -> R.string.settings_home_message_declined
        MessageSummary.Off -> R.string.settings_home_message_off
    }

private val RecordingSummary.label: Int
    get() = when (this) {
        RecordingSummary.AllCalls -> R.string.settings_home_recording_all
        RecordingSummary.AllContacts -> R.string.settings_home_recording_contacts
        RecordingSummary.UnknownNumbers -> R.string.settings_home_recording_unknown
        RecordingSummary.SelectedContacts -> R.string.settings_home_recording_selected
        RecordingSummary.NotAutomatic -> R.string.settings_home_recording_off
    }

@Composable
private fun LinkRow(navigator: Navigator, page: Page, title: String, icon: ImageVector, supporting: String?) {
    ListRow(
        title,
        supporting = supporting,
        icon = icon,
        trailing = { Chevron() },
        onClick = { navigator.open(Destination.of(page)) },
    )
}
