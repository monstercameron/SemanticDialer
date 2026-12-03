// Fused Messages + Recordings screen: one chronological list with unified search, kind filters
// (All, Voicemail, Recordings, Taken here, Screened), Jev label filters, and group multi-delete.

package dev.smartdialer.feature.records

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Voicemail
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.feature.records.common.FailedRow
import dev.smartdialer.feature.records.common.FeatureNotice
import dev.smartdialer.feature.records.common.Footnote
import dev.smartdialer.feature.records.common.Load
import dev.smartdialer.feature.records.common.LoadingRow
import dev.smartdialer.feature.records.common.ManageCustomLabelsDialog
import dev.smartdialer.feature.records.common.OnPageHidden
import dev.smartdialer.feature.records.common.PageOptions
import dev.smartdialer.feature.records.common.ReadableList
import dev.smartdialer.feature.records.common.RowFormats
import dev.smartdialer.feature.records.common.SampleLabel
import dev.smartdialer.feature.records.common.StatusLine
import dev.smartdialer.feature.records.common.SummaryLabelFilterRow
import dev.smartdialer.feature.records.common.UndoBar
import dev.smartdialer.feature.records.common.capabilityOf
import dev.smartdialer.feature.records.common.modelKey
import dev.smartdialer.feature.records.common.noticeText
import dev.smartdialer.feature.records.common.rememberPageOptions
import dev.smartdialer.feature.records.common.rememberRowFormats
import dev.smartdialer.feature.records.common.segmentGap
import dev.smartdialer.feature.records.messages.MessageDeletions
import dev.smartdialer.feature.records.messages.MessageItem
import dev.smartdialer.feature.records.messages.MessageRow
import dev.smartdialer.feature.records.messages.MessagesViewModel
import dev.smartdialer.feature.records.messages.voicemailLine
import dev.smartdialer.feature.records.notes.DiscardCall
import dev.smartdialer.feature.records.recordings.RecordedCalls
import dev.smartdialer.feature.records.recordings.RecordingRow
import dev.smartdialer.feature.records.recordings.RecordingRowItem
import dev.smartdialer.feature.records.recordings.RecordingsViewModel
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CustomLabel
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.MessageOrigin
import dev.smartdialer.model.SummaryLabel
import dev.smartdialer.ui.components.DialerTopBar
import dev.smartdialer.ui.components.FilterChipRow
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SearchField
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.LocalRepositories
import dev.smartdialer.ui.nav.LocalRoute
import dev.smartdialer.ui.nav.LocalTelecom
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page
import kotlinx.coroutines.flow.map
import java.time.Instant

internal enum class RecordKindFilter(@param:StringRes val label: Int) {
    All(R.string.records_messages_filter_all),
    Voicemail(R.string.records_messages_filter_voicemail),
    Recordings(R.string.records_filter_recordings),
    TakenHere(R.string.records_messages_filter_taken),
    Screened(R.string.records_messages_filter_screened),
}

private sealed interface UnifiedEntry {
    val key: String
    val timestamp: Instant

    data class Message(val item: MessageItem) : UnifiedEntry {
        override val key: String get() = "m:${item.message.id.value}"
        override val timestamp: Instant get() = item.message.receivedAt
    }

    data class Recording(val row: RecordingRow) : UnifiedEntry {
        override val key: String get() = "r:${row.call.value}"
        override val timestamp: Instant get() = row.startedAt
    }
}

@Composable
internal fun UnifiedRecordsPageEntry(
    initialKind: RecordKindFilter,
    navigator: Navigator,
    modifier: Modifier = Modifier,
) {
    val repositories = LocalRepositories.current
    val telecom = LocalTelecom.current
    val origin = LocalRoute.current.origin
    val voicemail = LocalVoicemail.current.takeIf { origin == DataOrigin.Real }
    val msgCapability = capabilityOf(FeatureId.TakeMessage)
    val recCapability = capabilityOf(FeatureId.Recording)
    val deletions = viewModel(key = "records/deletions/$origin") { MessageDeletions(repositories.messages) }

    val messagesModel = viewModel(key = modelKey("messages")) {
        MessagesViewModel(
            repositories.messages,
            repositories.contacts,
            telecom,
            deletions,
            msgCapability,
            origin,
            voicemail,
        )
    }
    val recordingsModel = viewModel(key = modelKey("recordings")) {
        val calls = RecordedCalls(repositories.recordings, repositories.notes, repositories.callLog)
        val tagging = repositories.settings.places.value.map { it.tagging }
        val discard = DiscardCall(repositories.notes, repositories.transcripts, repositories.recordings)
        RecordingsViewModel(calls, tagging, recCapability) { discard(it) }
    }

    UnifiedRecordsScreen(
        initialKind = initialKind,
        messagesModel = messagesModel,
        recordingsModel = recordingsModel,
        deletions = deletions,
        navigator = navigator,
        options = rememberPageOptions(navigator),
        modifier = modifier,
    )
}

