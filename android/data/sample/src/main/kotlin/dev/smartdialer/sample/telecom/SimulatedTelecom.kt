/*
 * A pretend phone for sample previews and tests. Nothing is dialed, rung or sent.
 */
package dev.smartdialer.sample.telecom

import dev.smartdialer.domain.telecom.ActionRefusal
import dev.smartdialer.domain.telecom.ActionResult
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.domain.telecom.EmergencyNumbers
import dev.smartdialer.domain.telecom.KeypadState
import dev.smartdialer.domain.telecom.OutgoingCallRouter
import dev.smartdialer.domain.telecom.OutgoingCallSystem
import dev.smartdialer.domain.telecom.PlaceBlocker
import dev.smartdialer.domain.telecom.PlaceResult
import dev.smartdialer.domain.telecom.TelecomEvent
import dev.smartdialer.domain.telecom.TelecomGateway
import dev.smartdialer.domain.telecom.VoicemailResult
import dev.smartdialer.domain.telecom.refusalFor
import dev.smartdialer.domain.telecom.separateCalls
import dev.smartdialer.domain.telecom.swapTarget
import dev.smartdialer.model.AudioRoute
import dev.smartdialer.model.AudioRouteId
import dev.smartdialer.model.AudioRouteKind
import dev.smartdialer.model.CallAbility
import dev.smartdialer.model.CallAudio
import dev.smartdialer.model.CallDirection
import dev.smartdialer.model.CallEnd
import dev.smartdialer.model.CallEndReason
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.CallerVerification
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.SAMPLE_ID_PREFIX
import dev.smartdialer.model.Sim
import dev.smartdialer.model.SimId
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant

/** Two invented SIMs. */
val SIMULATED_SIMS: List<Sim> = listOf(
    Sim(SimId("${SAMPLE_ID_PREFIX}sim-1"), slot = 0, name = "Personal"),
    Sim(SimId("${SAMPLE_ID_PREFIX}sim-2"), slot = 1, name = "Work"),
)

/** An earpiece and a speaker. Add headsets with [SimulatedTelecom.addRoute]. */
val SIMULATED_ROUTES: List<AudioRoute> = listOf(
    AudioRoute(AudioRouteId("${SAMPLE_ID_PREFIX}earpiece"), AudioRouteKind.Earpiece),
    AudioRoute(AudioRouteId("${SAMPLE_ID_PREFIX}speaker"), AudioRouteKind.Speaker),
)

/** A call the app asked the pretend phone to place. */
data class DialRequest(val number: PhoneNumber, val sim: SimId?)

/** A text the pretend phone was asked to send while declining a call. */
data class SentText(val to: Party, val message: String)

/**
 * A [TelecomGateway] that behaves like a phone: the properties say how it is set up, [ring],
 * [connect] and [remoteEnd] play the other end, and requests change the calls the way Android would.
 *
 * Everything happens at once, on the caller's thread. Not safe for use from several threads.
 * [emergency] says which invented numbers count as emergency numbers; use no real ones.
 */
