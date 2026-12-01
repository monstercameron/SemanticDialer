package dev.smartdialer.phone

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import dev.smartdialer.feature.calls.CallKeypadScreen
import dev.smartdialer.feature.calls.IncomingCallScreen
import dev.smartdialer.feature.calls.ListedCall
import dev.smartdialer.feature.calls.OngoingCallScreen
import dev.smartdialer.feature.calls.OngoingCallState
import dev.smartdialer.feature.calls.RingingCall
import dev.smartdialer.feature.calls.SeveralCallsScreen
import dev.smartdialer.feature.calls.SeveralCallsState
import dev.smartdialer.ui.data.AnswerStyle
import dev.smartdialer.ui.data.InCallLayout
import kotlinx.coroutines.delay

/**
 * Draws the designed call screen that fits the calls Android reports. Everything shown comes from
 * those calls; there are no names or pictures without contacts access.
 */
@Composable
internal fun RealCallScreen(
    front: LiveCall,
    modifier: Modifier = Modifier,
    answerStyle: AnswerStyle = AnswerStyle.Swipe,
    inCallLayout: InCallLayout = InCallLayout.FourAcross,
) {
    var keypad by rememberSaveable { mutableStateOf(false) }
    val ringing = front.state == Call.STATE_RINGING
    // A ringing call takes the screen from the keypad.
    LaunchedEffect(ringing) { if (ringing) keypad = false }
    BackHandler(enabled = keypad && !ringing) { keypad = false }
    val others = LiveCalls.separate.filter { it !== front && !isOver(it.state) }
    when {
        // Keyed, so a half-swiped handle never carries over to another caller.
        ringing -> key(front) { Ringing(front, others.size, answerStyle, modifier) }

        front.state == Call.STATE_SELECT_PHONE_ACCOUNT -> key(front) { SimChoice(front, modifier) }

        keypad -> Keypad(front, { keypad = false }, modifier)

        others.isEmpty() -> Ongoing(front, inCallLayout, { keypad = true }, modifier)

        else -> Several(front, others, { keypad = true }, modifier)
    }
}

@Composable
private fun Ringing(current: LiveCall, others: Int, answerStyle: AnswerStyle, modifier: Modifier) {
    val call = current.call
    IncomingCallScreen(
        RingingCall(
            status = withDetail(callStatus(current.state, null), simLabel(current.details.accountHandle)),
            name = current.caller,
            avatarName = avatarName(current.caller),
            detail = verificationText(current.details.callerNumberVerificationStatus),
            place = regionGuess(current.number),
            otherCalls = when (others) {
                0 -> null
                1 -> "1 other call"
                else -> "$others other calls"
            },
        ),
        answerStyle,
        onAnswer = { call.answer(VideoProfile.STATE_AUDIO_ONLY) },
        onDecline = { call.reject(Call.REJECT_REASON_DECLINED) },
        modifier = modifier,
    )
}

@Composable
private fun Ongoing(current: LiveCall, layout: InCallLayout, onKeypad: () -> Unit, modifier: Modifier) {
    val call = current.call
    val audio = LiveCalls.audio
    val muted = audio?.isMuted == true
    val held = current.state == Call.STATE_HOLDING
    val status = callStatus(current.state, secondsSince(current.details.connectTimeMillis))
    OngoingCallScreen(
        OngoingCallState(
            status = withDetail(status, simLabel(current.details.accountHandle)),
            name = current.caller,
            avatarName = avatarName(current.caller),
            muted = muted,
            speaker = audio?.route == CallAudioState.ROUTE_SPEAKER,
            held = held,
            holdEnabled = held || current.details.can(Call.Details.CAPABILITY_HOLD),
            participants = LiveCalls.membersOf(current).map {
                key(it) { listed(it) }
            },
        ),
        onKeypad = onKeypad,
        onMute = { LiveCalls.service?.setMuted(!muted) },
        onSpeaker = LiveCalls::toggleSpeaker,
        onHold = { if (held) call.unhold() else call.hold() },
        onEnd = { call.disconnect() },
        modifier = modifier,
        layout = layout,
    )
}

