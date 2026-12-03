package dev.smartdialer.feature.records.messages

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Voicemail
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.feature.records.LocalSummaryLabels
import dev.smartdialer.feature.records.R
import dev.smartdialer.feature.records.common.FailedRow
import dev.smartdialer.feature.records.common.FeatureNotice
import dev.smartdialer.feature.records.common.Load
import dev.smartdialer.feature.records.common.LoadingRow
import dev.smartdialer.feature.records.common.OnPageHidden
import dev.smartdialer.feature.records.common.PageOptions
import dev.smartdialer.feature.records.common.ReadableList
import dev.smartdialer.feature.records.common.RecordsTabs
import dev.smartdialer.feature.records.common.RowFormats
import dev.smartdialer.feature.records.common.SampleLabel
import dev.smartdialer.feature.records.common.StatusLine
import dev.smartdialer.feature.records.common.SummaryLabelFilterRow
import dev.smartdialer.feature.records.common.UndoBar
import dev.smartdialer.feature.records.common.noticeText
import dev.smartdialer.feature.records.common.rememberRowFormats
import dev.smartdialer.feature.records.common.segmentGap
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.SummaryLabel
import dev.smartdialer.ui.components.DialerTopBar
import dev.smartdialer.ui.components.FilterChipRow
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

@Composable
internal fun MessagesScreen(
    viewModel: MessagesViewModel,
    deletions: MessageDeletions,
    navigator: Navigator,
    options: PageOptions,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val deleting by viewModel.deleting.collectAsStateWithLifecycle()
    val removal by deletions.state.collectAsStateWithLifecycle()
    val notice by viewModel.notice.collectAsStateWithLifecycle()
    OnPageHidden(viewModel, viewModel::hidden)
    val voicemail by viewModel.voicemailState.collectAsStateWithLifecycle()
    val summaryLabels = LocalSummaryLabels.current
    val labelsByMessage = summaryLabels?.messageLabels?.collectAsStateWithLifecycle()?.value ?: emptyMap()
    var labelFilter by rememberSaveable { mutableStateOf<SummaryLabel?>(null) }
    val selectedState = rememberSaveable { mutableStateOf(emptyList<String>()) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.shown() }

    val allItems = (state.load as? Load.Ready)?.value
    val visibleItems = if (labelFilter == null) {
        allItems
    } else {
        allItems?.filter { labelFilter in labelsByMessage[it.message.id].orEmpty() }
    }
    val visibleIds = visibleItems?.map { it.message.id.value }?.toSet()
    val activeSelected = if (visibleIds == null) selectedState.value else selectedState.value.filter { it in visibleIds }
    val selecting = activeSelected.isNotEmpty()

    // Always read live selectedState.value so un-recomposed rows never overwrite other selections.
    fun toggleSelect(messageId: String) {
        val current = selectedState.value
        selectedState.value = if (messageId in current) current - messageId else current + messageId
    }

    Column(modifier.fillMaxSize()) {
        if (selecting) {
            DialerTopBar(
                pluralStringResource(R.plurals.records_messages_selected_count, activeSelected.size, activeSelected.size),
                onBack = { selectedState.value = emptyList() },
            ) {
                if (visibleItems != null && visibleItems.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            selectedState.value = if (activeSelected.size == visibleItems.size) {
                                emptyList()
                            } else {
                                visibleItems.map { it.message.id.value }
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
            DialerTopBar(stringResource(R.string.records_messages_title), large = true) {
                IconButton(onClick = { navigator.open(Destination.Plain(Page.TakeMessage)) }) {
                    Icon(
                        Icons.Rounded.Settings,
                        contentDescription = stringResource(R.string.records_messages_greetings_description),
                    )
                }
            }
        }
        val formats = rememberRowFormats()
        ReadableList(Modifier.weight(1f)) {
            item(key = "tabs") { RecordsTabs(Page.Messages, navigator) }
            item(key = "filters") {
                SampleLabel(options)
                FilterChipRow(
                    MessageChoice.entries.map { stringResource(it.label) },
                    state.choice.ordinal,
                    { viewModel.choose(MessageChoice.entries[it]) },
                    Modifier.padding(bottom = if (summaryLabels != null) 8.dp else 12.dp),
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
                    FeatureNotice(FeatureId.TakeMessage, state.capability, Page.Messages, navigator, options)
                }
            }
            messageItems(
                state = state,
                viewModel = viewModel,
                navigator = navigator,
                formats = formats,
                labelsByMessage = labelsByMessage,
                labelFilter = labelFilter,
                selecting = selecting,
                selected = activeSelected.toSet(),
                onToggleSelect = ::toggleSelect,
            )
            item(key = "voicemail") {
                SegmentedGroup(title = stringResource(R.string.records_voicemail_section)) {
                    ListRow(
                        stringResource(R.string.records_voicemail_call),
                        supporting = stringResource(voicemailLine(voicemail)),
                        icon = Icons.Rounded.Voicemail,
                        onClick = viewModel::callVoicemail,
                    )
                }
                notice?.let { StatusLine(noticeText(it)) }
            }
        }
        if (removal.failed) {
            StatusLine(stringResource(R.string.records_messages_delete_failed), Modifier.padding(8.dp))
        }
        if (removal.undoable != null) {
            UndoBar(stringResource(R.string.records_messages_deleted), deletions::undo, Modifier.fillMaxWidth())
        }
    }

    if (confirmDelete && activeSelected.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = {
                Text(
                    pluralStringResource(
                        R.plurals.records_messages_delete_selected_title,
                        activeSelected.size,
                        activeSelected.size,
                    ),
                )
            },
            text = { Text(stringResource(R.string.records_messages_delete_selected_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val toDelete = activeSelected.map(::MessageId).toSet()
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

private fun LazyListScope.messageItems(
    state: MessagesState,
    viewModel: MessagesViewModel,
    navigator: Navigator,
    formats: RowFormats,
    labelsByMessage: Map<MessageId, Set<SummaryLabel>>,
    labelFilter: SummaryLabel?,
    selecting: Boolean,
    selected: Set<String>,
    onToggleSelect: (String) -> Unit,
) {
    when (val load = state.load) {
        Load.Loading -> item(key = "loading") { LoadingRow() }

        Load.Failed -> item(key = "failed") { FailedRow(viewModel::retry) }

        is Load.Ready -> {
            val items = if (labelFilter == null) {
                load.value
            } else {
                load.value.filter { labelFilter in labelsByMessage[it.message.id].orEmpty() }
            }
            // A feature that is switched off has no list to call empty.
            if (items.isEmpty() && state.capability != CapabilityState.NotEnabled) {
                item(key = "empty") {
                    SegmentedGroup {
                        ListRow(stringResource(R.string.records_messages_empty), icon = Icons.Rounded.Inbox)
                    }
                }
            }
            itemsIndexed(items, key = { _, item -> "message-" + item.message.id.value }) { index, item ->
                val isSelected = item.message.id.value in selected
                MessageRow(
                    item,
                    index,
                    items.size,
                    formats,
                    Modifier.segmentGap(index, items.size),
                    labels = labelsByMessage[item.message.id].orEmpty(),
                    selecting = selecting,
                    selected = isSelected,
                    onLongClick = { onToggleSelect(item.message.id.value) },
                ) {
                    if (selecting) {
                        onToggleSelect(item.message.id.value)
                    } else {
                        navigator.open(Destination.Message(item.message.id))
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
