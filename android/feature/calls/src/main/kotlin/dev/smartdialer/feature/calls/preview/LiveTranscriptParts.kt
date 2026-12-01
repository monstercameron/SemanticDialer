@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package dev.smartdialer.feature.calls.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.calls.R
import dev.smartdialer.feature.calls.recording.RecordingUi
import dev.smartdialer.feature.calls.ui.rememberElapsed
import dev.smartdialer.feature.calls.ui.titleText
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.ui.a11y.announceChanges
import dev.smartdialer.ui.a11y.rememberAnimationsRemoved
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.Banner
import dev.smartdialer.ui.components.TranscriptBubble
import dev.smartdialer.ui.format.isolate
import dev.smartdialer.ui.format.rememberDurationFormat

@Composable
internal fun TranscriptHeader(transcript: LiveTranscript) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val back = stringResource(R.string.calls_transcript_back_description)
        IconButton(transcript.onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = back) }
        Column(Modifier.weight(1f)) {
            Text(
                titleText(transcript.caller.title),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            RecordingLine(transcript)
        }
        val end = stringResource(R.string.calls_end)
        FilledIconButton(
            onClick = transcript.onEnd,
            shapes = IconButtonDefaults.shapes(),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
            ),
        ) { Icon(Icons.Rounded.CallEnd, contentDescription = end) }
    }
}

@Composable
private fun RecordingLine(transcript: LiveTranscript) {
    val recording = transcript.recording
    val elapsed = rememberElapsed(transcript.caller.connectedAt)
    val durations = rememberDurationFormat()
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (recording is RecordingUi.On) {
            Box(Modifier.size(10.dp).background(MaterialTheme.colorScheme.error, CircleShape))
        }
        val text = when {
            recording is RecordingUi.On && elapsed != null ->
                stringResource(R.string.calls_transcript_recording, durations.clock(elapsed))

            recording == RecordingUi.Telling -> stringResource(R.string.calls_transcript_telling)

            else -> stringResource(R.string.calls_transcript_not_recording)
        }
        // The running time is never announced; the change of state is, below.
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun TranscriptLines(transcript: LiveTranscript, modifier: Modifier) {
    val scroll = rememberScrollState()
    val removed = rememberAnimationsRemoved()
    // Follow new lines as they arrive.
    LaunchedEffect(transcript.typed.size, scroll.maxValue) {
        if (removed) scroll.scrollTo(scroll.maxValue) else scroll.animateScrollTo(scroll.maxValue)
    }
    val recording = transcript.recording is RecordingUi.On
    Column(modifier.verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (recording) {
            transcript.problem?.let { Banner(it, Icons.Rounded.MicOff, Modifier.announceChanges()) }
            transcript.heard.forEach { line ->
                if (line.isGap) Missed(line) else Line(transcript, line, labeled = true)
            }
        } else {
            Banner(
                stringResource(
                    if (transcript.recording == RecordingUi.Telling) {
                        R.string.calls_transcript_waiting
                    } else {
                        R.string.calls_transcript_off
                    },
                ),
                Icons.Rounded.MicOff,
                Modifier.announceChanges(),
            )
            ActionButton(
                stringResource(R.string.calls_transcript_check),
                transcript.onBack,
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
            )
        }
        val states = transcript.typedStates
        transcript.typed.forEach { line ->
            if (states == null) Line(transcript, line, labeled = recording) else Typed(line, states[line.id])
        }
    }
}

/** Where speech was not written down. Nobody said this, so it is no one's bubble. */
@Composable
private fun Missed(line: TranscriptLine) {
    Text(
        line.shownText,
        Modifier.fillMaxWidth(),
        style = MaterialTheme.typography.bodyMedium,
        fontStyle = FontStyle.Italic,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** A line typed on a real call, with what became of it. */
@Composable
private fun Typed(line: TranscriptLine, state: String?) {
    val you = stringResource(R.string.calls_transcript_you)
    TranscriptBubble(
        line.shownText,
        true,
        Modifier.fillMaxWidth(),
        label = if (state == null) you else stringResource(R.string.calls_typed_with_state, you, state),
    )
}

@Composable
private fun Line(transcript: LiveTranscript, line: TranscriptLine, labeled: Boolean) {
    val speaker = when (line.speaker) {
        Speaker.Me -> stringResource(R.string.calls_transcript_you)

        Speaker.Them -> firstName(transcript.caller.title)?.let { isolate(it) }
            ?: stringResource(R.string.calls_transcript_caller)

        Speaker.Assistant -> stringResource(R.string.calls_transcript_assistant)
    }
    val at = rememberDurationFormat().clock(line.at)
    TranscriptBubble(
        line.shownText,
        line.speaker != Speaker.Them,
        Modifier.fillMaxWidth(),
        label = if (labeled) stringResource(R.string.calls_transcript_label, speaker, at) else null,
    )
}

@Composable
internal fun SpeakBar(transcript: LiveTranscript) {
    val field = stringResource(R.string.calls_transcript_speak_description)
    val speak = stringResource(R.string.calls_transcript_speak_action)
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextField(
            transcript.draft,
            transcript.onDraft,
            Modifier.weight(1f).semantics { contentDescription = field },
            placeholder = { Text(stringResource(R.string.calls_transcript_speak_hint)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { transcript.onSpeak() }),
            shape = RoundedCornerShape(28.dp),
            colors = TextFieldDefaults.colors(
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
        )
        FilledIconButton(
            onClick = transcript.onSpeak,
            shapes = IconButtonDefaults.shapes(),
            modifier = Modifier.size(56.dp),
        ) { Icon(Icons.Rounded.RecordVoiceOver, contentDescription = speak) }
    }
}
