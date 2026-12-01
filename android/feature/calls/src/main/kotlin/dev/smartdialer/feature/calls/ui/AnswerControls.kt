package dev.smartdialer.feature.calls.ui

import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material.icons.rounded.Voicemail
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import dev.smartdialer.feature.calls.R
import dev.smartdialer.model.AnswerStyle
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle

private const val TAG = "SmartDialerAnswer"

/** What the buttons of a ringing screen do. */
internal class Answers(
    val onAnswer: () -> Unit,
    val onDecline: () -> Unit,
    val onScreen: () -> Unit,
    val onTakeMessage: () -> Unit,
    val onReply: () -> Unit,
)

/**
 * Screen, Take message and Reply above the answer control. [above] sits on top of them. With large
 * text each button has a row of its own, so that no label is cut off.
 */
@Composable
internal fun AnswerControls(
    style: AnswerStyle,
    size: CallSize,
    answers: Answers,
    touchBlocked: Boolean = false,
    above: @Composable () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (size.short) 4.dp else 12.dp),
    ) {
        above()
        // Icons are left out where three buttons side by side have no room for icon and label.
        val column = if (size.wide) min((size.width - 56.dp) / 2, 420.dp) else min(size.width - 32.dp, 480.dp)
        val roomy = size.largeText || (column - 16.dp) / 3 >= 168.dp
        val extraSize = if (size.short) ActionSize.Small else ActionSize.Medium
        ButtonGroup(stacked = size.largeText) { each ->
            fun icon(icon: ImageVector) = icon.takeIf { roomy }
            ActionButton(
                stringResource(R.string.calls_incoming_screen),
                answers.onScreen,
                each,
                icon = icon(Icons.Rounded.SupportAgent),
                size = extraSize,
            )
            ActionButton(
                stringResource(R.string.calls_incoming_take_message),
                answers.onTakeMessage,
                each,
                icon = icon(Icons.Rounded.Voicemail),
                size = extraSize,
            )
            ActionButton(
                stringResource(R.string.calls_incoming_reply),
                answers.onReply,
                each,
                icon = icon(Icons.AutoMirrored.Rounded.Chat),
                size = extraSize,
            )
        }
        if (style == AnswerStyle.Tap) {
            val buttonSize = if (size.short) ActionSize.Medium else ActionSize.Large
            ButtonGroup(stacked = size.largeText) { each ->
                ActionButton(
                    stringResource(R.string.calls_incoming_decline),
                    answers.onDecline,
                    each,
                    icon = Icons.Rounded.CallEnd,
                    style = ActionStyle.End,
                    size = buttonSize,
                )
                val press = remember { FreshKeyPress() }
                ActionButton(
                    stringResource(R.string.calls_incoming_answer),
                    {
                        Log.i(TAG, "Answer: the button was pressed")
                        answers.onAnswer()
                    },
                    each.freshKeysOnly(press),
                    icon = Icons.Rounded.Call,
                    style = ActionStyle.Call,
                    size = buttonSize,
                )
            }
        } else {
            SwipeToAnswer(
                onAnswer = answers.onAnswer,
                onDecline = answers.onDecline,
                short = size.short,
                touchBlocked = touchBlocked,
            )
        }
    }
}

/** Buttons side by side with equal widths, or one under another when [stacked]. */
@Composable
internal fun ButtonGroup(stacked: Boolean, content: @Composable (Modifier) -> Unit) {
    if (stacked) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            content(Modifier.fillMaxWidth())
        }
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            content(Modifier.weight(1f))
        }
    }
}
