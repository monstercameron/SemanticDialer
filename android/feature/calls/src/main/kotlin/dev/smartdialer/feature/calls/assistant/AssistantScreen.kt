@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package dev.smartdialer.feature.calls.assistant

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.RingVolume
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.smartdialer.designsystem.LocalCallColors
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
 * A real call that the assistant has: live screening transcript in a spacious canvas, instant
 * 1-tap follow-up chips, an inline type-to-respond TTS bar, Report spam, and Answer / Hang up.
 * One column on narrow windows; on wide ones the conversation stands beside the controls.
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
    CallSurface(modifier.imePadding()) {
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
                            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.Bottom),
                        ) {
                            Replies(assisted, assistant)
                            TypeReplyBar(assisted, assistant)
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
                    TypeReplyBar(assisted, assistant)
                    Buttons(assisted, assistant, size)
                }
            } else {
                Column(Modifier.fillMaxSize().padding(size.padding), verticalArrangement = gap) {
                    Header(call, assisted)
                    Conversation(assisted, Modifier.weight(1f).fillMaxWidth())
                    Replies(assisted, assistant)
                    TypeReplyBar(assisted, assistant)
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

/** The replies, inline TTS composer, and action buttons. */
@Composable
private fun ColumnScope.Answers(assisted: AssistantState, assistant: LiveAssistant, size: CallSize) {
    Column(
        Modifier.weight(1f).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.Bottom),
    ) {
        Replies(assisted, assistant)
        TypeReplyBar(assisted, assistant)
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
    val colors = MaterialTheme.colorScheme
    val live = !assisted.isOver
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(call.title.avatarName, spam = call.spam)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                titleText(call.title),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (live) {
                    val dotColor = if (assisted.recording) colors.error else LocalCallColors.current.call
                    Box(Modifier.size(8.dp).background(dotColor, CircleShape))
                }
                Icon(
                    Icons.Rounded.SupportAgent,
                    contentDescription = null,
                    Modifier.size(16.dp),
                    tint = colors.onSurfaceVariant,
                )
                Text(
                    status,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Spacious rounded conversation canvas showing what was said and where the assistant is. */
@Composable
private fun Conversation(assisted: AssistantState, modifier: Modifier, scrolls: Boolean = true) {
    val scroll = rememberScrollState()
    val removed = rememberAnimationsRemoved()
    val colors = MaterialTheme.colorScheme
    LaunchedEffect(assisted.lines, assisted.phase, scroll.maxValue) {
        if (removed) scroll.scrollTo(scroll.maxValue) else scroll.animateScrollTo(scroll.maxValue)
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(26.dp),
        color = colors.surfaceContainerLow,
        contentColor = colors.onSurface,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.25f)),
    ) {
        Column(
            (if (scrolls) Modifier.fillMaxSize().verticalScroll(scroll) else Modifier.fillMaxWidth())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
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
            LoadingShape(size = 28.dp)
            Quiet(stringResource(R.string.calls_screening_listening))
        }

        AssistantPhase.Preparing -> Quiet(stringResource(R.string.calls_assistant_preparing))

        AssistantPhase.Answering -> Quiet(stringResource(R.string.calls_assistant_answering))

        AssistantPhase.GivingNotice -> Quiet(stringResource(R.string.calls_screening_waiting_detail))

        AssistantPhase.Speaking -> Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Rounded.RecordVoiceOver,
                contentDescription = null,
                Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Quiet(stringResource(R.string.calls_assistant_speaking))
        }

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

/** Single-row horizontal quick follow-up chips + Report spam so vertical space stays clean. */
@Composable
private fun Replies(assisted: AssistantState, assistant: LiveAssistant) {
    if (assisted.isLeftToUser) return
    val colors = MaterialTheme.colorScheme
    val canReply = assisted.repliesAllowed && assisted.mode == AssistantMode.Screening
    val suggested by assistant.suggestedReplies.collectAsState()
    val likelySpam by assistant.liveSpamHint.collectAsState()
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(horizontal = 2.dp),
    ) {
        if (likelySpam) {
            item(key = "report-spam-top") {
                AssistChip(
                    onClick = { assistant.reportSpam(assisted.call) },
                    label = { Text(stringResource(R.string.calls_screening_report_spam)) },
                    leadingIcon = {
                        Icon(
                            Icons.Rounded.Block,
                            contentDescription = null,
                            Modifier.size(AssistChipDefaults.IconSize),
                            tint = colors.onErrorContainer,
                        )
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = AssistChipDefaults.assistChipColors(
                        containerColor = colors.errorContainer,
                        labelColor = colors.onErrorContainer,
                    ),
                )
            }
        }
        if (canReply) {
            items(suggested, key = { it.name }) { reply ->
                val isTopPick = !likelySpam && suggested.firstOrNull() == reply &&
                    assisted.lines.any { it.speaker == Speaker.Them }
                AssistChip(
                    onClick = { assistant.reply(assisted.call, reply) },
                    label = { Text(stringResource(replyLabel(reply))) },
                    shape = RoundedCornerShape(14.dp),
                    colors = if (isTopPick) {
                        AssistChipDefaults.assistChipColors(
                            containerColor = colors.secondaryContainer,
                            labelColor = colors.onSecondaryContainer,
                        )
                    } else {
                        AssistChipDefaults.assistChipColors()
                    },
                )
            }
        }
        if (!likelySpam) {
            item(key = "report-spam") {
                AssistChip(
                    onClick = { assistant.reportSpam(assisted.call) },
                    label = { Text(stringResource(R.string.calls_screening_report_spam)) },
                    leadingIcon = {
                        Icon(
                            Icons.Rounded.Block,
                            contentDescription = null,
                            Modifier.size(AssistChipDefaults.IconSize),
                            tint = colors.error,
                        )
                    },
                    shape = RoundedCornerShape(14.dp),
                )
            }
        }
    }
}

/** Inline type-to-respond TTS composer for speaking any custom reply directly into the screened call. */
@Composable
private fun TypeReplyBar(assisted: AssistantState, assistant: LiveAssistant) {
    if (assisted.isLeftToUser || !assisted.repliesAllowed || assisted.mode != AssistantMode.Screening) return
    var draft by rememberSaveable(assisted.call.value) { mutableStateOf("") }
    val colors = MaterialTheme.colorScheme
    val canSend = draft.isNotBlank()

    fun send() {
        val text = draft.trim()
        if (text.isNotEmpty() && assistant.sayCustom(assisted.call, text)) {
            draft = ""
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextField(
            value = draft,
            onValueChange = { draft = it.take(240) },
            modifier = Modifier.weight(1f),
            placeholder = {
                Text(
                    stringResource(R.string.calls_screening_type_hint),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            singleLine = true,
            shape = RoundedCornerShape(26.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = colors.surfaceContainerHigh,
                unfocusedContainerColor = colors.surfaceContainerHigh,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                disabledIndicatorColor = Color.Transparent,
            ),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                imeAction = ImeAction.Send,
            ),
            keyboardActions = KeyboardActions(onSend = { send() }),
        )
        FilledIconButton(
            onClick = ::send,
            enabled = canSend,
            modifier = Modifier.size(52.dp),
            shape = CircleShape,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = colors.primary,
                contentColor = colors.onPrimary,
            ),
        ) {
            Icon(
                Icons.Rounded.RecordVoiceOver,
                contentDescription = stringResource(R.string.calls_screening_type_send),
            )
        }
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
