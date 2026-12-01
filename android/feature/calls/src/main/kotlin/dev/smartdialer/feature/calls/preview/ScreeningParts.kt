package dev.smartdialer.feature.calls.preview

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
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
import dev.smartdialer.domain.recording.RECORDING_NOTICE
import dev.smartdialer.feature.calls.R
import dev.smartdialer.feature.calls.state.CallerView
import dev.smartdialer.feature.calls.state.avatarName
import dev.smartdialer.feature.calls.ui.ButtonGroup
import dev.smartdialer.feature.calls.ui.CallSize
import dev.smartdialer.feature.calls.ui.StatusCard
import dev.smartdialer.feature.calls.ui.reasonText
import dev.smartdialer.feature.calls.ui.rememberElapsed
import dev.smartdialer.feature.calls.ui.titleText
import dev.smartdialer.ui.a11y.rememberAnimationsRemoved
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.Avatar
import dev.smartdialer.ui.components.Banner
import dev.smartdialer.ui.components.BannerKind
import dev.smartdialer.ui.components.LoadingShape
import dev.smartdialer.ui.components.TranscriptBubble
import dev.smartdialer.ui.format.rememberDurationFormat
import java.time.Duration

private val REPLIES = listOf(
    R.string.calls_screening_reply_who,
    R.string.calls_screening_reply_urgent,
    R.string.calls_screening_reply_call_back,
    R.string.calls_screening_reply_message,
)

// What the invented callers of the sample say.
private const val DELIVERY_LINE = "I’m outside with a delivery, where should I leave it?"
private const val FRIEND_LINE = "No rush. Ring me when you get a minute."

@Composable
internal fun ScreeningHeader(call: CallerView, screening: Screening) {
    val elapsed = rememberElapsed(call.connectedAt)
    val message = screening.takeMessage
    val stage = screening.stage
    val status = if (stage == ScreeningStage.Paused) {
        stringResource(
            if (message) R.string.calls_message_status_paused else R.string.calls_screening_status_paused,
        )
    } else {
        val recording = stage is ScreeningStage.Recording && stage.on
        val resource = when {
            message && recording -> R.string.calls_message_status_recording
            message -> R.string.calls_message_status
            recording -> R.string.calls_screening_status_recording
            else -> R.string.calls_screening_status
        }
        stringResource(resource, rememberDurationFormat().clock(elapsed ?: Duration.ZERO))
    }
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

/** What was said, newest at the bottom. With [scrolls] false the page around it does the scrolling. */
@Composable
internal fun Conversation(screening: Screening, size: CallSize, modifier: Modifier, scrolls: Boolean = true) {
    val scroll = rememberScrollState()
    val removed = rememberAnimationsRemoved()
    LaunchedEffect(screening.replies.size, screening.stage, scroll.maxValue) {
        if (removed) scroll.scrollTo(scroll.maxValue) else scroll.animateScrollTo(scroll.maxValue)
    }
    Column(
        if (scrolls) modifier.verticalScroll(scroll) else modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val message = screening.takeMessage
        val stage = screening.stage
        if (stage != ScreeningStage.Paused) Mine(opening(message, refused = stage is ScreeningStage.Refused))
        when (stage) {
            ScreeningStage.Paused -> {
                Banner(
                    stringResource(
                        if (message) R.string.calls_message_paused else R.string.calls_screening_paused,
                    ),
                    Icons.Rounded.MicOff,
                    kind = BannerKind.Warning,
                )
                RingNormallyButton(screening.onRingNormally)
            }

            ScreeningStage.Telling -> StatusCard(
                stringResource(R.string.calls_recording_telling_title),
                stringResource(R.string.calls_screening_waiting_detail),
                size,
                icon = Icons.Rounded.MicOff,
            )

            is ScreeningStage.Recording -> {
                // Asked only once recording has started, so the answer is part of it.
                if (stage.noticeGiven) {
                    Mine(
                        stringResource(
                            if (message) {
                                R.string.calls_message_invitation
                            } else {
                                R.string.calls_screening_invitation
                            },
                        ),
                    )
                }
                TranscriptBubble(
                    if (screening.unknownCaller) DELIVERY_LINE else FRIEND_LINE,
                    fromMe = false,
                    modifier = Modifier.fillMaxWidth(),
                )
                screening.replies.forEach { Mine(stringResource(it)) }
                Listening()
            }

            is ScreeningStage.Refused -> Refusal(screening, stage)
        }
    }
}

@Composable
private fun opening(message: Boolean, refused: Boolean): String = when {
    message && refused -> stringResource(R.string.calls_message_opening_refused)
    message -> stringResource(R.string.calls_message_opening, RECORDING_NOTICE)
    refused -> stringResource(R.string.calls_screening_opening_refused)
    else -> stringResource(R.string.calls_screening_opening, RECORDING_NOTICE)
}

@Composable
private fun Mine(text: String) = TranscriptBubble(text, fromMe = true, modifier = Modifier.fillMaxWidth())

@Composable
private fun Refusal(screening: Screening, stage: ScreeningStage.Refused) {
    val message = screening.takeMessage
    if (message) Mine(stringResource(R.string.calls_message_refusal))
    Banner(
        stringResource(
            if (message) R.string.calls_message_refused else R.string.calls_screening_refused,
            reasonText(stage.reason),
        ),
        Icons.Rounded.MicOff,
        kind = BannerKind.Warning,
    )
    if (!message) RingNormallyButton(screening.onRingNormally)
}

/** Replies belong to a conversation, so they wait until there is one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScreeningReplies(screening: Screening, size: CallSize) {
    val chips: @Composable () -> Unit = {
        if (screening.stage is ScreeningStage.Recording && !screening.takeMessage) {
            REPLIES.forEach { reply ->
                AssistChip(onClick = { screening.onReply(reply) }, label = { Text(stringResource(reply)) })
            }
        }
        AssistChip(
            onClick = screening.onReportSpam,
            label = { Text(stringResource(R.string.calls_screening_report_spam)) },
        )
    }
    if (size.short && !size.wide && !size.largeText) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) { chips() }
    } else {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { chips() }
    }
}

@Composable
internal fun ScreeningButtons(screening: Screening, size: CallSize) {
    val buttonSize = if (size.short) ActionSize.Medium else ActionSize.Large
    // A refused message call has only one way on.
    val ending = screening.takeMessage && screening.stage is ScreeningStage.Refused
    ButtonGroup(stacked = size.largeText) { each ->
        ActionButton(
            stringResource(if (ending) R.string.calls_end else R.string.calls_screening_hang_up),
            screening.onHangUp,
            each,
            icon = Icons.Rounded.CallEnd,
            style = ActionStyle.End,
            size = buttonSize,
        )
        if (!ending) {
            ActionButton(
                stringResource(R.string.calls_incoming_answer),
                screening.onAnswer,
                each,
                icon = Icons.Rounded.Call,
                style = ActionStyle.Call,
                size = buttonSize,
            )
        }
    }
}

@Composable
private fun RingNormallyButton(onClick: () -> Unit) {
    ActionButton(
        stringResource(R.string.calls_screening_ring_normally),
        onClick,
        Modifier.fillMaxWidth(),
        icon = Icons.Rounded.RingVolume,
        style = ActionStyle.Filled,
        size = ActionSize.Medium,
    )
}

@Composable
private fun Listening() {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        LoadingShape(size = 32.dp)
        Text(
            stringResource(R.string.calls_screening_listening),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
