package dev.smartdialer.feature.calls.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.smartdialer.feature.calls.state.CallerView
import dev.smartdialer.model.RttSession

/** Whether the real-time text page stands for the call screens now, and the way in and out of it. */
internal class TextPage(val isShown: Boolean, val open: () -> Unit, val close: () -> Unit)

/**
 * The text page of the [front] call. It opens by itself when text starts on a call, once, and closes
 * for a ringing call, which needs the screen.
 */
@Composable
internal fun rememberTextPage(front: CallerView?, rtt: RttSession, ringing: Boolean): TextPage {
    // The call whose text page is open, and the call it has opened by itself for.
    var openFor by rememberSaveable { mutableStateOf<String?>(null) }
    var startedFor by rememberSaveable { mutableStateOf<String?>(null) }
    val id = front?.id?.value
    LaunchedEffect(id, rtt.active, ringing) {
        when {
            ringing || id == null -> openFor = null

            !rtt.active -> if (startedFor == id) startedFor = null

            startedFor != id -> {
                startedFor = id
                openFor = id
            }
        }
    }
    val shown = !ringing && id != null && openFor == id && (rtt.active || rtt.lines.isNotEmpty())
    BackHandler(enabled = shown) { openFor = null }
    return TextPage(shown, open = { openFor = id }, close = { openFor = null })
}
