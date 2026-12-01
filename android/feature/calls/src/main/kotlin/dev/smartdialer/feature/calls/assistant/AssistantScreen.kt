package dev.smartdialer.feature.calls.assistant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.RingVolume
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.smartdialer.domain.assistant.AssistantLine
import dev.smartdialer.domain.assistant.AssistantMode
import dev.smartdialer.domain.assistant.AssistantPhase
import dev.smartdialer.domain.assistant.AssistantState
import dev.smartdialer.domain.assistant.Reply
import dev.smartdialer.domain.assistant.RingReason
import dev.smartdialer.feature.calls.R
import dev.smartdialer.feature.calls.state.CallerView
import dev.smartdialer.feature.calls.state.avatarName
import dev.smartdialer.feature.calls.ui.ButtonGroup
import dev.smartdialer.feature.calls.ui.CallSize
import dev.smartdialer.feature.calls.ui.CallSurface
import dev.smartdialer.feature.calls.ui.largeText
import dev.smartdialer.feature.calls.ui.reasonText
import dev.smartdialer.feature.calls.ui.rememberElapsed
import dev.smartdialer.feature.calls.ui.titleText
import dev.smartdialer.model.Speaker
import dev.smartdialer.ui.a11y.announceChanges
import dev.smartdialer.ui.a11y.rememberAnimationsRemoved
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.Avatar
import dev.smartdialer.ui.components.Banner
import dev.smartdialer.ui.components.BannerKind
import dev.smartdialer.ui.components.LoadingShape
import dev.smartdialer.ui.components.TranscriptBubble
import dev.smartdialer.ui.fold.FoldPanes
import dev.smartdialer.ui.fold.FoldSplit
import dev.smartdialer.ui.fold.rememberFoldArea
import dev.smartdialer.ui.format.rememberDurationFormat
import java.time.Duration

/**
 * A real call that the assistant has: what is said, read along as it happens, the reply buttons of
 * screening, Report spam, and Answer and Hang up, which always work. One column on narrow windows;
 * on wide ones the conversation stands beside the rest. A hinge divides the page between the two.
 */
@Composable
internal fun AssistantScreen(
    call: CallerView,
    assisted: AssistantState,
    assistant: LiveAssistant,
    modifier: Modifier = Modifier,
) {
    val large = largeText()
    val fold = rememberFoldArea()
    CallSurface(modifier) {
        BoxWithConstraints(Modifier.fillMaxSize().then(fold.tracking)) {
            val size = CallSize(maxWidth, maxHeight, large)
            val gap = Arrangement.spacedBy(size.gap)
            val split = fold.split
            if (split != null) {
                FoldedAssistant(split, call, assisted, assistant, large)
            } else if (size.wide) {
                Row(Modifier.fillMaxSize().padding(size.padding), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = gap) {
                        Header(call, assisted)
                        Column(
                            Modifier.weight(1f).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Replies(assisted, assistant)
                            if (large) Buttons(assisted, assistant, size)
                        }
                        if (!large) Buttons(assisted, assistant, size)
                    }
                    Conversation(assisted, Modifier.weight(1f).fillMaxHeight())
                }
            } else if (large) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(size.padding),
                    verticalArrangement = gap,
                ) {
                    Header(call, assisted)
                    Conversation(assisted, Modifier.fillMaxWidth(), scrolls = false)
                    Replies(assisted, assistant)
                    Buttons(assisted, assistant, size)
                }
            } else {
                Column(Modifier.fillMaxSize().padding(size.padding), verticalArrangement = gap) {
                    Header(call, assisted)
                    Conversation(assisted, Modifier.weight(1f).fillMaxWidth())
                    Replies(assisted, assistant)
                    Buttons(assisted, assistant, size)
                }
            }
        }
    }
}

/**
 * The page around a hinge. On a phone held like a book the replies and buttons stand beside the
 * conversation; on one standing half open they are below it.
 */
@Composable
private fun FoldedAssistant(
    split: FoldSplit,
    call: CallerView,
    assisted: AssistantState,
    assistant: LiveAssistant,
    large: Boolean,
) {
    FoldPanes(
        split,
        Modifier.fillMaxSize(),
        first = {
            BoxWithConstraints {
                val size = CallSize(maxWidth, maxHeight, large)
                Column(Modifier.fillMaxSize().padding(size.padding), Arrangement.spacedBy(size.gap)) {
                    Header(call, assisted)
                    if (split.vertical) {
                        Answers(assisted, assistant, size)
                    } else {
                        Conversation(assisted, Modifier.weight(1f).fillMaxWidth())
                    }
                }
            }
        },
        second = {
            BoxWithConstraints {
                val size = CallSize(maxWidth, maxHeight, large)
                val place = Modifier.fillMaxSize().padding(size.padding)
                if (split.vertical) {
                    Conversation(assisted, place)
                } else {
                    Column(place, Arrangement.spacedBy(size.gap)) { Answers(assisted, assistant, size) }
                }
            }
        },
    )
}

/** The replies, and the buttons that stay in place except with large text. */
@Composable
private fun ColumnScope.Answers(assisted: AssistantState, assistant: LiveAssistant, size: CallSize) {
    Column(
        Modifier.weight(1f).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.Center,
    ) {
        Replies(assisted, assistant)
        if (size.largeText) Buttons(assisted, assistant, size)
    }
    if (!size.largeText) Buttons(assisted, assistant, size)
}

