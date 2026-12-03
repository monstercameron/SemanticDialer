package dev.smartdialer.feature.records.recordings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.feature.records.LocalSummaryLabels
import dev.smartdialer.feature.records.R
import dev.smartdialer.model.CallId
import dev.smartdialer.model.SummaryLabel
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
import dev.smartdialer.feature.records.common.SummaryLabelFilterRow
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
    val deleting by viewModel.deleting.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    val summaryLabels = LocalSummaryLabels.current
    val labelsByCall = summaryLabels?.callLabels?.collectAsStateWithLifecycle()?.value ?: emptyMap()
    var labelFilter by rememberSaveable { mutableStateOf<SummaryLabel?>(null) }
    val selectedState = rememberSaveable { mutableStateOf(emptyList<String>()) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(viewModel, query) { viewModel.search(query) }
    val allRows = (state.load as? Load.Ready)?.value
    val rows = if (labelFilter == null) {
        allRows
    } else {
        allRows?.filter { labelFilter in labelsByCall[it.call].orEmpty() }
    }
    val visibleIds = rows?.map { it.call.value }?.toSet()
    val activeSelected = if (visibleIds == null) selectedState.value else selectedState.value.filter { it in visibleIds }
    val selecting = activeSelected.isNotEmpty()
    // A screen reader hears how many calls a search found.
    val found = when {
        state.query.isEmpty() || rows == null -> ""
        rows.isEmpty() -> stringResource(R.string.records_recordings_no_match)
        else -> countText(CountOf.Calls, rows.size)
    }

    // Always read live selectedState.value so un-recomposed rows never overwrite other rows' selections.
    fun toggleSelect(callId: String) {
        val current = selectedState.value
        selectedState.value = if (callId in current) current - callId else current + callId
    }

    Column(modifier.fillMaxSize()) {
        if (selecting) {
            DialerTopBar(
                pluralStringResource(R.plurals.records_recordings_selected_count, activeSelected.size, activeSelected.size),
                onBack = { selectedState.value = emptyList() },
            ) {
                if (rows != null && rows.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            selectedState.value = if (activeSelected.size == rows.size) {
                                emptyList()
                            } else {
                                rows.map { it.call.value }
                            }
                        },
                    ) {
                        Icon(
                            Icons.Rounded.SelectAll,
                            contentDescription = stringResource(R.string.records_recordings_select_all),
                        )
                    }
                }
                IconButton(
                    onClick = { confirmDelete = true },
                    enabled = !deleting,
                ) {
                    Icon(
                        Icons.Rounded.Delete,
                        contentDescription = stringResource(R.string.records_message_delete_description),
                    )
                }
            }
        } else {
            DialerTopBar(stringResource(R.string.records_recordings_title), large = true) {
                IconButton(onClick = { navigator.open(Destination.Plain(Page.RecordingSettings)) }) {
                    Icon(
                        Icons.Rounded.Settings,
                        contentDescription = stringResource(R.string.records_recordings_settings_description),
                    )
                }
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
                    Modifier.fillMaxWidth().padding(bottom = if (summaryLabels != null) 8.dp else 12.dp),
                )
                if (summaryLabels != null) {
                    SummaryLabelFilterRow(
                        selected = labelFilter,
                        onSelect = { labelFilter = it },
                        modifier = Modifier.padding(bottom = 12.dp),
                    )
                }
            }
            if (state.capability != CapabilityState.Available) {
                item(key = "capability") {
                    FeatureNotice(FeatureId.Recording, state.capability, Page.Recordings, navigator, options)
                }
            }
            results(
                state = state,
                viewModel = viewModel,
                navigator = navigator,
                formats = formats,
                selecting = selecting,
                selected = activeSelected.toSet(),
                labelsByCall = labelsByCall,
                labelFilter = labelFilter,
                onToggleSelect = ::toggleSelect,
            )
            item(key = "footnote") { Footnote(stringResource(R.string.records_recordings_footnote)) }
        }
    }

    if (confirmDelete && activeSelected.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = {
                Text(
                    pluralStringResource(
                        R.plurals.records_recordings_delete_selected_title,
                        activeSelected.size,
                        activeSelected.size,
                    ),
                )
            },
            text = { Text(stringResource(R.string.records_recordings_delete_selected_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val toDelete = activeSelected.map(::CallId).toSet()
                        confirmDelete = false
                        selectedState.value = emptyList()
                        viewModel.deleteSelected(toDelete)
                    },
                ) {
                    Text(stringResource(R.string.records_message_delete_description))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(stringResource(R.string.records_voicemail_delete_keep))
                }
            },
        )
    }
}

private fun LazyListScope.results(
    state: RecordingsState,
    viewModel: RecordingsViewModel,
    navigator: Navigator,
    formats: RowFormats,
    selecting: Boolean,
    selected: Set<String>,
    labelsByCall: Map<CallId, Set<SummaryLabel>>,
    labelFilter: SummaryLabel?,
    onToggleSelect: (String) -> Unit,
) {
    when (val load = state.load) {
        Load.Loading -> item(key = "loading") { LoadingRow() }

        Load.Failed -> item(key = "failed") { FailedRow(viewModel::retry) }

        is Load.Ready -> {
            val rows = if (labelFilter == null) {
                load.value
            } else {
                load.value.filter { labelFilter in labelsByCall[it.call].orEmpty() }
            }
            val searching = state.query.isNotEmpty() || labelFilter != null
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
                val isSelected = row.call.value in selected
                RecordingRowItem(
                    row = row,
                    query = state.query,
                    index = index,
                    count = rows.size,
                    formats = formats,
                    modifier = Modifier.segmentGap(index, rows.size),
                    selecting = selecting,
                    selected = isSelected,
                    labels = labelsByCall[row.call].orEmpty(),
                    onLongClick = { onToggleSelect(row.call.value) },
                ) {
                    if (selecting) {
                        onToggleSelect(row.call.value)
                    } else {
                        navigator.open(Destination.CallNotes(row.call))
                    }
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
