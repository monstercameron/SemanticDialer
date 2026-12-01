// What call audio needs to know about the real calls, and the microphone switch it may use.

package dev.smartdialer.recording

import dev.smartdialer.domain.telecom.membersOf
import dev.smartdialer.model.AudioRouteKind
import dev.smartdialer.model.CallAudio
import dev.smartdialer.model.CallBearer
import dev.smartdialer.model.CallState
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.platform.audio.AudioCall
import dev.smartdialer.platform.audio.CallOutput
import dev.smartdialer.platform.audio.LiveAudioCalls
import dev.smartdialer.platform.audio.MicrophoneMute
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** Where the call is heard. Before Android has said, nothing is proven for it. */
internal fun callOutput(audio: CallAudio): CallOutput = when (audio.route?.kind) {
    AudioRouteKind.Earpiece -> CallOutput.Earpiece
    AudioRouteKind.Speaker -> CallOutput.Speaker
    AudioRouteKind.WiredHeadset -> CallOutput.WiredHeadset
    AudioRouteKind.Bluetooth -> CallOutput.Bluetooth
    AudioRouteKind.Other, null -> CallOutput.Other
}

/**
 * The calls as audio sees them: a conference once, with calls that are over left out. A conference
 * with an emergency call in it is an emergency call.
 */
internal fun audioCalls(calls: List<PhoneCall>, audio: CallAudio, emergency: (PhoneCall) -> Boolean): List<AudioCall> {
    val ids = calls.map { it.id }.toSet()
    return calls
        .filter { it.parent == null || it.parent !in ids }
        .filter { it.state != CallState.Disconnected }
        .map { call ->
            val members = if (call.isConference) membersOf(call, calls) else emptyList()
            AudioCall(
                id = call.id,
                connected = call.state == CallState.Active,
                held = call.state == CallState.Holding,
                emergency = (members + call).any(emergency),
                output = callOutput(audio),
                // A conference whose calls differ in either has no one answer.
                account = (members + call).map { it.sim }.distinct().singleOrNull()?.value,
                bearer = (members + call).map { it.bearer }.distinct().singleOrNull() ?: CallBearer.Unknown,
                device = audio.device,
            )
        }
}

/**
 * [LiveAudioCalls] from the phone's calls. Give it a [scope] that collects on the thread a change
 * arrives on, so that audio never acts on an older list than the screens show.
 */
internal class AppAudioCalls(
    phoneCalls: StateFlow<List<PhoneCall>>,
    audio: StateFlow<CallAudio>,
    emergency: (PhoneCall) -> Boolean,
    scope: CoroutineScope,
) : LiveAudioCalls {
    override val calls: StateFlow<List<AudioCall>> =
        combine(phoneCalls, audio) { all, heard -> audioCalls(all, heard, emergency) }
            .stateIn(scope, SharingStarted.Eagerly, audioCalls(phoneCalls.value, audio.value, emergency))
}

/** The phone's mute switch for the current calls. */
internal class CallMute(private val audio: StateFlow<CallAudio>, private val set: (Boolean) -> Unit) :
    MicrophoneMute {
    override val muted: Boolean get() = audio.value.muted

    override fun setMuted(muted: Boolean) = set(muted)
}