@Composable
private fun Header(call: CallerView, assisted: AssistantState) {
    val elapsed = rememberElapsed(call.connectedAt)
    val message = assisted.mode == AssistantMode.TakingMessage
    val status = stringResource(
        when {
            message && assisted.recording -> R.string.calls_message_status_recording
            message -> R.string.calls_message_status
            assisted.recording -> R.string.calls_screening_status_recording
            else -> R.string.calls_screening_status
        },
        rememberDurationFormat().clock(elapsed ?: Duration.ZERO),
    )
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(call.title.avatarName, spam = call.spam)
        Column(Modifier.weight(1f)) {
            Text(
                titleText(call.title),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val muted = MaterialTheme.colorScheme.onSurfaceVariant
                Icon(Icons.Rounded.SupportAgent, contentDescription = null, Modifier.size(16.dp), tint = muted)
                Text(status, style = MaterialTheme.typography.bodyMedium, color = muted)
            }
        }
    }
}

/** What was said, newest at the bottom, and where the assistant is. */
@Composable
private fun Conversation(assisted: AssistantState, modifier: Modifier, scrolls: Boolean = true) {
    val scroll = rememberScrollState()
    val removed = rememberAnimationsRemoved()
    LaunchedEffect(assisted.lines, assisted.phase, scroll.maxValue) {
        if (removed) scroll.scrollTo(scroll.maxValue) else scroll.animateScrollTo(scroll.maxValue)
    }
    Column(
        if (scrolls) modifier.verticalScroll(scroll) else modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!assisted.showTranscript) {
            Banner(
                stringResource(R.string.calls_assistant_transcript_off),
                Icons.Rounded.Info,
            )
        }
        assisted.lines
            .filter { assisted.showTranscript || it.speaker != Speaker.Them }
            .forEach { Line(it) }
        assisted.refusal?.let {
            Banner(
                stringResource(R.string.calls_assistant_not_recording, reasonText(it)),
                Icons.Rounded.MicOff,
                kind = BannerKind.Warning,
            )
        }
        if (assisted.transcriptFailed) {
            Banner(
                stringResource(R.string.calls_assistant_failed_transcript),
                Icons.Rounded.MicOff,
                Modifier.announceChanges(),
                kind = BannerKind.Warning,
            )
        }
        Phase(assisted.phase)
    }
}

@Composable
private fun Line(line: AssistantLine) {
    val speaker = stringResource(
        when (line.speaker) {
            Speaker.Me -> R.string.calls_transcript_you
            Speaker.Them -> R.string.calls_transcript_caller
            Speaker.Assistant -> R.string.calls_transcript_assistant
        },
    )
    val at = rememberDurationFormat().clock(line.at)
    TranscriptBubble(
        line.text,
        line.speaker != Speaker.Them,
        Modifier.fillMaxWidth(),
        label = stringResource(R.string.calls_transcript_label, speaker, at),
    )
}

@Composable
private fun Phase(phase: AssistantPhase) {
    when (phase) {
        is AssistantPhase.RingingUser -> Banner(
            ringText(phase.reason),
            Icons.Rounded.RingVolume,
            Modifier.announceChanges(urgent = true),
            kind = BannerKind.Warning,
        )

        AssistantPhase.Listening -> Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LoadingShape(size = 32.dp)
            Quiet(stringResource(R.string.calls_screening_listening))
        }

        AssistantPhase.Preparing -> Quiet(stringResource(R.string.calls_assistant_preparing))

        AssistantPhase.Answering -> Quiet(stringResource(R.string.calls_assistant_answering))

        AssistantPhase.GivingNotice -> Quiet(stringResource(R.string.calls_screening_waiting_detail))

        AssistantPhase.Speaking -> Quiet(stringResource(R.string.calls_assistant_speaking))

        AssistantPhase.Ending -> Quiet(stringResource(R.string.calls_status_ending))

        is AssistantPhase.Over -> Unit
    }
}

@Composable
private fun Quiet(text: String) {
    Text(
        text,
        Modifier.announceChanges(),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** An emergency callback is never marked as spam, and nothing is said on it. */
private val AssistantState.isLeftToUser: Boolean
    get() = phase == AssistantPhase.RingingUser(RingReason.Emergency)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Replies(assisted: AssistantState, assistant: LiveAssistant) {
    if (assisted.isLeftToUser) return
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (assisted.repliesAllowed && assisted.mode == AssistantMode.Screening) {
            Reply.entries.forEach { reply ->
                AssistChip(
                    onClick = { assistant.reply(assisted.call, reply) },
                    label = { Text(stringResource(replyLabel(reply))) },
                )
            }
        }
        AssistChip(
            onClick = { assistant.reportSpam(assisted.call) },
            label = { Text(stringResource(R.string.calls_screening_report_spam)) },
        )
    }
}

@Composable
private fun Buttons(assisted: AssistantState, assistant: LiveAssistant, size: CallSize) {
    val buttonSize = if (size.short) ActionSize.Medium else ActionSize.Large
    ButtonGroup(stacked = size.largeText) { each ->
        ActionButton(
            stringResource(R.string.calls_screening_hang_up),
            { assistant.hangUp(assisted.call) },
            each,
            icon = Icons.Rounded.CallEnd,
            style = ActionStyle.End,
            size = buttonSize,
        )
        ActionButton(
            stringResource(R.string.calls_incoming_answer),
            { assistant.answer(assisted.call) },
            each,
            icon = Icons.Rounded.Call,
            style = ActionStyle.Call,
            size = buttonSize,
        )
    }
}
