package dev.smartdialer.feature.everyday

import dev.smartdialer.domain.telecom.ActionRefusal
import dev.smartdialer.domain.telecom.ActionResult
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.domain.telecom.KeypadState
import dev.smartdialer.domain.telecom.PlaceBlocker
import dev.smartdialer.domain.telecom.PlaceResult
import dev.smartdialer.domain.telecom.RttBlocker
import dev.smartdialer.domain.telecom.RttResult
import dev.smartdialer.domain.telecom.TelecomEvent
import dev.smartdialer.domain.telecom.TelecomGateway
import dev.smartdialer.domain.telecom.VideoBlocker
import dev.smartdialer.domain.telecom.VideoResult
import dev.smartdialer.domain.telecom.VoicemailResult
import dev.smartdialer.model.AudioRouteId
import dev.smartdialer.model.CallAudio
import dev.smartdialer.model.CallDirection
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Sim
import dev.smartdialer.model.SimId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow

val FIRST_SIM = SimId("sim-1")
val SECOND_SIM = SimId("sim-2")

/** A phone that only remembers what it was asked to dial. Nothing is ever called. */
class FakeTelecom : TelecomGateway {
    data class Dialed(val number: PhoneNumber, val sim: SimId?)

    /** Every request to call, oldest first. */
    val dialed = mutableListOf<Dialed>()

    /** What [place] answers; a placed call appears in [calls]. */
    var answer: PlaceResult = PlaceResult.Placed()
    var voicemailAnswer: VoicemailResult = VoicemailResult.Calling
    var voicemailCalls = 0

    /** Every action asked of a live call. */
    val actions = mutableListOf<Pair<CallId, CallAction>>()

    override val calls = MutableStateFlow<List<PhoneCall>>(emptyList())
    override val audio: StateFlow<CallAudio> = MutableStateFlow(CallAudio())
    override val sims = MutableStateFlow(
        listOf(Sim(FIRST_SIM, slot = 0, name = "Home carrier"), Sim(SECOND_SIM, slot = 1, name = "Work carrier")),
    )
    override val keypad: StateFlow<Map<CallId, KeypadState>> = MutableStateFlow(emptyMap())
    override val events: Flow<TelecomEvent> = emptyFlow()

    override fun placeBlocker(): PlaceBlocker? = (answer as? PlaceResult.NotAllowed)?.blocker

    /** The numbers this phone calls emergency numbers; use no real ones. */
    val emergencyNumbers = mutableSetOf<PhoneNumber>()

    override fun mayBeEmergency(number: PhoneNumber): Boolean = number in emergencyNumbers

    /** Why video calls cannot be made, or null when they can. */
    var videoRefusal: VideoBlocker? = null

    /** Every video call asked for. */
    val videoDialed = mutableListOf<Dialed>()

    override suspend fun videoBlocker(number: PhoneNumber, sim: SimId?): VideoBlocker? = videoRefusal

    override suspend fun placeVideo(number: PhoneNumber, sim: SimId?): VideoResult {
        videoRefusal?.let { return VideoResult.Refused(it) }
        videoDialed += Dialed(number, sim)
        return VideoResult.Placed
    }

    /** Why calls with real-time text cannot be made, or null when they can. */
    var rttRefusal: RttBlocker? = RttBlocker.NoRttAccount

    /** Every call with real-time text asked for. */
    val rttDialed = mutableListOf<Dialed>()

    override suspend fun rttBlocker(number: PhoneNumber, sim: SimId?): RttBlocker? = rttRefusal

    override suspend fun placeRtt(number: PhoneNumber, sim: SimId?): RttResult {
        rttRefusal?.let { return RttResult.Refused(it) }
        rttDialed += Dialed(number, sim)
        return RttResult.Placed
    }

    override suspend fun place(number: PhoneNumber, sim: SimId?): PlaceResult {
        dialed += Dialed(number, sim)
        if (answer is PlaceResult.Placed) {
            val call = PhoneCall(
                CallId("call-${dialed.size}"),
                Party.Known(number),
                CallState.Dialing,
                CallDirection.Outgoing,
                sim = sim,
            )
            calls.value += call
        }
        return answer
    }

    override suspend fun callVoicemail(sim: SimId?): VoicemailResult {
        voicemailCalls++
        return voicemailAnswer
    }

    override fun send(id: CallId, action: CallAction): ActionResult {
        actions += id to action
        if (action == CallAction.End || action == CallAction.Reject) {
            calls.value = calls.value.filterNot { it.id == id }
        }
        return ActionResult.Requested
    }

    override fun setMuted(muted: Boolean): ActionResult = refused

    override fun setRoute(route: AudioRouteId): ActionResult = refused

    override fun silenceRinger(): ActionResult = refused

    private val refused = ActionResult.Refused(ActionRefusal.NoSuchCall)
}
