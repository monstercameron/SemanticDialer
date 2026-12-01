package dev.smartdialer.feature.settings.gestures

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BackHand
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.feature.settings.R
import dev.smartdialer.feature.settings.common.Labeled
import dev.smartdialer.feature.settings.common.SettingsScaffold
import dev.smartdialer.feature.settings.common.label
import dev.smartdialer.feature.settings.common.pageViewModel
import dev.smartdialer.feature.settings.common.rememberGate
import dev.smartdialer.model.AnswerStyle
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ConnectedChoice
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.components.SwitchRow
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.LocalRepositories
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

@Composable
internal fun GesturesPage(navigator: Navigator, modifier: Modifier) {
    val settings = LocalRepositories.current.settings
    val model = pageViewModel { GesturesViewModel(settings.gestures, settings.appearance) }
    val gestures by model.gestures.collectAsState()
    val appearance by model.appearance.collectAsState()
    val saveFailed by model.saveFailed.collectAsState()

    SettingsScaffold(
        stringResource(R.string.settings_gestures_title),
        navigator,
        modifier,
        gate = rememberGate(FeatureId.Gestures),
        saveFailed = saveFailed,
    ) {
        SegmentedGroup(title = stringResource(R.string.settings_gestures_motion)) {
            SwitchRow(
                stringResource(R.string.settings_gestures_flip),
                gestures.flipToSilence,
                model::setFlipToSilence,
                supporting = stringResource(R.string.settings_gestures_flip_supporting),
                icon = Icons.Rounded.ScreenRotation,
            )
            SwitchRow(
                stringResource(R.string.settings_gestures_pocket),
                gestures.pocketProtection,
                model::setPocketProtection,
                supporting = stringResource(R.string.settings_gestures_pocket_supporting),
                icon = Icons.Rounded.BackHand,
            )
        }
        Labeled(stringResource(R.string.settings_answering)) {
            ConnectedChoice(
                AnswerStyle.entries.map { it to stringResource(it.label) },
                appearance.answerStyle,
                model::setAnswerStyle,
                Modifier.fillMaxWidth(),
            )
        }
        ActionButton(
            stringResource(R.string.settings_gestures_preview_action),
            onClick = { navigator.openSample(Destination.DuringCall(Page.Incoming)) },
            modifier = Modifier.fillMaxWidth(),
            icon = Icons.Rounded.Visibility,
            size = ActionSize.Medium,
        )
    }
}
