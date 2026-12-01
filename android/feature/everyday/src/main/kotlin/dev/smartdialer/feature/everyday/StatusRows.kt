// The states of a page's data: paused, loading, failed. Empty lists are worded by each page.

package dev.smartdialer.feature.everyday

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.ui.a11y.announceChanges
import dev.smartdialer.ui.components.CapabilityNotice
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.OrdinaryAction
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.LocalFix
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.R as UiR

/** The first check of a feature has not answered yet, so there is nothing to say about it. */
internal val CapabilityState.unchecked: Boolean
    get() = this is CapabilityState.Paused && reason == PauseReason.Unknown

/** Whether a page has something to say about [this] state of what it needs. */
internal val CapabilityState.needsNotice: Boolean
    get() = this != CapabilityState.Available && !unchecked

/**
 * Says why [feature] cannot be used and what puts it right. For a feature that is not enabled it
 * offers the sample preview of [sample].
 */
@Composable
internal fun AccessNotice(
    feature: FeatureId,
    state: CapabilityState,
    navigator: Navigator,
    sample: Destination,
    modifier: Modifier = Modifier,
) {
    if (!state.needsNotice) return
    CapabilityNotice(
        feature = feature,
        state = state,
        onFix = LocalFix.current,
        modifier = modifier.padding(bottom = 16.dp),
        ordinaryAction = if (state == CapabilityState.NotEnabled) {
            OrdinaryAction(UiR.string.ui_action_see_sample) { navigator.openSample(sample) }
        } else {
            null
        },
    )
}

/** A row on its own saying there is nothing, or not yet. */
@Composable
internal fun MessageRow(message: String, modifier: Modifier = Modifier) {
    SegmentedGroup(modifier) { ListRow(message, Modifier.announceChanges()) }
}

@Composable
internal fun LoadingRow(modifier: Modifier = Modifier) {
    MessageRow(stringResource(R.string.everyday_loading), modifier)
}

/** A read that failed, with a way to try again. */
@Composable
internal fun FailedRow(onRetry: () -> Unit, modifier: Modifier = Modifier) {
    SegmentedGroup(modifier) {
        ListRow(
            title = stringResource(R.string.everyday_load_failed),
            modifier = Modifier.announceChanges(),
            supporting = stringResource(R.string.everyday_try_again),
            icon = Icons.Rounded.ErrorOutline,
            onClick = onRetry,
        )
    }
}