class SimulatedTelecom(
    private val now: () -> Instant,
    sims: List<Sim> = SIMULATED_SIMS,
    routes: List<AudioRoute> = SIMULATED_ROUTES,
    private val emergency: EmergencyNumbers = EmergencyNumbers { false },
) : TelecomGateway {
    /** Why the app may not place calls, or null when it may. */
    var blocker: PlaceBlocker? = null

    /** Makes the phone refuse every outgoing call. */
    var refusesCalls = false

    /** Whether the phone's own phone app can be opened. */
    var hasSystemDialer = true

    /** Whether calls can be put on hold. Without it, answering a second call ends the first. */
    var canHold = true

    /** The SIM used when none is named. With several SIMs and no default, the call asks. */
    var defaultSim: SimId? = null

    /** The voicemail number, or null when none is set up. */
    var voicemailNumber: PhoneNumber? = PhoneNumber("5550100")

    private val dialed = mutableListOf<DialRequest>()
    private val handedOver = mutableListOf<PhoneNumber>()
    private val texts = mutableListOf<SentText>()

    /** Every call the phone accepted, oldest first. */
    val dialRequests: List<DialRequest> get() = dialed

    /** Every number handed to the phone's own phone app. */
    val systemDialerNumbers: List<PhoneNumber> get() = handedOver

    /** Every text sent while declining. */
    val sentTexts: List<SentText> get() = texts

    /** The ringing was silenced; a new ringing call clears it. */
    var ringerSilenced = false
        private set

    private val live = LinkedHashMap<CallId, PhoneCall>()
    private var lastCall = 0
    private var routes = routes.toList()
    private val ended = mutableListOf<TelecomEvent>()

    private val callState = MutableStateFlow<List<PhoneCall>>(emptyList())
    private val audioState = MutableStateFlow(CallAudio())
    private val simState = MutableStateFlow(sims.toList())
    private val keypadState = MutableStateFlow<Map<CallId, KeypadState>>(emptyMap())
    private val eventFlow =
        MutableSharedFlow<TelecomEvent>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    override val calls: StateFlow<List<PhoneCall>> = callState.asStateFlow()
    override val audio: StateFlow<CallAudio> = audioState.asStateFlow()
    override val sims: StateFlow<List<Sim>> = simState.asStateFlow()
    override val keypad: StateFlow<Map<CallId, KeypadState>> = keypadState.asStateFlow()
    override val events: Flow<TelecomEvent> = eventFlow.asSharedFlow()

    private val router = OutgoingCallRouter(
        object : OutgoingCallSystem {
            override fun blocker() = this@SimulatedTelecom.blocker

            override fun sims() = simIds()

            override fun request(number: PhoneNumber, sim: SimId?) = dial(number, sim)

            override fun openSystemDialer(number: PhoneNumber): Boolean {
                if (hasSystemDialer) handedOver += number
                return hasSystemDialer
            }
        },
        emergency,
    )

    override fun placeBlocker(): PlaceBlocker? = blocker

    override suspend fun place(number: PhoneNumber, sim: SimId?): PlaceResult = router.place(number, sim)

    override fun mayBeEmergency(number: PhoneNumber): Boolean = router.mayBeEmergency(number)

    override suspend fun callVoicemail(sim: SimId?): VoicemailResult {
        blocker?.let { return VoicemailResult.NotAllowed(it) }
        val number = voicemailNumber ?: return VoicemailResult.NotSetUp(settingsOpened = true)
        return if (dial(number, sim?.takeIf { it in simIds() })) VoicemailResult.Calling else VoicemailResult.Failed
    }

    override fun send(id: CallId, action: CallAction): ActionResult {
        val waiting = keypadState.value[id]?.waitingToSend != null
        refusalFor(action, id, callState.value, simIds(), waiting)?.let { return ActionResult.Refused(it) }
        // The published call carries what is derived, such as the members of a conference.
        val call = callState.value.first { it.id == id }
        when (action) {
            CallAction.Answer -> {
                makeWayFor(id)
                change(id) { it.copy(state = CallState.Active, connectedAt = now()) }
            }

            CallAction.Reject -> end(id, CallEndReason.Rejected)

            is CallAction.RejectWithMessage -> {
                texts += SentText(call.party, action.message)
                end(id, CallEndReason.Rejected)
            }

            CallAction.End -> end(id, CallEndReason.Local)

            CallAction.Hold -> setState(id, CallState.Holding)

            CallAction.Resume -> resume(id)

            is CallAction.Merge -> merge(id, action.with ?: return ActionResult.Refused(ActionRefusal.NotSupported))

            CallAction.Swap -> {
                val other = swapTarget(call, callState.value)
                    ?: return ActionResult.Refused(ActionRefusal.NotSupported)
                resume(other.id)
            }

            CallAction.SeparateFromConference -> separate(id)

            is CallAction.Dtmf -> changeKeypad(id) { it.copy(sent = it.sent + action.key) }

            is CallAction.ContinuePostDial -> changeKeypad(id) {
                val sent = if (action.proceed) it.sent + it.waitingToSend.orEmpty() else it.sent
                KeypadState(sent)
            }

            is CallAction.ChooseSim -> {
                if (action.remember) defaultSim = action.sim
                change(id) { it.copy(state = CallState.Dialing, sim = action.sim, simChoices = emptyList()) }
            }

            // The pretend phone has no real-time text.
            CallAction.RequestRtt, CallAction.StopRtt, is CallAction.AnswerRttRequest, is CallAction.TypeRtt ->
                return ActionResult.Refused(ActionRefusal.NotSupported)
        }
        publish()
        return ActionResult.Requested
    }

    override fun setMuted(muted: Boolean): ActionResult {
        if (live.isEmpty()) return ActionResult.Refused(ActionRefusal.NoSuchCall)
        audioState.value = audioState.value.copy(muted = muted)
        return ActionResult.Requested
    }

    override fun setRoute(route: AudioRouteId): ActionResult {
        if (live.isEmpty()) return ActionResult.Refused(ActionRefusal.NoSuchCall)
        val wanted = routes.firstOrNull { it.id == route }
            ?: return ActionResult.Refused(ActionRefusal.UnknownRoute)
        audioState.value = audioState.value.copy(route = wanted)
        return ActionResult.Requested
    }

    override fun silenceRinger(): ActionResult {
        if (live.values.none { it.state == CallState.Ringing }) {
            return ActionResult.Refused(ActionRefusal.NoSuchCall)
        }
        ringerSilenced = true
        return ActionResult.Requested
    }

    /** Someone calls. A second call can ring during a first one. */
    fun ring(
        party: Party,
        sim: SimId? = simState.value.firstOrNull()?.id,
        verification: CallerVerification = CallerVerification.NotChecked,
        emergencyCallback: Boolean = false,
    ): CallId {
        val id = newId()
        ringerSilenced = false
        live[id] = PhoneCall(
            id = id,
            party = party,
            state = CallState.Ringing,
            direction = CallDirection.Incoming,
            sim = sim,
            verification = verification,
            emergencyCallback = emergencyCallback,
        )
        publish()
        return id
    }

    /** The other end answers a call being placed. False if [id] is not being placed. */
    fun connect(id: CallId): Boolean {
        if (live[id]?.state != CallState.Dialing) return false
        change(id) { it.copy(state = CallState.Active, connectedAt = now()) }
        publish()
        return true
    }

    /**
     * The call ends from outside: the other end hangs up, or the network fails with a
     * [systemMessage]. A ringing call counts as missed. False if there is no such call.
     */
    fun remoteEnd(id: CallId, reason: CallEndReason? = null, systemMessage: String? = null): Boolean {
        val call = live[id] ?: return false
        val usual = if (call.state == CallState.Ringing) CallEndReason.Missed else CallEndReason.Remote
        end(id, reason ?: usual, systemMessage)
        publish()
        return true
    }

    /** The dialed string reaches a `;`, and [remaining] waits for the user. */
    fun pausePostDial(id: CallId, remaining: String) {
        if (id !in live) return
        changeKeypad(id) { it.copy(waitingToSend = remaining) }
    }

    /** A headset or other output appears. During a call, sound moves to it. */
    fun addRoute(route: AudioRoute) {
        routes = routes.filterNot { it.id == route.id } + route
        if (live.isNotEmpty()) audioState.value = audioState.value.copy(route = route, available = routes)
    }

    /** An output goes away. Sound in use there moves to another. */
    fun removeRoute(id: AudioRouteId) {
        routes = routes.filterNot { it.id == id }
        if (live.isEmpty()) return
        val now = audioState.value
        val route = now.route?.takeIf { it.id != id } ?: preferredRoute()
        audioState.value = now.copy(route = route, available = routes)
    }

    /** The SIMs change, as when one is removed. */
    fun setSims(sims: List<Sim>) {
        simState.value = sims.toList()
    }

    /** The phone asks for the call screen. */
    fun showCallScreen(keypad: Boolean = false) {
        eventFlow.tryEmit(TelecomEvent.ShowCallScreen(keypad))
    }

    private fun simIds(): Set<SimId> = simState.value.map { it.id }.toSet()

    private fun newId() = CallId("${SAMPLE_ID_PREFIX}call-${++lastCall}")

    private fun dial(number: PhoneNumber, sim: SimId?): Boolean {
        if (refusesCalls) return false
        val urgent = emergency.isEmergency(number)
        if (urgent) {
            // Nothing may stand in its way, so the other calls go.
            live.keys.toList().forEach { if (it in live) end(it, CallEndReason.Local) }
        } else {
            val states = live.values.map { it.state }
            val busy = states.any {
                it == CallState.Ringing || it == CallState.Dialing || it == CallState.ChoosingSim
            }
            if (busy || (!canHold && CallState.Active in states)) return false
            activeCalls().forEach { setState(it.id, CallState.Holding) }
        }
        dialed += DialRequest(number, sim)
        val available = simState.value.map { it.id }
        val chosen = sim
            ?: defaultSim?.takeIf { it in available }
            ?: available.singleOrNull()
            ?: available.firstOrNull().takeIf { urgent }
        val ask = chosen == null && available.size > 1
        val id = newId()
        live[id] = PhoneCall(
            id = id,
            party = Party.Known(number),
            state = if (ask) CallState.ChoosingSim else CallState.Dialing,
            direction = CallDirection.Outgoing,
            sim = chosen,
            simChoices = if (ask) available else emptyList(),
        )
        publish()
        return true
    }

    private fun activeCalls() = separateCalls(live.values.toList()).filter { it.state == CallState.Active }

    /** Holds the call in progress, or ends it if it cannot be held, so that [id] can talk. */
    private fun makeWayFor(id: CallId) {
        activeCalls().filter { it.id != id }.forEach {
            if (canHold) setState(it.id, CallState.Holding) else end(it.id, CallEndReason.Local)
        }
    }

    private fun resume(id: CallId) {
        makeWayFor(id)
        setState(id, CallState.Active)
    }

    private fun change(id: CallId, how: (PhoneCall) -> PhoneCall) {
        live[id]?.let { live[id] = how(it) }
    }

    /** Sets the state of a call, and of its members if it is a conference. */
    private fun setState(id: CallId, state: CallState) {
        change(id) { it.copy(state = state) }
        membersIds(id).forEach { member -> change(member) { it.copy(state = state) } }
    }

    private fun membersIds(conference: CallId) = live.values.filter { it.parent == conference }.map { it.id }

    private fun merge(first: CallId, second: CallId) {
        val pair = listOf(live.getValue(first), live.getValue(second))
        val conference = pair.firstOrNull { it.isConference } ?: PhoneCall(
            id = newId(),
            party = Party.Hidden,
            state = CallState.Active,
            direction = pair[0].direction,
            connectedAt = now(),
            sim = pair[0].sim,
            isConference = true,
        ).also { live[it.id] = it }
        pair.filter { it.id != conference.id }.forEach { joining ->
            if (joining.isConference) {
                membersIds(joining.id).forEach { member -> change(member) { it.copy(parent = conference.id) } }
                drop(joining.id, CallEnd(CallEndReason.Other))
            } else {
                change(joining.id) { it.copy(parent = conference.id) }
            }
        }
        setState(conference.id, CallState.Active)
    }

    private fun separate(id: CallId) {
        val conference = live.getValue(id).parent ?: return
        setState(conference, CallState.Holding)
        change(id) { it.copy(parent = null) }
        dissolveIfAlone(conference)
        resume(id)
    }

    /** A conference with fewer than two members stops being one. */
    private fun dissolveIfAlone(id: CallId) {
        val conference = live[id] ?: return
        val members = membersIds(id)
        if (members.size > 1) return
        members.forEach { member -> change(member) { it.copy(parent = null, state = conference.state) } }
        drop(id, CallEnd(CallEndReason.Other))
    }

    private fun end(id: CallId, reason: CallEndReason, systemMessage: String? = null) {
        val call = live[id] ?: return
        val end = CallEnd(reason, systemMessage)
        membersIds(id).forEach { drop(it, end) }
        drop(id, end)
        call.parent?.let(::dissolveIfAlone)
    }

    private fun drop(id: CallId, end: CallEnd) {
        val call = live.remove(id) ?: return
        keypadState.value -= id
        ended += TelecomEvent.CallEnded(
            call.copy(state = CallState.Disconnected, abilities = emptySet(), mergeableWith = emptyList(), end = end),
        )
    }

    private fun changeKeypad(id: CallId, how: (KeypadState) -> KeypadState) {
        keypadState.value += id to how(keypadState.value[id] ?: KeypadState())
    }

    private fun preferredRoute(): AudioRoute? {
        val order = listOf(AudioRouteKind.Bluetooth, AudioRouteKind.WiredHeadset, AudioRouteKind.Earpiece)
        return order.firstNotNullOfOrNull { kind -> routes.firstOrNull { it.kind == kind } }
            ?: routes.firstOrNull()
    }

    /** Works out what each call allows, then tells everyone. */
    private fun publish() {
        if (live.isEmpty()) {
            audioState.value = CallAudio()
        } else if (audioState.value.route == null) {
            audioState.value = CallAudio(route = preferredRoute(), available = routes)
        }
        val joinable = separateCalls(live.values.toList())
            .filter { it.state == CallState.Active || it.state == CallState.Holding }
        callState.value = live.values.map { call ->
            val standing = joinable.any { it.id == call.id }
            call.copy(
                abilities = buildSet {
                    if (call.state == CallState.Ringing && call.party is Party.Known) {
                        add(CallAbility.RespondWithText)
                    }
                    if (canHold && standing) add(CallAbility.Hold)
                    if (call.parent != null) add(CallAbility.SeparateFromConference)
                },
                children = membersIds(call.id),
                // Android offers to join a call in progress with a held one.
                mergeableWith = if (standing) {
                    joinable.filter { it.id != call.id && it.state != call.state }.map { it.id }
                } else {
                    emptyList()
                },
            )
        }
        ended.forEach { eventFlow.tryEmit(it) }
        ended.clear()
    }
}
