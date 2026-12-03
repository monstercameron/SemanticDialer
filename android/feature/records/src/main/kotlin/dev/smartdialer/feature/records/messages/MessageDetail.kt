package dev.smartdialer.feature.records.messages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.smartdialer.domain.voicemail.VoicemailTranscription
import dev.smartdialer.feature.records.R
import dev.smartdialer.feature.records.common.Footnote
import dev.smartdialer.feature.records.common.Notice
import dev.smartdialer.feature.records.common.SectionTitle
import dev.smartdialer.feature.records.common.StatusLine
import dev.smartdialer.feature.records.common.label
import dev.smartdialer.feature.records.common.noticeText
import dev.smartdialer.feature.records.common.rememberNow
import dev.smartdialer.feature.records.player.PlayerCard
import dev.smartdialer.feature.records.player.ProblemLine
import dev.smartdialer.model.VoiceMessage
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.Avatar
import dev.smartdialer.ui.format.rememberCallTimeFormat
import dev.smartdialer.ui.format.rememberPhoneNumberFormat
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

@Composable
internal fun MessageDetail(shown: Shown.One, viewModel: MessageViewModel, notice: Notice?, navigator: Navigator) {
    val message = shown.item.message
    val who = shown.item.who
    Column(Modifier.fillMaxWidth()) {
        Sender(shown.item)
        if (shown.hasAudio) {
            MessagePlayer(viewModel)
        } else {
            Footnote(stringResource(R.string.records_message_no_audio), Modifier.padding(bottom = 8.dp))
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
