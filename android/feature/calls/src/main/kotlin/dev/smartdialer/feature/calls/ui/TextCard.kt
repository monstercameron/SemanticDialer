package dev.smartdialer.feature.calls.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.calls.R
import dev.smartdialer.feature.calls.state.CallActions
import dev.smartdialer.model.CallId
import dev.smartdialer.model.RttSession
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle

/**
 * Real-time text on a call page: the other side's request, the way to start it or to open it, and
 * what went wrong. It draws nothing where the phone and carrier offer no text. Changes are announced
 * by [CallAnnouncements].
 */
@Composable
internal fun TextCard(rtt: RttSession, call: CallId, actions: CallActions, onOpen: () -> Unit) {
    if (rtt.request != null) {
        TextRequest({ actions.answerTextRequest(call, it) })
        return
    }
    val problem = rtt.problem
    if (problem != null) CallerLine(stringResource(problemText(problem)), Modifier.fillMaxWidth())
    if (rtt.asking) CallerLine(stringResource(R.string.calls_text_asking), Modifier.fillMaxWidth())
    if (rtt.active || rtt.lines.isNotEmpty()) {
        TextButtonRow(if (rtt.active) R.string.calls_text_open else R.string.calls_text_show, onOpen)
    }
    if (rtt.canRequest) TextButtonRow(R.string.calls_text_start) { actions.requestText(call) }
    if (rtt.otherSideMissing) CallerLine(stringResource(R.string.calls_text_other_side), Modifier.fillMaxWidth())
}

@Composable
private fun TextButtonRow(label: Int, onClick: () -> Unit) {
    ActionButton(
        stringResource(label),
        onClick,
        Modifier.fillMaxWidth(),
        icon = Icons.Rounded.Keyboard,
        size = ActionSize.Small,
    )
}

@Composable
private fun TextRequest(onAnswer: (Boolean) -> Unit) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceBright,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.calls_text_request), style = MaterialTheme.typography.bodyLarge)
            ButtonGroup(stacked = largeText()) { each ->
                ActionButton(
                    stringResource(R.string.calls_text_decline),
                    { onAnswer(false) },
                    each,
                    size = ActionSize.Small,
                )
                ActionButton(
                    stringResource(R.string.calls_text_accept),
                    { onAnswer(true) },
                    each,
                    style = ActionStyle.Filled,
                    size = ActionSize.Small,
                )
            }
        }
    }
}