@Composable
private fun UnifiedRecordsScreen(
    initialKind: RecordKindFilter,
    messagesModel: MessagesViewModel,
    recordingsModel: RecordingsViewModel,
    deletions: MessageDeletions,
    navigator: Navigator,
    options: PageOptions,
    modifier: Modifier = Modifier,
) {
    val msgState by messagesModel.state.collectAsStateWithLifecycle()
    val recState by recordingsModel.state.collectAsStateWithLifecycle()
    val msgDeleting by messagesModel.deleting.collectAsStateWithLifecycle()
    val recDeleting by recordingsModel.deleting.collectAsStateWithLifecycle()
    val deleting = msgDeleting || recDeleting
    val removal by deletions.state.collectAsStateWithLifecycle()
    val notice by messagesModel.notice.collectAsStateWithLifecycle()
    val voicemail by messagesModel.voicemailState.collectAsStateWithLifecycle()
    val summaryLabels = LocalSummaryLabels.current
    val labelsByMessage = summaryLabels?.messageLabels?.collectAsStateWithLifecycle()?.value ?: emptyMap()
    val labelsByCall = summaryLabels?.callLabels?.collectAsStateWithLifecycle()?.value ?: emptyMap()
    val customLabels = summaryLabels?.customLabels?.collectAsStateWithLifecycle()?.value ?: emptyList()
    val customByMessage = summaryLabels?.messageCustomLabels?.collectAsStateWithLifecycle()?.value ?: emptyMap()
    val customByCall = summaryLabels?.callCustomLabels?.collectAsStateWithLifecycle()?.value ?: emptyMap()

    var query by rememberSaveable { mutableStateOf("") }
    var kindFilter by rememberSaveable { mutableStateOf(initialKind) }
    var labelFilter by rememberSaveable { mutableStateOf<SummaryLabel?>(null) }
    var customLabelFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var managingLabels by rememberSaveable { mutableStateOf(false) }
    val selectedState = rememberSaveable { mutableStateOf(emptyList<String>()) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    val activeCustomFilter = customLabelFilter?.takeIf { id -> customLabels.any { it.id == id } }

    LaunchedEffect(recordingsModel, query) { recordingsModel.search(query) }
    OnPageHidden(messagesModel, messagesModel::hidden)
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { messagesModel.shown() }

    val trimmedQuery = query.trim().lowercase()
    val includeMessages = kindFilter != RecordKindFilter.Recordings
    val includeRecordings = kindFilter == RecordKindFilter.All || kindFilter == RecordKindFilter.Recordings

    val messageEntries = if (includeMessages) {
        (msgState.load as? Load.Ready)?.value.orEmpty()
            .filter { item ->
                when (kindFilter) {
                    RecordKindFilter.Voicemail -> item.message.origin == MessageOrigin.CarrierVoicemail
                    RecordKindFilter.TakenHere -> item.message.origin == MessageOrigin.TakenHere
                    RecordKindFilter.Screened -> item.message.origin == MessageOrigin.Screened
                    else -> true
                }
            }
            .filter { item ->
                when {
                    labelFilter != null -> labelFilter in labelsByMessage[item.message.id].orEmpty()
                    activeCustomFilter != null -> activeCustomFilter in customByMessage[item.message.id].orEmpty()
                    else -> true
                }
            }
            .filter { item ->
                if (trimmedQuery.isEmpty()) {
                    true
                } else {
                    val nameMatch = item.who.name?.lowercase()?.contains(trimmedQuery) == true
                    val numberMatch = item.who.number?.raw?.lowercase()?.contains(trimmedQuery) == true
                    val textMatch = item.message.transcript?.lowercase()?.contains(trimmedQuery) == true
                    nameMatch || numberMatch || textMatch
                }
            }
            .map(UnifiedEntry::Message)
    } else {
        emptyList()
    }

    val recordingEntries = if (includeRecordings) {
        (recState.load as? Load.Ready)?.value.orEmpty()
            .filter { row ->
                when {
                    labelFilter != null -> labelFilter in labelsByCall[row.call].orEmpty()
                    activeCustomFilter != null -> activeCustomFilter in customByCall[row.call].orEmpty()
                    else -> true
                }
            }
            .map(UnifiedEntry::Recording)
    } else {
        emptyList()
    }

    val loading = (includeMessages && msgState.load == Load.Loading) &&
        (includeRecordings && recState.load == Load.Loading)
    val failed = (includeMessages && msgState.load == Load.Failed) &&
        (!includeRecordings || recState.load == Load.Failed)
    val combined = (messageEntries + recordingEntries).sortedByDescending { it.timestamp }
    val visibleKeys = combined.map { it.key }.toSet()
    val activeSelected = selectedState.value.filter { it in visibleKeys }
    val selecting = activeSelected.isNotEmpty()

    // Always read live selectedState.value so un-recomposed rows never overwrite other selections.
    fun toggleSelect(entryKey: String) {
        val current = selectedState.value
        selectedState.value = if (entryKey in current) current - entryKey else current + entryKey
    }

    Column(modifier.fillMaxSize()) {
        if (selecting) {
            DialerTopBar(
                pluralStringResource(R.plurals.records_messages_selected_count, activeSelected.size, activeSelected.size),
                onBack = { selectedState.value = emptyList() },
            ) {
                if (combined.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            selectedState.value = if (activeSelected.size == combined.size) {
                                emptyList()
                            } else {
                                combined.map { it.key }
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
            DialerTopBar(stringResource(R.string.records_unified_title), large = true) {
                IconButton(onClick = { navigator.open(Destination.Plain(Page.RecordingSettings)) }) {
                    Icon(
                        Icons.Rounded.Mic,
                        contentDescription = stringResource(R.string.records_recordings_settings_description),
                    )
                }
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
            item(key = "controls") {
                SampleLabel(options)
                SearchField(
                    query,
                    { query = it },
                    stringResource(R.string.records_unified_search),
                    Modifier.fillMaxWidth().padding(bottom = 8.dp),
                )
                FilterChipRow(
                    RecordKindFilter.entries.map { stringResource(it.label) },
                    kindFilter.ordinal,
                    { kindFilter = RecordKindFilter.entries[it] },
                    Modifier.padding(bottom = if (summaryLabels != null) 8.dp else 12.dp),
                )
                if (summaryLabels != null) {
                    SummaryLabelFilterRow(
                        selected = labelFilter,
                        onSelect = { labelFilter = it },
                        modifier = Modifier.padding(bottom = 12.dp),
                        customLabels = customLabels,
                        selectedCustomId = activeCustomFilter,
                        onSelectCustom = { customLabelFilter = it },
                        onManageLabels = { managingLabels = true },
                    )
                }
            }

            if (kindFilter == RecordKindFilter.Recordings && recState.capability != CapabilityState.Available) {
                item(key = "rec_capability") {
                    FeatureNotice(FeatureId.Recording, recState.capability, Page.Recordings, navigator, options)
                }
            } else if (kindFilter != RecordKindFilter.Recordings &&
                kindFilter != RecordKindFilter.All &&
                msgState.capability != CapabilityState.Available
            ) {
                item(key = "msg_capability") {
                    FeatureNotice(FeatureId.TakeMessage, msgState.capability, Page.Messages, navigator, options)
                }
            }

            unifiedItems(
                loading = loading,
                failed = failed,
                items = combined,
                searching = trimmedQuery.isNotEmpty() || labelFilter != null || activeCustomFilter != null,
                query = recState.query,
                formats = formats,
                labelsByMessage = labelsByMessage,
                labelsByCall = labelsByCall,
                customLabels = customLabels,
                customByMessage = customByMessage,
                customByCall = customByCall,
                selecting = selecting,
                selected = activeSelected.toSet(),
                onToggleSelect = ::toggleSelect,
                onRetry = {
                    messagesModel.retry()
                    recordingsModel.retry()
                },
                navigator = navigator,
            )

            if ((includeMessages && msgState.hasMore) || (includeRecordings && recState.hasMore)) {
                item(key = "more") {
                    TextButton(
                        onClick = {
                            if (includeMessages && msgState.hasMore) messagesModel.showMore()
                            if (includeRecordings && recState.hasMore) recordingsModel.showMore()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.records_show_more))
                    }
                }
            }

            if (includeMessages) {
                item(key = "voicemail") {
                    SegmentedGroup(title = stringResource(R.string.records_voicemail_section)) {
                        ListRow(
                            stringResource(R.string.records_voicemail_call),
                            supporting = stringResource(voicemailLine(voicemail)),
                            icon = Icons.Rounded.Voicemail,
                            onClick = messagesModel::callVoicemail,
                        )
                    }
                    notice?.let { StatusLine(noticeText(it)) }
                }
            }
            item(key = "footnote") { Footnote(stringResource(R.string.records_recordings_footnote)) }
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
                        R.plurals.records_unified_delete_selected_title,
                        activeSelected.size,
                        activeSelected.size,
                    ),
                )
            },
            text = { Text(stringResource(R.string.records_unified_delete_selected_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val messageIds = activeSelected
                            .filter { it.startsWith("m:") }
                            .map { MessageId(it.removePrefix("m:")) }
                            .toSet()
                        val callIds = activeSelected
                            .filter { it.startsWith("r:") }
                            .map { CallId(it.removePrefix("r:")) }
                            .toSet()
                        confirmDelete = false
                        selectedState.value = emptyList()
                        if (messageIds.isNotEmpty()) messagesModel.deleteSelected(messageIds)
                        if (callIds.isNotEmpty()) recordingsModel.deleteSelected(callIds)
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

    if (managingLabels && summaryLabels != null) {
        ManageCustomLabelsDialog(
            customLabels = customLabels,
            onAdd = summaryLabels::addCustomLabel,
            onRemove = summaryLabels::removeCustomLabel,
            onDismiss = { managingLabels = false },
        )
    }
}

private fun LazyListScope.unifiedItems(
    loading: Boolean,
    failed: Boolean,
    items: List<UnifiedEntry>,
    searching: Boolean,
    query: String,
    formats: RowFormats,
    labelsByMessage: Map<MessageId, Set<SummaryLabel>>,
    labelsByCall: Map<CallId, Set<SummaryLabel>>,
    customLabels: List<CustomLabel>,
    customByMessage: Map<MessageId, Set<String>>,
    customByCall: Map<CallId, Set<String>>,
    selecting: Boolean,
    selected: Set<String>,
    onToggleSelect: (String) -> Unit,
    onRetry: () -> Unit,
    navigator: Navigator,
) {
    when {
        loading -> item(key = "loading") { LoadingRow() }
        failed -> item(key = "failed") { FailedRow(onRetry) }
        items.isEmpty() -> item(key = "empty") {
            SegmentedGroup {
                ListRow(
                    stringResource(
                        if (searching) R.string.records_recordings_no_match else R.string.records_messages_empty,
                    ),
                    icon = if (searching) Icons.Rounded.SearchOff else Icons.Rounded.Inbox,
                )
            }
        }
        else -> itemsIndexed(items, key = { _, entry -> entry.key }) { index, entry ->
            val isSelected = entry.key in selected
            when (entry) {
                is UnifiedEntry.Message -> MessageRow(
                    item = entry.item,
                    index = index,
                    count = items.size,
                    formats = formats,
                    modifier = Modifier.segmentGap(index, items.size),
                    labels = labelsByMessage[entry.item.message.id].orEmpty(),
                    customLabels = customLabels,
                    customLabelIds = customByMessage[entry.item.message.id].orEmpty(),
                    selecting = selecting,
                    selected = isSelected,
                    onLongClick = { onToggleSelect(entry.key) },
                ) {
                    if (selecting) {
                        onToggleSelect(entry.key)
                    } else {
                        navigator.open(Destination.Message(entry.item.message.id))
                    }
                }

                is UnifiedEntry.Recording -> RecordingRowItem(
                    row = entry.row,
                    query = query,
                    index = index,
                    count = items.size,
                    formats = formats,
                    modifier = Modifier.segmentGap(index, items.size),
                    selecting = selecting,
                    selected = isSelected,
                    labels = labelsByCall[entry.row.call].orEmpty(),
                    customLabels = customLabels,
                    customLabelIds = customByCall[entry.row.call].orEmpty(),
                    showKindTag = true,
                    onLongClick = { onToggleSelect(entry.key) },
                ) {
                    if (selecting) {
                        onToggleSelect(entry.key)
                    } else {
                        navigator.open(Destination.CallNotes(entry.row.call))
                    }
                }
            }
        }
    }
}
