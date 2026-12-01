package dev.smartdialer.feature.records.recordings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.feature.records.R
import dev.smartdialer.feature.records.common.FailedRow
import dev.smartdialer.feature.records.common.FeatureNotice
import dev.smartdialer.feature.records.common.Footnote
import dev.smartdialer.feature.records.common.Load
import dev.smartdialer.feature.records.common.LoadingRow
import dev.smartdialer.feature.records.common.PageOptions
import dev.smartdialer.feature.records.common.ReadableList
import dev.smartdialer.feature.records.common.RecordsTabs
import dev.smartdialer.feature.records.common.RowFormats
import dev.smartdialer.feature.records.common.SampleLabel
import dev.smartdialer.feature.records.common.rememberRowFormats
import dev.smartdialer.feature.records.common.segmentGap
import dev.smartdialer.ui.a11y.Announcement
import dev.smartdialer.ui.components.DialerTopBar
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SearchField
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.format.CountOf
import dev.smartdialer.ui.format.countText
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

@Composable
internal fun RecordingsScreen(
    viewModel: RecordingsViewModel,
    navigator: Navigator,
    options: PageOptions,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(viewModel, query) { viewModel.search(query) }
    val rows = (state.load as? Load.Ready)?.value
    // A screen reader hears how many calls a search found.
    val found = when {
        state.query.isEmpty() || rows == null -> ""
        rows.isEmpty() -> stringResource(R.string.records_recordings_no_match)
        else -> countText(CountOf.Calls, rows.size)
    }

    Column(modifier.fillMaxSize()) {
        DialerTopBar(stringResource(R.string.records_recordings_title), large = true) {
            IconButton(onClick = { navigator.open(Destination.Plain(Page.RecordingSettings)) }) {
                Icon(
                    Icons.Rounded.Settings,
                    contentDescription = stringResource(R.string.records_recordings_settings_description),
                )
            }
        }
        Announcement(found)
        val formats = rememberRowFormats()
        ReadableList(Modifier.weight(1f)) {
            item(key = "tabs") { RecordsTabs(Page.Recordings, navigator) }
            item(key = "search") {
                SampleLabel(options)
                SearchField(
                    query,
                    { query = it },
                    stringResource(R.string.records_recordings_search),
                    Modifier.fillMaxWidth().padding(bottom = 12.dp),
                )
            }
            if (state.capability != CapabilityState.Available) {
                item(key = "capability") {
                    FeatureNotice(FeatureId.Recording, state.capability, Page.Recordings, navigator, options)
                }
            }
            results(state, viewModel, navigator, formats)
            item(key = "footnote") { Footnote(stringResource(R.string.records_recordings_footnote)) }
        }
    }
}

private fun LazyListScope.results(
    state: RecordingsState,
    viewModel: RecordingsViewModel,
    navigator: Navigator,
    formats: RowFormats,
) {
    when (val load = state.load) {
        Load.Loading -> item(key = "loading") { LoadingRow() }

        Load.Failed -> item(key = "failed") { FailedRow(viewModel::retry) }

        is Load.Ready -> {
            val rows = load.value
            val searching = state.query.isNotEmpty()
            // A feature that is switched off has no list to call empty, though a search can be.
            if (rows.isEmpty() && (searching || state.capability != CapabilityState.NotEnabled)) {
                item(key = "empty") {
                    SegmentedGroup {
                        ListRow(
                            stringResource(
                                if (searching) {
                                    R.string.records_recordings_no_match
                                } else {
                                    R.string.records_recordings_empty
                                },
                            ),
                            icon = if (searching) Icons.Rounded.SearchOff else Icons.Rounded.Inbox,
                        )
                    }
                }
            }
            itemsIndexed(rows, key = { _, row -> "call-" + row.call.value }) { index, row ->
                RecordingRowItem(row, state.query, index, rows.size, formats, Modifier.segmentGap(index, rows.size)) {
                    navigator.open(Destination.CallNotes(row.call))
                }
            }
            if (state.hasMore) {
                item(key = "more") {
                    TextButton(onClick = viewModel::showMore, Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.records_show_more))
                    }
                }
            }
        }
    }
}
