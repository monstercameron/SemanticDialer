package dev.smartdialer.feature.calls.preview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.calls.R
import dev.smartdialer.feature.calls.state.avatarName
import dev.smartdialer.feature.calls.ui.ButtonGroup
import dev.smartdialer.feature.calls.ui.CallSurface
import dev.smartdialer.feature.calls.ui.largeText
import dev.smartdialer.feature.calls.ui.titleText
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.Avatar
import dev.smartdialer.ui.components.Banner
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.format.rememberDurationFormat

@Composable
internal fun AfterCallScreen(state: AfterCall, modifier: Modifier = Modifier) {
    CallSurface(modifier) {
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Hero(state)
                val notes = state.notes
                when {
                    !state.recorded -> NotRecorded(state)

                    // Only a few sample calls have invented summaries.
                    notes == null || (notes.summary.isEmpty() && notes.nextSteps.isEmpty()) -> NoSummary(state)

                    else -> {
                        Banner(
                            stringResource(R.string.calls_after_summary_made),
                            Icons.Rounded.AutoAwesome,
                            Modifier.padding(bottom = 16.dp),
                        )
                        SegmentedGroup(title = stringResource(R.string.calls_after_what_was_said)) {
                            notes.summary.forEach { ListRow(it, icon = Icons.Rounded.ChatBubble) }
                        }
                        NextSteps(notes, state.onAddStep, state.onStepDone)
                        YourNotes(state)
                        SummaryActions(state)
                    }
                }
            }
        }
    }
}

@Composable
private fun Hero(state: AfterCall) {
    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Avatar(state.title.avatarName, size = 84.dp, shaped = true, spam = state.spam)
        Text(
            stringResource(R.string.calls_after_title),
            Modifier.padding(top = 12.dp, bottom = 2.dp).semantics { heading() },
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        val name = titleText(state.title)
        val length = state.notes?.call?.duration?.takeIf { state.recorded && !it.isZero }
        val durations = rememberDurationFormat()
        val spoken = length?.let {
            stringResource(R.string.calls_after_name_and_length, name, durations.spoken(it))
        }
        Text(
            if (length == null) {
                name
            } else {
                stringResource(R.string.calls_after_name_and_length, name, durations.clock(length))
            },
            if (spoken == null) Modifier else Modifier.semantics { contentDescription = spoken },
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun NotRecorded(state: AfterCall) {
    Banner(
        stringResource(R.string.calls_after_not_recorded),
        Icons.Rounded.MicOff,
        Modifier.padding(bottom = 16.dp),
    )
    Actions { each ->
        ActionButton(
            stringResource(R.string.calls_after_rules),
            state.onRules,
            each,
            icon = Icons.Rounded.Gavel,
            size = ActionSize.Medium,
        )
        DoneButton(state.onDone, each)
    }
}

@Composable
private fun NoSummary(state: AfterCall) {
    Banner(
        stringResource(R.string.calls_after_no_summary),
        Icons.Rounded.AutoAwesome,
        Modifier.padding(bottom = 16.dp),
    )
    YourNotes(state)
    Actions { each -> DoneButton(state.onDone, each) }
}

@Composable
private fun YourNotes(state: AfterCall) {
    SegmentedGroup(title = stringResource(R.string.calls_after_your_notes)) {
        NoteArea(state.note, state.onNote)
    }
}

@Composable
private fun SummaryActions(state: AfterCall) {
    Actions { each ->
        ActionButton(
            stringResource(R.string.calls_after_call_notes),
            state.onCallNotes,
            each,
            icon = Icons.Rounded.Description,
            size = ActionSize.Medium,
        )
        ActionButton(
            stringResource(R.string.calls_after_discard),
            state.onDone,
            each,
            icon = Icons.Rounded.Delete,
            size = ActionSize.Medium,
        )
        DoneButton(state.onDone, each)
    }
}

@Composable
private fun Actions(content: @Composable (Modifier) -> Unit) {
    Box(Modifier.padding(bottom = 16.dp)) { ButtonGroup(stacked = largeText(), content) }
}

@Composable
private fun DoneButton(onClick: () -> Unit, modifier: Modifier) {
    ActionButton(
        stringResource(R.string.calls_after_done),
        onClick,
        modifier,
        icon = Icons.Rounded.Check,
        style = ActionStyle.Filled,
        size = ActionSize.Medium,
    )
}
