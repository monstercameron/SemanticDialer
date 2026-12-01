package dev.smartdialer.feature.calls.preview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.calls.NoCall
import dev.smartdialer.feature.calls.state.CallViewModel
import dev.smartdialer.feature.calls.state.CallerView
import dev.smartdialer.feature.calls.ui.CallSize
import dev.smartdialer.feature.calls.ui.CallSurface
import dev.smartdialer.feature.calls.ui.largeText
import dev.smartdialer.model.CallState
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

/** Everything the screening page draws and does. */
internal class Screening(
    val stage: ScreeningStage,
    val takeMessage: Boolean,
    val unknownCaller: Boolean,
    /** Replies already chosen, as string resources. */
    val replies: List<Int>,
    val onReply: (Int) -> Unit,
    val onRingNormally: () -> Unit,
    val onReportSpam: () -> Unit,
    val onHangUp: () -> Unit,
    val onAnswer: () -> Unit,
)

/**
 * The assistant talks to the caller while you read along, either screening the call or taking a
 * message. Both follow the recording rules: the opening line says the call is about to be recorded,
 * and recording starts after it if the caller is still there. Where the rule is not to record,
 * screening lets the phone ring and a message call is ended. A phone that cannot speak into calls
 * pauses both.
 */
@Composable
internal fun ScreeningPreview(
    navigator: Navigator,
    preview: PreviewViewModel,
    model: CallViewModel,
    modifier: Modifier = Modifier,
) {
    val view by model.view.collectAsState()
    val canSpeak by preview.canSpeak.collectAsState()
    val names by preview.support.names.collectAsState()
    val front = view.front
    if (front == null) {
        NoCall(modifier)
        return
    }
    val number = front.number
    val caller = number?.let { names[it] }
    val screening = Screening(
        stage = screeningStage(canSpeak, view.recording),
        takeMessage = preview.assisted?.takeMessage == true,
        unknownCaller = number == UNKNOWN_CALLER,
        replies = preview.replies,
        onReply = { preview.replies.add(it) },
        onRingNormally = {
            preview.ringNormally()
            // A portrait belongs to a contact.
            val page = if (caller?.isContact == true) Page.IncomingPortrait else Page.Incoming
            navigator.open(Destination.DuringCall(page, caller?.person))
        },
        onReportSpam = { navigator.open(Page.Blocking) },
        onHangUp = { model.end(front.id) },
        onAnswer = {
            if (front.state == CallState.Ringing) model.answer(front.id)
            navigator.open(Destination.DuringCall(Page.InCall, caller?.person, front.id))
        },
    )
    ScreeningScreen(front, screening, modifier)
}

/** One column on narrow windows; caller, replies and buttons beside the conversation on wide ones. */
@Composable
internal fun ScreeningScreen(call: CallerView, screening: Screening, modifier: Modifier = Modifier) {
    val large = largeText()
    CallSurface(modifier) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val size = CallSize(maxWidth, maxHeight, large)
            val gap = Arrangement.spacedBy(size.gap)
            if (size.wide) {
                Row(Modifier.fillMaxSize().padding(size.padding), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = gap) {
                        ScreeningHeader(call, screening)
                        Column(
                            Modifier.weight(1f).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            ScreeningReplies(screening, size)
                            if (large) ScreeningButtons(screening, size)
                        }
                        if (!large) ScreeningButtons(screening, size)
                    }
                    Conversation(screening, size, Modifier.weight(1f).fillMaxHeight())
                }
            } else if (large) {
                // Large text needs the whole page to scroll.
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(size.padding),
                    verticalArrangement = gap,
                ) {
                    ScreeningHeader(call, screening)
                    Conversation(screening, size, Modifier.fillMaxWidth(), scrolls = false)
                    ScreeningReplies(screening, size)
                    ScreeningButtons(screening, size)
                }
            } else {
                Column(Modifier.fillMaxSize().padding(size.padding), verticalArrangement = gap) {
                    ScreeningHeader(call, screening)
                    Conversation(screening, size, Modifier.weight(1f).fillMaxWidth())
                    ScreeningReplies(screening, size)
                    ScreeningButtons(screening, size)
                }
            }
        }
    }
}
