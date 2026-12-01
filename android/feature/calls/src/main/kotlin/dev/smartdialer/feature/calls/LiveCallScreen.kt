package dev.smartdialer.feature.calls

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.smartdialer.designsystem.SmartDialerTheme
import dev.smartdialer.designsystem.ThemeMode
import dev.smartdialer.designsystem.ThemeSettings
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.domain.telecom.TelecomGateway
import dev.smartdialer.feature.calls.state.CallSupport
import dev.smartdialer.feature.calls.state.CallViewModel
import dev.smartdialer.feature.calls.ui.CallAppearance
import dev.smartdialer.feature.calls.ui.CallExtras
import dev.smartdialer.feature.calls.ui.CallScreens
import dev.smartdialer.feature.calls.ui.CallSurface
import dev.smartdialer.feature.calls.ui.CallerArtwork
import dev.smartdialer.feature.calls.ui.IncomingExtras
import dev.smartdialer.feature.calls.ui.LocalCallClock
import dev.smartdialer.model.AnswerStyle
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.InCallLayout
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The screen for the real calls of [gateway]: whichever call screen fits them now, and nothing when
 * there is none. What the app cannot do on real calls yet says so, and recording stays unavailable:
 * nothing is recorded and no notice is spoken. [spam] holds the calls that screening marked as
 * likely spam; pass the same flow for as long as the screen is shown.
 */
@Composable
fun LiveCallScreen(
    gateway: TelecomGateway,
    time: TimeSource,
    modifier: Modifier = Modifier,
    answerStyle: AnswerStyle = AnswerStyle.Swipe,
    inCallLayout: InCallLayout = InCallLayout.FourAcross,
    spam: StateFlow<Set<CallId>> = LocalLiveCallSupport.current?.support?.spam ?: NO_SPAM,
    /** Keeps the page clear of the system bars. Left out where a portrait fills the screen. */
    insets: Modifier = Modifier,
) {
    val live = LocalLiveCallSupport.current ?: remember { LiveCallSupport() }
    val model = viewModel(key = "calls/live") {
        CallViewModel(gateway, CallSupport(live.support.names, live.support.recorder, spam))
    }
    val view by model.view.collectAsState()
    val callers by live.callers.collectAsState()
    val covered by live.touchBlocked.collectAsState()
    var keypad by rememberSaveable { mutableStateOf(false) }
    val ringing = view.front?.state == CallState.Ringing
    // A ringing call takes the screen from the keypad.
    LaunchedEffect(ringing) { if (ringing) keypad = false }
    BackHandler(enabled = keypad && !ringing) { keypad = false }
    // A call that is or may be a callback after an emergency is answered by any touch.
    val callback = gateway.calls.collectAsState().value
        .any { it.id == view.front?.id && it.emergencyCallback }
    val shown = liveExtras(view.front?.let { callers[it.id] }, ringing, covered && !callback)
    CompositionLocalProvider(LocalCallClock provides time) {
        val screens: @Composable (Modifier) -> Unit = { place ->
            CallScreens(
                view,
                model,
                CallAppearance(answerStyle, inCallLayout),
                keypad,
                onKeypad = { keypad = it },
                modifier = place,
                extras = shown,
            )
        }
        // A portrait that fills the screen is always shown in a dark theme.
        if (shown.incoming.artwork != null) {
            SmartDialerTheme(ThemeSettings(mode = ThemeMode.Dark)) { screens(modifier) }
        } else {
            screens(modifier.then(insets))
        }
    }
}

private val NO_SPAM: StateFlow<Set<CallId>> = MutableStateFlow(emptySet())

/** What the call screens show for [caller] beyond the phone's own facts. */
internal fun liveExtras(caller: LiveCaller?, ringing: Boolean, covered: Boolean): CallExtras {
    val picture = caller?.picture
    val fills = ringing && picture != null && picture.portrait.fullScreen
    // Smaller, in place of the avatar: a portrait that does not fill the screen, or one kept on.
    val small = picture?.takeIf { if (ringing) !fills else it.portrait.keepDuringCall }
    return CallExtras(
        picture = small,
        incoming = IncomingExtras(
            signals = caller?.signals,
            artwork = if (fills) CallerArtwork(picture.portrait, picture.name, null, picture.draw) else null,
            touchBlocked = ringing && covered,
        ),
    )
}

/** Says that there is no call, on a call page opened without one. */
@Composable
internal fun NoCall(modifier: Modifier = Modifier) {
    CallSurface(modifier) {
        Box(contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.calls_no_call), style = MaterialTheme.typography.titleLarge)
        }
    }
}
