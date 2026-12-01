package dev.smartdialer.feature.calls

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.data.AnswerStyle
import dev.smartdialer.ui.data.InCallLayout
import kotlinx.coroutines.delay

// The designed call screens for real calls. They take plain data and callbacks and show only what
// they are given. The preview pages draw the same layouts with sample data.

/** What a button that does nothing yet says. */
internal const val NOT_ENABLED = "Not enabled yet"

enum class RouteKind { Phone, Wired, Speaker, Bluetooth }

/** One place the call's sound can go. */
@Immutable
data class AudioRoute(val kind: RouteKind, val label: String, val detail: String? = null, val selected: Boolean = false)

/** A call named in a list. An empty [avatarName] draws the unnamed person picture. */
@Immutable
data class ListedCall(val name: String, val status: String, val avatarName: String = name)

/** What is known about a ringing caller. A line that is null is left out. */
@Immutable
data class RingingCall(
    val status: String,
    val name: String,
    val avatarName: String = name,
    val detail: String? = null,
    val place: String? = null,
    val otherCalls: String? = null,
)

/** One call in progress. [participants] lists who is in it when it is a conference. */
@Immutable
data class OngoingCallState(
    val status: String,
    val name: String,
    val avatarName: String = name,
    val muted: Boolean = false,
    val speaker: Boolean = false,
    val held: Boolean = false,
    val holdEnabled: Boolean = false,
    val participants: List<ListedCall> = emptyList(),
)

/** More than one call: the one in front and the [others]. */
@Immutable
data class SeveralCallsState(
    val status: String,
    val name: String,
    val avatarName: String = name,
    val dialing: Boolean = false,
    val groupTitle: String,
    val others: List<ListedCall>,
    val muted: Boolean = false,
    val canSwap: Boolean = false,
    val canMerge: Boolean = false,
)

/** A ringing call from a caller without a portrait. Screen, Take message and Reply come later. */
@Composable
fun IncomingCallScreen(
    call: RingingCall,
    answerStyle: AnswerStyle,
    onAnswer: () -> Unit,
    onDecline: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val notice = rememberNotice()
    CallSurface(modifier) {
        CallLayout(
            caller = { size ->
                UnknownCaller(size, call.status, call.name, call.detail, call.avatarName) {
                    call.place?.let { CallerPlaceText(it) }
                }
                call.otherCalls?.let { CallerLine(it, Modifier.padding(top = size.gap)) }
            },
            controls = {},
            pinned = { size ->
                AnswerControls(
                    answerStyle,
                    size,
                    onAnswer = onAnswer,
                    onDecline = onDecline,
                    onScreen = notice::show,
                    onTakeMessage = notice::show,
                    onReply = notice::show,
                ) { NoticeLine(notice) }
            },
        )
    }
}

/** One call in progress, with all eight controls. Record, Add call, Type to speak and Note come later. */
@Composable
fun OngoingCallScreen(
    call: OngoingCallState,
    onKeypad: () -> Unit,
    onMute: () -> Unit,
    onSpeaker: () -> Unit,
    onHold: () -> Unit,
    onEnd: () -> Unit,
    modifier: Modifier = Modifier,
    layout: InCallLayout = InCallLayout.FourAcross,
) {
    val notice = rememberNotice()
    CallSurface(modifier) {
        OngoingCall(
            status = call.status,
            name = call.name,
            avatarName = call.avatarName,
            controls = inCallControls(
                ControlStates(
                    muted = call.muted,
                    speaker = call.speaker,
                    held = call.held,
                    holdEnabled = call.holdEnabled,
                ),
                onKeypad = onKeypad,
                onMute = onMute,
                onSpeaker = onSpeaker,
                onHold = onHold,
                notYet = notice::show,
            ),
            layout = layout,
            onEnd = onEnd,
            below = { if (call.participants.isNotEmpty()) CallList("In this call", call.participants) },
            pinnedAbove = { NoticeLine(notice) },
        )
    }
}

/** The keypad over a call in progress. */
@Composable
fun CallKeypadScreen(
    status: String,
    name: String,
    typed: String,
    routes: List<AudioRoute>,
    onKey: (Char) -> Unit,
    onRoute: (RouteKind) -> Unit,
    onHide: () -> Unit,
    onEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    CallSurface(modifier) {
        CallKeypad(status, typed.takeLast(TONES_SHOWN).ifEmpty { name }, onKey, routes, onRoute, onHide, onEnd)
    }
}

/**
 * The two-calls screen. It has no Mute control by design, so a muted microphone gets a button to
 * turn it back on rather than staying stuck.
 */
@Composable
fun SeveralCallsScreen(
    calls: SeveralCallsState,
    onSwap: () -> Unit,
    onMerge: () -> Unit,
    onKeypad: () -> Unit,
    onUnmute: () -> Unit,
    onEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    CallSurface(modifier) {
        TwoCalls(
            status = calls.status,
            dialing = calls.dialing,
            title = calls.name,
            avatarName = calls.avatarName,
            groupTitle = calls.groupTitle,
            listed = calls.others,
            merged = false,
            swapEnabled = calls.canSwap,
            mergeEnabled = calls.canMerge,
            onSwap = onSwap,
            onMerge = onMerge,
            onKeypad = onKeypad,
            onEnd = onEnd,
            below = {
                if (calls.muted) {
                    ActionButton(
                        "Muted · Unmute",
                        onUnmute,
                        Modifier.fillMaxWidth(),
                        icon = Icons.Rounded.MicOff,
                        size = ActionSize.Small,
                    )
                }
            },
        )
    }
}

/** A short message on the call screen itself, which also shows over the lock screen. */
private class Notice {
    var taps by mutableIntStateOf(0)
        private set
    var visible by mutableStateOf(false)

    fun show() {
        taps++
    }
}

@Composable
private fun rememberNotice(): Notice {
    val notice = remember { Notice() }
    LaunchedEffect(notice.taps) {
        if (notice.taps > 0) {
            notice.visible = true
            delay(2500)
            notice.visible = false
        }
    }
    return notice
}

/** Keeps its height when empty, so no button moves under a finger when the message appears. */
@Composable
private fun NoticeLine(notice: Notice) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = if (notice.visible) colors.inverseSurface else Color.Transparent,
            contentColor = colors.inverseOnSurface,
        ) {
            Text(
                if (notice.visible) NOT_ENABLED else "",
                Modifier
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}
