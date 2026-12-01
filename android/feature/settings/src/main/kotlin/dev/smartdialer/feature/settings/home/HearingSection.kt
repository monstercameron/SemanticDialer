package dev.smartdialer.feature.settings.home

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Accessibility
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.smartdialer.feature.settings.R
import dev.smartdialer.feature.settings.common.BlockGap
import dev.smartdialer.feature.settings.common.Chevron
import dev.smartdialer.ui.a11y.announceChanges
import dev.smartdialer.ui.components.Banner
import dev.smartdialer.ui.components.BannerKind
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup

/**
 * TTY and real-time text: what this phone reports, and the system screens that change them. Nothing
 * where the page is given no phone to ask.
 */
@Composable
internal fun HearingSection() {
    val phone = LocalHearingPhone.current ?: return
    var state by remember { mutableStateOf<HearingState?>(null) }
    var failed by remember { mutableStateOf(false) }
    // Counts the returns to this page, after which a setting may have changed.
    var visit by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { visit++ }
    LaunchedEffect(phone, visit) { state = phone.read() }

    fun open(screen: HearingScreen) {
        failed = !phone.open(screen)
    }

    if (failed) {
        Banner(
            stringResource(R.string.settings_hearing_no_screen),
            Icons.Rounded.ErrorOutline,
            Modifier.padding(bottom = BlockGap).announceChanges(),
            kind = BannerKind.Warning,
        )
    }
    SegmentedGroup(title = stringResource(R.string.settings_hearing_title)) {
        ListRow(
            stringResource(R.string.settings_hearing_tty),
            supporting = stringResource(
                when (state?.tty) {
                    null -> R.string.settings_hearing_reading
                    Support.Yes -> R.string.settings_hearing_tty_yes
                    Support.No -> R.string.settings_hearing_tty_no
                    Support.Unknown -> R.string.settings_hearing_tty_unknown
                },
            ),
            icon = Icons.Rounded.Hearing,
        )
        ListRow(
            stringResource(R.string.settings_hearing_rtt),
            supporting = stringResource(
                when (state?.rtt) {
                    null -> R.string.settings_hearing_reading
                    Support.Yes -> R.string.settings_hearing_rtt_yes
                    Support.No -> R.string.settings_hearing_rtt_no
                    Support.Unknown -> R.string.settings_hearing_rtt_unknown
                },
            ),
            icon = Icons.Rounded.Keyboard,
        )
        ListRow(
            stringResource(R.string.settings_hearing_call_settings),
            supporting = stringResource(R.string.settings_hearing_call_settings_supporting),
            icon = Icons.Rounded.PhoneInTalk,
            trailing = { Chevron() },
            onClick = { open(HearingScreen.CallAccessibility) },
        )
        ListRow(
            stringResource(R.string.settings_hearing_accessibility),
            supporting = stringResource(R.string.settings_hearing_accessibility_supporting),
            icon = Icons.Rounded.Accessibility,
            trailing = { Chevron() },
            onClick = { open(HearingScreen.Accessibility) },
        )
    }
}
