@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package dev.smartdialer.feature.calls.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import dev.smartdialer.domain.telecom.RTT_NEW_LINE
import dev.smartdialer.domain.telecom.rttEdit
import dev.smartdialer.feature.calls.R
import dev.smartdialer.feature.calls.state.CallActions
import dev.smartdialer.feature.calls.state.CallerView
import dev.smartdialer.feature.calls.state.RttSpeech
import dev.smartdialer.model.RttLine
import dev.smartdialer.model.RttSession
import dev.smartdialer.ui.a11y.Announcement
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.TranscriptBubble
import dev.smartdialer.ui.components.autoFocusKeyboard
import dev.smartdialer.ui.fold.offHinge
import kotlinx.coroutines.delay

/** A pause in the other side's typing, after which a screen reader hears what there is. */
internal const val TEXT_PAUSE_MILLIS = 1_500L

/** Below this height, or with large text, the whole page scrolls as one. */
private val SHORT_PAGE = 420.dp

/**
 * The real-time text of one call: what both sides have typed, and the field that sends each change
 * as it is made. A screen reader hears the other side line by line, or when their typing pauses.
 */
@Composable
internal fun TextScreen(
    call: CallerView,
    rtt: RttSession,
    actions: CallActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val large = largeText()
    CallSurface(modifier) {
        BoxWithConstraints(
            Modifier.fillMaxSize().offHinge().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = 600.dp),
        ) {
            val whole = large || maxHeight < SHORT_PAGE
            val page = if (whole) Modifier.verticalScroll(rememberScrollState()) else Modifier
            Column(
                Modifier.fillMaxSize().then(page).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CallPageHeader(
                    call,
                    stringResource(R.string.calls_text_title),
                    stringResource(R.string.calls_text_back_description),
                    onBack,
                ) { actions.end(call.id) }
                if (rtt.lines.isEmpty()) {
                    CallerLine(stringResource(R.string.calls_text_empty), Modifier.fillMaxWidth())
                }
                if (whole) {
                    rtt.lines.forEach { Line(it, call) }
                } else {
                    Lines(rtt.lines, call)
                }
                Footer(call, rtt, actions)
            }
        }
        TheirWords(rtt.lines)
    }
}

/** The top of a page about one call: the way back, who it is, what the [page] is, and End call. */
@Composable
internal fun CallPageHeader(
    call: CallerView,
    page: String,
    backDescription: String,
    onBack: () -> Unit,
    onEnd: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = backDescription) }
        Column(Modifier.weight(1f)) {
            Text(
                titleText(call.title),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                page,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val end = stringResource(R.string.calls_end)
        FilledIconButton(
            onClick = onEnd,
            shapes = IconButtonDefaults.shapes(),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
            ),
        ) { Icon(Icons.Rounded.CallEnd, contentDescription = end) }
    }
}

/** The lines in a list of their own, which follows new text unless the user has scrolled back. */
@Composable
private fun ColumnScope.Lines(lines: List<RttLine>, call: CallerView) {
    val list = rememberLazyListState()
    val last = lines.lastOrNull()
    LaunchedEffect(last?.id, last?.text) {
        val seen = list.layoutInfo.visibleItemsInfo.lastOrNull()?.index
        // Jumps rather than glides, so nothing moves for someone who has removed animations.
        if (lines.isNotEmpty() && (seen == null || seen >= lines.size - 2)) list.scrollToItem(lines.lastIndex)
    }
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), list, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(lines, key = { it.id }) { Line(it, call) }
    }
}

@Composable
private fun Line(line: RttLine, call: CallerView) {
    TranscriptBubble(
        line.text,
        fromMe = line.mine,
        label = if (line.mine) stringResource(R.string.calls_text_you) else titleText(call.title),
    )
}

/** The field and the buttons under the lines, or why there are none. */
@Composable
private fun Footer(call: CallerView, rtt: RttSession, actions: CallActions) {
    val problem = rtt.problem
    if (problem != null) CallerLine(stringResource(problemText(problem)), Modifier.fillMaxWidth())
    if (!rtt.active) {
        CallerLine(stringResource(R.string.calls_text_ended), Modifier.fillMaxWidth())
        return
    }
    // What is in the field is what the other side has of the line being typed.
    var field by rememberSaveable(call.id.value, stateSaver = TextFieldValue.Saver) {
        val open = rtt.lines.lastOrNull { it.mine && it.open }?.text.orEmpty()
        mutableStateOf(TextFieldValue(open, TextRange(open.length)))
    }

    fun newLine() {
        if (actions.sendText(call.id, RTT_NEW_LINE.toString())) field = TextFieldValue()
    }
    TextField(
        field,
        { typed ->
            val next = typed.copy(text = typed.text.replace(RTT_NEW_LINE, ' '))
            val change = rttEdit(field.text, next.text)
            // What could not be sent is not shown as typed.
            if (change.isEmpty() || actions.sendText(call.id, change)) field = next
        },
        Modifier.fillMaxWidth().autoFocusKeyboard(),
        label = { Text(stringResource(R.string.calls_text_field)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            imeAction = ImeAction.Send,
        ),
        keyboardActions = KeyboardActions(onSend = { newLine() }),
    )
    ButtonGroup(stacked = largeText() || !rtt.canStop) { each ->
        if (rtt.canStop) {
            ActionButton(
                stringResource(R.string.calls_text_stop),
                { actions.stopText(call.id) },
                each,
                size = ActionSize.Small,
            )
        }
        ActionButton(stringResource(R.string.calls_text_new_line), ::newLine, each, size = ActionSize.Small)
    }
    if (!rtt.canStop) CallerLine(stringResource(R.string.calls_text_stays_on), Modifier.fillMaxWidth())
}

/** Says the other side's text to a screen reader. The lines themselves are never announced. */
@Composable
private fun TheirWords(lines: List<RttLine>) {
    // What was there when the page opened has not just arrived.
    val speech = remember { RttSpeech().also { it.due(lines, paused = true) } }
    var words by remember { mutableStateOf("") }
    var turn by remember { mutableStateOf(false) }

    fun say(next: String?) {
        if (next == null) return
        turn = !turn
        // The same words twice are still two announcements: an unseen mark tells them apart.
        words = if (turn) next else next + "​"
    }
    val theirs = lines.filter { !it.mine }
    LaunchedEffect(theirs) {
        say(speech.due(theirs, paused = false))
        delay(TEXT_PAUSE_MILLIS)
        say(speech.due(theirs, paused = true))
    }
    Announcement(words)
}