@Composable
private fun Keypad(current: LiveCall, onHide: () -> Unit, modifier: Modifier) {
    val audio = LiveCalls.audio
    CallKeypadScreen(
        status = callStatus(current.state, secondsSince(current.details.connectTimeMillis)),
        name = current.caller,
        typed = current.typed,
        routes = if (audio == null) emptyList() else audioRoutes(audio.supportedRouteMask, audio.route),
        onKey = current::sendTone,
        onRoute = { LiveCalls.setRoute(routeOf(it)) },
        onHide = onHide,
        onEnd = { current.call.disconnect() },
        modifier = modifier,
    )
}

@Composable
private fun Several(front: LiveCall, others: List<LiveCall>, onKeypad: () -> Unit, modifier: Modifier) {
    val held = others.firstOrNull { it.state == Call.STATE_HOLDING }
    val joinable = others.firstOrNull { it.call in front.conferenceable }
    val mergesConference = front.details.can(Call.Details.CAPABILITY_MERGE_CONFERENCE)
    val swapsConference = front.details.can(Call.Details.CAPABILITY_SWAP_CONFERENCE)
    val status = callStatus(front.state, secondsSince(front.details.connectTimeMillis))
    SeveralCallsScreen(
        SeveralCallsState(
            status = withDetail(status, simLabel(front.details.accountHandle)),
            name = front.caller,
            avatarName = avatarName(front.caller),
            dialing = front.state == Call.STATE_DIALING || front.state == Call.STATE_CONNECTING,
            groupTitle = if (others.all { it.state == Call.STATE_HOLDING }) "On hold" else "Other calls",
            others = others.map { key(it) { listed(it) } },
            muted = LiveCalls.audio?.isMuted == true,
            canSwap = canSwap(front.state, held != null, swapsConference),
            canMerge = joinable != null || mergesConference,
        ),
        // Taking a held call off hold makes Android hold the one in front.
        onSwap = { if (held != null) held.call.unhold() else front.call.swapConference() },
        onMerge = {
            if (joinable != null) front.call.conference(joinable.call) else front.call.mergeConference()
        },
        onKeypad = onKeypad,
        onUnmute = { LiveCalls.service?.setMuted(false) },
        onEnd = { front.call.disconnect() },
        modifier = modifier,
    )
}

@Composable
private fun listed(other: LiveCall) = ListedCall(
    other.caller,
    listedStatus(other.state, secondsSince(other.details.connectTimeMillis)),
    avatarName(other.caller),
)

/** The seconds since [connected], counting up, or null for a call that has not connected. */
@Composable
private fun secondsSince(connected: Long): Int? {
    var seconds by remember(connected) {
        mutableLongStateOf(((System.currentTimeMillis() - connected) / 1000).coerceAtLeast(0))
    }
    LaunchedEffect(connected) {
        if (connected <= 0) return@LaunchedEffect
        // The connect time is wall-clock time; count from it with the steady clock.
        val start = SystemClock.elapsedRealtime() - (System.currentTimeMillis() - connected)
        while (true) {
            seconds = ((SystemClock.elapsedRealtime() - start) / 1000).coerceAtLeast(0)
            delay(1000)
        }
    }
    return if (connected > 0) seconds.toInt() else null
}

@Composable
private fun simLabel(account: PhoneAccountHandle?): String? {
    val context = LocalContext.current
    return remember(account) { account?.let { readSimLabel(context, it) } }
}

/** The calling SIM's name, if Android gives it without any permission; otherwise nothing. */
@SuppressLint("MissingPermission")
private fun readSimLabel(context: Context, account: PhoneAccountHandle): String? = try {
    context.getSystemService(TelecomManager::class.java)?.getPhoneAccount(account)
        ?.takeIf { it.hasCapabilities(PhoneAccount.CAPABILITY_SIM_SUBSCRIPTION) }
        ?.label?.toString()?.takeIf { it.isNotBlank() }
} catch (refused: SecurityException) {
    null
}
