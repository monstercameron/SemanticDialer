package dev.smartdialer.feature.records.messages

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.smartdialer.domain.voicemail.VoicemailSummaryState
import dev.smartdialer.domain.voicemail.VoicemailTranscription
import dev.smartdialer.feature.records.LocalSummaryLabels
import dev.smartdialer.feature.records.R
import dev.smartdialer.feature.records.common.Footnote
import dev.smartdialer.feature.records.common.Notice
import dev.smartdialer.feature.records.common.SectionTitle
import dev.smartdialer.feature.records.common.StatusLine
import dev.smartdialer.feature.records.common.ManageCustomLabelsDialog
import dev.smartdialer.feature.records.common.SummaryLabelEditorDialog
import dev.smartdialer.feature.records.common.SummaryLabelPills
import dev.smartdialer.feature.records.common.label
import dev.smartdialer.feature.records.common.noticeText
import dev.smartdialer.feature.records.common.rememberNow
import dev.smartdialer.feature.records.player.PlayerCard
import dev.smartdialer.feature.records.player.ProblemLine
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.VoiceMessage
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.Avatar
import dev.smartdialer.ui.components.Banner
import dev.smartdialer.ui.format.rememberCallTimeFormat
import dev.smartdialer.ui.format.rememberPhoneNumberFormat
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

