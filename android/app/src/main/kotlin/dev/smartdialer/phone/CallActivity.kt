package dev.smartdialer.phone

import android.os.Bundle
import android.os.SystemClock
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.VideoProfile
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.smartdialer.designsystem.SmartDialerTheme
import dev.smartdialer.designsystem.ThemeSettings
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.Avatar
import dev.smartdialer.ui.components.ToggleControl
import dev.smartdialer.ui.data.clock
import kotlinx.coroutines.delay

/** The screen for real calls. It shows over the lock screen and closes when no call is left. */
class CallActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        setContent {
            SmartDialerTheme(ThemeSettings()) {
                val front = LiveCalls.front
                LaunchedEffect(front == null) { if (front == null) finishAndRemoveTask() }
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainer) {
                    if (front != null) CallScreen(front, others = LiveCalls.calls.size - 1)
                }
            }
        }
    }
}

@Composable
private fun CallScreen(current: LiveCall, others: Int) {
    val call = current.call
    val ringing = current.state == Call.STATE_RINGING
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(24.dp))
            Text(
                status(current),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                current.caller,
                Modifier.padding(top = 4.dp).semantics { heading() },
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            Avatar(current.caller, size = 160.dp, shaped = true)
            if (others > 0) {
                Text(
                    if (others == 1) "1 other call" else "$others other calls",
                    Modifier.padding(top = 24.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        Column(
            Modifier.widthIn(max = 480.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (ringing) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionButton(
                        "Decline", { call.reject(Call.REJECT_REASON_DECLINED) }, Modifier.weight(1f),
                        icon = Icons.Rounded.CallEnd, style = ActionStyle.End, size = ActionSize.Large,
                    )
                    ActionButton(
                        "Answer", { call.answer(VideoProfile.STATE_AUDIO_ONLY) }, Modifier.weight(1f),
                        icon = Icons.Rounded.Call, style = ActionStyle.Call, size = ActionSize.Large,
                    )
                }
            } else {
                Controls(current)
                ActionButton(
                    "End call", { call.disconnect() }, Modifier.fillMaxWidth(),
                    icon = Icons.Rounded.CallEnd, style = ActionStyle.End, size = ActionSize.Large,
                )
            }
        }
    }
}

// setAudioRoute is deprecated from Android 14, but it also covers Android 13.
@Suppress("DEPRECATION")
@Composable
private fun Controls(current: LiveCall) {
    val audio = LiveCalls.audio
    val muted = audio?.isMuted == true
    val speaker = audio?.route == CallAudioState.ROUTE_SPEAKER
    val held = current.state == Call.STATE_HOLDING
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ToggleControl(
            Icons.Rounded.MicOff, "Mute", muted,
            { LiveCalls.service?.setMuted(!muted) }, Modifier.weight(1f),
        )
        ToggleControl(
            Icons.AutoMirrored.Rounded.VolumeUp, "Speaker", speaker,
            {
                val route = if (speaker) CallAudioState.ROUTE_WIRED_OR_EARPIECE else CallAudioState.ROUTE_SPEAKER
                LiveCalls.service?.setAudioRoute(route)
            },
            Modifier.weight(1f),
        )
        ToggleControl(
            Icons.Rounded.Pause, "Hold", held,
            { if (held) current.call.unhold() else current.call.hold() }, Modifier.weight(1f),
            enabled = held || current.details.can(Call.Details.CAPABILITY_HOLD),
        )
    }
}

/** What the call is doing, with its length once connected. */
@Composable
private fun status(current: LiveCall): String {
    val connected = current.details.connectTimeMillis
    var seconds by remember(connected) { mutableLongStateOf(0L) }
    LaunchedEffect(connected) {
        while (connected > 0) {
            // The connect time is wall-clock time; count from it with the steady clock.
            val start = SystemClock.elapsedRealtime() - (System.currentTimeMillis() - connected)
            seconds = ((SystemClock.elapsedRealtime() - start) / 1000).coerceAtLeast(0)
            delay(1000)
        }
    }
    return when (current.state) {
        Call.STATE_RINGING -> "Incoming call"
        Call.STATE_DIALING, Call.STATE_CONNECTING -> "Calling…"
        Call.STATE_ACTIVE -> "On call · ${clock(seconds.toInt())}"
        Call.STATE_HOLDING -> "On hold"
        Call.STATE_SELECT_PHONE_ACCOUNT -> "Needs a SIM choice, which this app can’t show yet"
        else -> "Ending call"
    }
}
