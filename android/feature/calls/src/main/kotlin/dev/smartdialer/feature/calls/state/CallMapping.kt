// The live calls of a gateway turned into what the call screens draw. Plain functions, so they are
// tested without a phone.

package dev.smartdialer.feature.calls.state

import dev.smartdialer.domain.recording.RecordingRegions
import dev.smartdialer.domain.telecom.KeypadState
import dev.smartdialer.domain.telecom.canSwap
import dev.smartdialer.domain.telecom.frontCall
import dev.smartdialer.domain.telecom.isOver
import dev.smartdialer.domain.telecom.membersOf
import dev.smartdialer.domain.telecom.mergeAction
import dev.smartdialer.domain.telecom.separateCalls
import dev.smartdialer.domain.telecom.speakerToggleTarget
import dev.smartdialer.feature.calls.recording.RecordingUi
import dev.smartdialer.model.AudioRouteId
import dev.smartdialer.model.AudioRouteKind
import dev.smartdialer.model.CallAbility
import dev.smartdialer.model.CallAudio
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RegionCode
import dev.smartdialer.model.RttSession
import dev.smartdialer.model.Sim

/** What a phone says at one moment, and what the app knows beside it. */
data class CallInputs(
    val calls: List<PhoneCall> = emptyList(),
    val audio: CallAudio = CallAudio(),
    val keypad: Map<CallId, KeypadState> = emptyMap(),
    val sims: List<Sim> = emptyList(),
    /** The people found for numbers. Empty where names are not looked up. */
    val names: Map<PhoneNumber, KnownCaller?> = emptyMap(),
    val recording: Map<CallId, RecordingUi> = emptyMap(),
    /** What to show for a call with no recording state. */
    val noRecording: RecordingUi = RecordingUi.Unavailable,
    /** The output used before the speaker. */
    val routeBeforeSpeaker: AudioRouteId? = null,
    /** The calls marked as likely spam. */
    val spam: Set<CallId> = emptySet(),
    val rtt: Map<CallId, RttSession> = emptyMap(),
)

/** What the call screens draw for [inputs]. */
fun callsView(inputs: CallInputs): CallsView {
    val calls = inputs.calls
    val front = frontCall(calls) ?: return CallsView(recording = inputs.noRecording)
    val separate = separateCalls(calls).ifEmpty { calls }
    val sims = inputs.sims.associateBy { it.id }

    fun caller(call: PhoneCall) = CallerView(
        id = call.id,
        title = titleOf(call, inputs.names),
        state = call.state,
        connectedAt = call.connectedAt,
        simName = call.sim?.let { sims[it]?.name },
        canSeparate = call.parent != null && CallAbility.SeparateFromConference in call.abilities,
        spam = isLikelySpam(call, inputs.spam, inputs.names),
    )

    val keys = inputs.keypad[front.id]
    return CallsView(
        front = caller(front),
        others = separate.filter { it.id != front.id && !it.state.isOver }.map(::caller),
        members = membersOf(front, calls).map(::caller),
        controls = FrontControls(
            held = front.state == CallState.Holding,
            holdEnabled = front.state == CallState.Holding ||
                (front.state == CallState.Active && CallAbility.Hold in front.abilities),
            canSwap = canSwap(front, calls),
            merge = mergeAction(front, calls),
            canReply = canReply(front),
        ),
        audio = audioView(inputs.audio, inputs.routeBeforeSpeaker),
        verification = front.verification,
        region = regionGuess((front.party as? Party.Known)?.number.takeIf { !front.isConference }),
        typed = keys?.sent.orEmpty(),
        waitingToSend = keys?.waitingToSend,
        sims = if (front.state == CallState.ChoosingSim) {
            front.simChoices.ifEmpty { inputs.sims.map { it.id } }.map { SimOption(it, sims[it]?.name) }
        } else {
            emptyList()
        },
        recording = inputs.recording[front.id] ?: inputs.noRecording,
        rtt = inputs.rtt[front.id] ?: RttSession(),
    )
}

/** Whether a text can be sent in place of answering [call]: Android allows it and has a number. */
fun canReply(call: PhoneCall): Boolean = call.state == CallState.Ringing &&
    CallAbility.RespondWithText in call.abilities &&
    call.party is Party.Known &&
    !call.isConference

/** Who to name for [call]: a conference, a known person, the number, or nothing. */
fun titleOf(call: PhoneCall, names: Map<PhoneNumber, KnownCaller?> = emptyMap()): CallTitle {
    if (call.isConference || call.children.isNotEmpty()) return CallTitle.Conference
    val number = (call.party as? Party.Known)?.number ?: return CallTitle.Hidden
    val name = names[number]?.name
    return if (name == null) CallTitle.Number(number) else CallTitle.Named(name, number)
}

/**
 * Whether [call] is one of those marked in [spam]. A conference is not one caller, and a contact is
 * never labelled, so neither is.
 */
fun isLikelySpam(call: PhoneCall, spam: Set<CallId>, names: Map<PhoneNumber, KnownCaller?> = emptyMap()): Boolean {
    if (call.id !in spam || call.isConference || call.children.isNotEmpty()) return false
    val number = (call.party as? Party.Known)?.number
    return number == null || names[number]?.isContact != true
}

/** The audio of the calls. Speaker is offered only where it leads somewhere. */
fun audioView(audio: CallAudio, before: AudioRouteId?): AudioView = AudioView(
    muted = audio.muted,
    speakerOn = audio.route?.kind == AudioRouteKind.Speaker,
    speakerTarget = speakerToggleTarget(audio, before),
    routes = audio.available.map { RouteOption(it.id, it.kind, it.deviceName, it.id == audio.route?.id) },
)

/** Where a North American area code may be guessed from. */
private val NORTH_AMERICA = listOf<RegionCode?>(RegionCode("US"))

/**
 * A region guess for a number written the North American way. Numbers from other countries can start
 * with the same digits as an area code, so anything with another country code gets no guess.
 */
fun regionGuess(number: PhoneNumber?): RegionHint {
    val raw = number?.raw ?: return RegionHint.None
    if (!raw.all { it.isDigit() || it in "+-() ." }) return RegionHint.None
    val digits = raw.filter { it.isDigit() }
    val withCountry = digits.length == 11 && digits.startsWith("1")
    val northAmerican = if (raw.startsWith("+")) withCountry else withCountry || digits.length == 10
    if (!northAmerican) return RegionHint.None
    val region = RecordingRegions.byCode(RecordingRegions.guessFromNumber(digits, NORTH_AMERICA))
    return region?.let { RegionHint.Guess(it.name) } ?: RegionHint.None
}
