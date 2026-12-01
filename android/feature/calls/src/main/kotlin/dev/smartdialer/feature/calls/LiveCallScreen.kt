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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.domain.telecom.TelecomGateway
import dev.smartdialer.feature.calls.state.CallSupport
import dev.smartdialer.feature.calls.state.CallViewModel
import dev.smartdialer.feature.calls.ui.CallAppearance
import dev.smartdialer.feature.calls.ui.CallScreens
import dev.smartdialer.feature.calls.ui.CallSurface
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
    spam: StateFlow<Set<CallId>> = NO_SPAM,
) {
    val model = viewModel(key = "calls/live") { CallViewModel(gateway, CallSupport(spam = spam)) }
    val view by model.view.collectAsState()
    var keypad by rememberSaveable { mutableStateOf(false) }
    val ringing = view.front?.state == CallState.Ringing
    // A ringing call takes the screen from the keypad.
    LaunchedEffect(ringing) { if (ringing) keypad = false }
    BackHandler(enabled = keypad && !ringing) { keypad = false }
    CompositionLocalProvider(LocalCallClock provides time) {
        CallScreens(
            view,
            model,
            CallAppearance(answerStyle, inCallLayout),
            keypad,
            onKeypad = { keypad = it },
            modifier = modifier,
        )
    }
}

private val NO_SPAM: StateFlow<Set<CallId>> = MutableStateFlow(emptySet())

/** Says that there is no call, on a call page opened without one. */
@Composable
internal fun NoCall(modifier: Modifier = Modifier) {
    CallSurface(modifier) {
        Box(contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.calls_no_call), style = MaterialTheme.typography.titleLarge)
        }
    }
}