@Composable
internal fun MessageDetail(shown: Shown.One, viewModel: MessageViewModel, notice: Notice?, navigator: Navigator) {
    val message = shown.item.message
    val who = shown.item.who
    val summaryLabels = LocalSummaryLabels.current
    val labels = summaryLabels?.messageLabels?.collectAsStateWithLifecycle()?.value?.get(message.id).orEmpty()
    val customLabels = summaryLabels?.customLabels?.collectAsStateWithLifecycle()?.value.orEmpty()
    val customIds = summaryLabels?.messageCustomLabels?.collectAsStateWithLifecycle()?.value?.get(message.id).orEmpty()
    var editingLabels by remember(message.id) { mutableStateOf(false) }
    var managingLabels by remember(message.id) { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth()) {
        Sender(shown.item)
        if (summaryLabels != null) {
            SummaryLabelPills(
                labels = labels,
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                customLabels = customLabels,
                customLabelIds = customIds,
                onEdit = { editingLabels = true },
            )
        }
        if (shown.hasAudio) {
            MessagePlayer(viewModel)
        } else {
            Footnote(stringResource(R.string.records_message_no_audio), Modifier.padding(bottom = 8.dp))
        }
        val transcript = message.transcript?.trim()
            ?.takeIf { it.isNotEmpty() && !it.equals("Transcript not available", ignoreCase = true) }
        if (viewModel.canSummarize && transcript != null) {
            MessageSummarySection(viewModel, message.id, who.label(rememberPhoneNumberFormat()))
        }
        SectionTitle(stringResource(R.string.records_message_transcript))
        Surface(
            Modifier.fillMaxWidth().padding(bottom = 16.dp),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceBright,
        ) {
            val transcript = message.transcript?.takeIf { it.isNotBlank() }
            // Selecting the words offers the system's copy and share.
            SelectionContainer {
                Text(
                    transcript ?: stringResource(R.string.records_message_no_transcript),
                    Modifier.padding(20.dp),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
        if (shown.voicemail && viewModel.canTranscribeVoicemail) VoicemailTextStatus(viewModel, message)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // A hidden number cannot be called or written to.
            ActionButton(
                stringResource(R.string.records_message_call_back),
                onClick = {
                    viewModel.callBack { navigator.open(Destination.DuringCall(Page.InCall, who.person)) }
                },
                modifier = Modifier.weight(1.3f),
                icon = Icons.Rounded.Call,
                style = ActionStyle.Filled,
                size = ActionSize.Medium,
                enabled = who.number != null,
            )
            ActionButton(
                stringResource(R.string.records_message_text),
                onClick = viewModel::text,
                modifier = Modifier.weight(1f),
                icon = Icons.AutoMirrored.Rounded.Chat,
                size = ActionSize.Medium,
                enabled = who.number != null,
            )
            ActionButton(
                stringResource(R.string.records_message_block),
                onClick = { navigator.open(Destination.Plain(Page.Blocking)) },
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.Block,
                size = ActionSize.Medium,
            )
        }
        notice?.let { StatusLine(noticeText(it), Modifier.fillMaxWidth().padding(top = 8.dp)) }
    }
    if (editingLabels && summaryLabels != null) {
        SummaryLabelEditorDialog(
            current = labels,
            currentCustomIds = customIds,
            customLabels = customLabels,
            onSave = { builtIn, custom ->
                summaryLabels.setMessageLabels(message.id, builtIn, custom)
                editingLabels = false
            },
            onManageCustomLabels = {
                editingLabels = false
                managingLabels = true
            },
            onDismiss = { editingLabels = false },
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

/** On-device summary and actionable to-dos / calendar reminders extracted from a voicemail transcript. */
@Composable
private fun MessageSummarySection(viewModel: MessageViewModel, messageId: MessageId, senderName: String) {
    val flow = remember(viewModel, messageId) { viewModel.summary(messageId) }
    val state by flow.collectAsStateWithLifecycle(initialValue = VoicemailSummaryState.Idle)
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        when (val current = state) {
            VoicemailSummaryState.Idle -> ActionButton(
                stringResource(R.string.records_message_summarize_action),
                onClick = viewModel::summarizeNow,
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Rounded.AutoAwesome,
                size = ActionSize.Medium,
            )

            VoicemailSummaryState.WaitingForPower -> {
                Banner(
                    stringResource(R.string.records_message_waiting_for_power),
                    Icons.Rounded.BatteryChargingFull,
                    Modifier.fillMaxWidth(),
                )
                ActionButton(
                    stringResource(R.string.records_message_summarize_now),
                    onClick = viewModel::summarizeNow,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    icon = Icons.Rounded.AutoAwesome,
                    size = ActionSize.Medium,
                )
            }

            VoicemailSummaryState.Queued -> Banner(
                stringResource(R.string.records_message_summary_queued),
                Icons.Rounded.HourglassTop,
                Modifier.fillMaxWidth(),
            )

            VoicemailSummaryState.Working -> Surface(
                Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = colors.surfaceBright,
            ) {
                Row(
                    Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.5.dp)
                    Text(
                        stringResource(R.string.records_message_summarizing),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                }
            }

            VoicemailSummaryState.Failed -> {
                StatusLine(stringResource(R.string.records_message_summary_failed), Modifier.fillMaxWidth())
                ActionButton(
                    stringResource(R.string.records_message_summarize_now),
                    onClick = viewModel::summarizeNow,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    icon = Icons.Rounded.AutoAwesome,
                    size = ActionSize.Medium,
                )
            }

            is VoicemailSummaryState.Ready -> {
                if (current.points.isNotEmpty()) {
                    SectionTitle(stringResource(R.string.records_summary_title))
                    Surface(
                        Modifier.fillMaxWidth().padding(bottom = 12.dp),
                        shape = MaterialTheme.shapes.large,
                        color = colors.surfaceBright,
                    ) {
                        Column(
                            Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            current.points.forEach { point ->
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(
                                        "•",
                                        Modifier.clearAndSetSemantics {},
                                        color = colors.primary,
                                        style = MaterialTheme.typography.bodyLarge,
                                    )
                                    Text(point, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                                }
                            }
                        }
                    }
                }
                if (current.todos.isNotEmpty()) {
                    SectionTitle(stringResource(R.string.records_message_todos_title))
                    Surface(
                        Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        color = colors.surfaceBright,
                    ) {
                        Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                            val note = stringResource(R.string.records_steps_calendar_note, senderName)
                            current.todos.forEachIndexed { index, todo ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable { viewModel.toggleTodo(index) }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(
                                        checked = todo.done,
                                        onCheckedChange = { viewModel.toggleTodo(index) },
                                    )
                                    Text(
                                        todo.text,
                                        Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = if (todo.done) colors.onSurfaceVariant else colors.onSurface,
                                        textDecoration = if (todo.done) TextDecoration.LineThrough else null,
                                    )
                                    IconButton(onClick = { viewModel.addTodoToCalendar(todo.text, note) }) {
                                        Icon(
                                            Icons.Rounded.Event,
                                            contentDescription = stringResource(
                                                R.string.records_steps_calendar_description,
                                                todo.text,
                                            ),
                                            tint = colors.primary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Footnote(stringResource(R.string.records_message_todos_none))
                }
            }
        }
    }
}

/** How far writing down a voicemail that came without words is, and what can be asked. */
@Composable
private fun VoicemailTextStatus(viewModel: MessageViewModel, message: VoiceMessage) {
    val transcription = remember(viewModel, message.id) { viewModel.transcription(message.id) }
    val status by transcription.collectAsStateWithLifecycle(initialValue = null)
    val state = status ?: when {
        !message.transcript.isNullOrBlank() -> return
        message.audio == null -> VoicemailTranscription.NoSound
        else -> VoicemailTranscription.Offered
    }
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        StatusLine(voicemailTextLine(state), Modifier.fillMaxWidth())
        voicemailTextAction(state)?.let {
            ActionButton(
                stringResource(it),
                onClick = viewModel::writeDown,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                size = ActionSize.Medium,
            )
        }
    }
}

/** Who left the message, when, and how. */
@Composable
private fun Sender(item: MessageItem) {
    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Avatar(item.who.avatarName, size = 84.dp, shaped = true)
        Spacer(Modifier.height(12.dp))
        Text(
            item.who.label(rememberPhoneNumberFormat()),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineLarge,
            textAlign = TextAlign.Center,
        )
        val time = rememberCallTimeFormat().dayAndTime(item.message.receivedAt, rememberNow())
        Text(
            stringResource(originLine(item.message.origin), time),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        OriginTag(item.message.origin)
    }
}

/** The player reads its own state, so that the page is not redrawn as the position moves. */
@Composable
private fun MessagePlayer(viewModel: MessageViewModel) {
    val playback by viewModel.playback.collectAsStateWithLifecycle()
    PlayerCard(
        playback,
        onPlayPause = viewModel::playPause,
        onSeek = viewModel::seekTo,
        modifier = Modifier.padding(bottom = 16.dp),
    )
    playback.problem?.let { ProblemLine(it) }
}
