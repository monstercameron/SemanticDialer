package dev.smartdialer.feature.records.common

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.capability.Fix
import dev.smartdialer.feature.records.R
import dev.smartdialer.ui.components.CapabilityNotice
import dev.smartdialer.ui.components.OrdinaryAction
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page
import dev.smartdialer.ui.R as UiR

/** What every records page is told about the way it is shown. */
@Immutable
internal data class PageOptions(
    /** The page shows invented data. */
    val sample: Boolean = false,
    /** A sample page opened from the user's own data, which must say what it is. */
    val preview: Boolean = false,
    val onFix: (Fix) -> Unit = {},
)

/** The two tabs inside Messages: the messages themselves and the recordings. */
@Composable
internal fun RecordsTabs(current: Page, navigator: Navigator, modifier: Modifier = Modifier) {
    val selected = if (current == Page.Recordings) 1 else 0
    PrimaryTabRow(selectedTabIndex = selected, modifier = modifier.padding(bottom = 12.dp)) {
        Tab(
            selected = selected == 0,
            onClick = {
                if (selected != 0) {
                    val entries = navigator.entries
                    if (entries.getOrNull(entries.lastIndex - 1) == Page.Messages) {
                        navigator.back()
                    } else {
                        navigator.switchTab(Destination.Plain(Page.Messages))
                    }
                }
            },
            text = { Text(stringResource(R.string.records_tab_messages)) },
        )
        Tab(
            selected = selected == 1,
            onClick = { if (selected != 1) navigator.open(Destination.Plain(Page.Recordings)) },
            text = { Text(stringResource(R.string.records_tab_recordings)) },
        )
    }
}

/**
 * Why [feature] cannot be used, with its fix. A feature that is not enabled offers the sample
 * preview of [page] instead.
 */
@Composable
internal fun FeatureNotice(
    feature: FeatureId,
    state: CapabilityState,
    page: Page,
    navigator: Navigator,
    options: PageOptions,
    modifier: Modifier = Modifier,
) {
    CapabilityNotice(
        feature = feature,
        state = state,
        onFix = options.onFix,
        modifier = modifier.padding(bottom = 16.dp),
        ordinaryAction = if (state == CapabilityState.NotEnabled) {
            OrdinaryAction(UiR.string.ui_action_see_sample) { navigator.openSample(Destination.of(page)) }
        } else {
            null
        },
    )
}

/** The label of a sample preview. */
@Composable
internal fun SampleLabel(options: PageOptions) {
    if (options.preview) Footnote(stringResource(R.string.records_sample_label))
}
