package dev.smartdialer.feature.calls

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.Avatar
import dev.smartdialer.ui.components.Banner
import dev.smartdialer.ui.components.BannerKind
import dev.smartdialer.ui.components.LoadingShape
import dev.smartdialer.ui.components.TranscriptBubble
import dev.smartdialer.ui.data.ConsentAction
import dev.smartdialer.ui.data.ConsentRule
import dev.smartdialer.ui.data.LocalAppState
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

private val REPLIES = listOf("Who is this?", "Is it urgent?", "I’ll call you back", "Please leave a message")

/** Where the screening conversation stands under the recording rules. */
private enum class Screen { WaitingForYes, Recording, Refused }

/**
 * The assistant talks to the caller while you read along, either screening the call or taking a
 * message. Both follow the recording rules: where everyone must consent, or a rule is unknown,
 * nothing is kept before a clear yes. Without one, screening lets the phone ring and a message call
 * is ended.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScreeningPage(navigator: Navigator, modifier: Modifier = Modifier) {
    val app = LocalAppState.current
    val session = rememberCallSession()
    val caller = session.assisted
    val message = session.takingMessage
    val task = if (message) "Taking a message" else "Screening"
    val recording = Recording(app, session, caller)
    val needsYes = recording.allowed &&
        (recording.decision.level != ConsentRule.One || recording.action == ConsentAction.Ask)
    val stage = when {
        !recording.allowed -> Screen.Refused
        recording.consented -> Screen.Recording
        recording.state.answer == ConsentAnswer.Declined -> Screen.Refused
        needsYes -> Screen.WaitingForYes
        else -> Screen.Recording
    }

    // Where no yes is needed, the opening line is the notice.
    LaunchedEffect(caller, recording.allowed, needsYes, recording.action, recording.state.answer) {
        if (recording.allowed && !needsYes && !recording.consented && recording.state.answer == null) {
            val notice = if (message) "Notice given before taking a message" else "Notice given while screening"
            recording.answer(ConsentAnswer.Told, notice, atSeconds = 1)
        }
    }

    val opening = when {
        message && !recording.allowed -> "Hi, I can’t take your call."
        message && needsYes ->
            "Hi, I can’t take your call. May I record and transcribe a message? Please say yes or no."
        message -> "Hi, I can’t take your call. Your message is recorded and transcribed. Please say it now."
        !recording.allowed -> "Hi, this call is being screened. I won’t record it."
        needsYes -> "Hi, this call is being screened. May I record and transcribe it? Please say yes or no."
        else -> "Hi, this call is being screened, recorded and transcribed. Who’s calling, and why?"
    }
    val theirLine =
        if (caller == UNKNOWN_CALLER) "I’m outside with a delivery, where should I leave it?"
        else "No rush. Ring me when you get a minute."

    val hangUp = {
        recording.end()
        navigator.open(Page.AfterCall)
    }
    val answer = {
        app.person = caller
        navigator.open(Page.InCall)
    }
    val ringNormally = {
        session.handedBack = caller
        app.person = caller
        navigator.open(if (isBareNumber(caller)) Page.Incoming else Page.IncomingPortrait)
    }

    val header: @Composable (CallSize) -> Unit = {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Avatar(caller)
            Column(Modifier.weight(1f)) {
                Text(
                    caller,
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
                    Text(
                        if (stage == Screen.Recording) "$task · 0:14 · Recording" else "$task · 0:14",
                        style = MaterialTheme.typography.bodyMedium, color = muted,
                    )
                }
            }
        }
    }

    val conversation: @Composable (CallSize, Modifier) -> Unit = { size, area ->
        val scroll = rememberScrollState()
        LaunchedEffect(session.screeningReplies.size, stage, scroll.maxValue) { scroll.animateScrollTo(scroll.maxValue) }
        Column(area.verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TranscriptBubble(opening, fromMe = true, modifier = Modifier.fillMaxWidth())
            when (stage) {
                Screen.WaitingForYes -> {
                    ConsentStatus(
                        "Not recording yet", "Waiting for a clear yes. Nothing is saved.", size,
                        icon = Icons.Rounded.MicOff,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActionButton(
                            "No clear yes", recording::decline, Modifier.weight(1f), icon = Icons.Rounded.Close,
                        )
                        ActionButton(
                            "They agreed",
                            {
                                recording.answer(
                                    ConsentAnswer.Agreed, "Asked while screening; they agreed", atSeconds = 6,
                                )
                            },
                            Modifier.weight(1f), icon = Icons.Rounded.Check, style = ActionStyle.Filled,
                        )
                    }
                    Listening("Listening for a yes")
                }

                Screen.Recording -> {
                    TranscriptBubble(theirLine, fromMe = false, modifier = Modifier.fillMaxWidth())
                    session.screeningReplies.forEach {
                        TranscriptBubble(it, fromMe = true, modifier = Modifier.fillMaxWidth())
                    }
                    Listening("Listening")
                }

                Screen.Refused -> {
                    val refusal = when {
                        message -> "I can’t record a message. Please send a text or call back. Goodbye."
                        recording.allowed -> "I won’t record this call."
                        else -> null
                    }
                    if (refusal != null) {
                        TranscriptBubble(refusal, fromMe = true, modifier = Modifier.fillMaxWidth())
                    }
                    val reason = if (recording.allowed) "No clear yes." else "${recording.decision.why}."
                    val outcome =
                        if (message) "Nothing is recorded. Only that this call came and was declined is kept."
                        else "Not recording or transcribing. Screening stops and the phone rings normally."
                    Banner("$reason $outcome", Icons.Rounded.MicOff, kind = BannerKind.Warning)
                    if (!message) {
                        ActionButton(
                            "Ring normally", ringNormally, Modifier.fillMaxWidth(),
                            icon = Icons.Rounded.RingVolume, style = ActionStyle.Filled, size = ActionSize.Medium,
                        )
                    }
                }
            }
        }
    }

    // Replies belong to a conversation, so they wait until there is one.
    val replies: @Composable (CallSize) -> Unit = { size ->
        val chips: @Composable () -> Unit = {
            if (stage == Screen.Recording && !message) {
                REPLIES.forEach { reply ->
                    AssistChip(onClick = { session.screeningReplies.add(reply) }, label = { Text(reply) })
                }
            }
            AssistChip(onClick = { navigator.open(Page.Blocking) }, label = { Text("Report spam") })
        }
        if (size.short && !size.wide) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) { chips() }
        } else {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { chips() }
        }
    }

    val buttons: @Composable (CallSize) -> Unit = { size ->
        val buttonSize = if (size.short) ActionSize.Medium else ActionSize.Large
        // A refused message call has only one way on.
        val ending = message && stage == Screen.Refused
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionButton(
                if (ending) "End call" else "Hang up", hangUp, Modifier.weight(1f),
                icon = Icons.Rounded.CallEnd, style = ActionStyle.End, size = buttonSize,
            )
            if (!ending) {
                ActionButton(
                    "Answer", answer, Modifier.weight(1f),
                    icon = Icons.Rounded.Call, style = ActionStyle.Call, size = buttonSize,
                )
            }
        }
    }

    CallSurface(modifier) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val size = CallSize(maxWidth, maxHeight)
            if (size.wide) {
                // Caller and replies on the left, the transcript on the right.
                Row(Modifier.fillMaxSize().padding(size.padding), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Column(
                        Modifier.weight(1f).fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(size.gap),
                    ) {
                        header(size)
                        Column(
                            Modifier.weight(1f).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.Center,
                        ) { replies(size) }
                        buttons(size)
                    }
                    conversation(size, Modifier.weight(1f).fillMaxHeight())
                }
            } else {
                Column(Modifier.fillMaxSize().padding(size.padding), verticalArrangement = Arrangement.spacedBy(size.gap)) {
                    header(size)
                    conversation(size, Modifier.weight(1f).fillMaxWidth())
                    replies(size)
                    buttons(size)
                }
            }
        }
    }
}

@Composable
private fun Listening(label: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        LoadingShape(size = 32.dp)
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
