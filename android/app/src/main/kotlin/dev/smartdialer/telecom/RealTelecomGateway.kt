package dev.smartdialer.telecom

import dev.smartdialer.domain.telecom.ActionRefusal
import dev.smartdialer.domain.telecom.ActionResult
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.domain.telecom.EmergencyNumbers
import dev.smartdialer.domain.telecom.KeypadState
import dev.smartdialer.domain.telecom.OutgoingCallRouter
import dev.smartdialer.domain.telecom.OutgoingCallSystem
import dev.smartdialer.domain.telecom.TelecomEvent
import dev.smartdialer.domain.telecom.TelecomGateway
import dev.smartdialer.domain.telecom.VoicemailResult
import dev.smartdialer.model.AudioRouteId
import dev.smartdialer.model.CallAudio
import dev.smartdialer.model.CallId
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Sim
import dev.smartdialer.model.SimId
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The parts of the real phone that placing calls needs. */
internal interface PhoneSystem : OutgoingCallSystem {
    /** Calls voicemail, of [sim] when it is still there, or opens its setting. */
    fun voicemail(sim: SimId?): VoicemailResult
}

/**
 * The live calls and their audio: the part of [TelecomGateway] that follows calls Android has
 * handed to the app.
 *
 * This is a seam. `phone/` still owns the real calls and shows them on its own screen, so the only
 * implementation is [NoLiveCalls]. platform:telecom (BUILD-LIST B1) is to implement it.
 */
internal interface LiveCallControl {
    val calls: StateFlow<List<PhoneCall>>
    val audio: StateFlow<CallAudio>
    val keypad: StateFlow<Map<CallId, KeypadState>>
    val events: Flow<TelecomEvent>

    fun send(id: CallId, action: CallAction): ActionResult

    fun setMuted(muted: Boolean): ActionResult

    fun setRoute(route: AudioRouteId): ActionResult

    fun silenceRinger(): ActionResult
}

/**
 * Reports no calls and refuses every request about them. An empty list here does NOT mean the
 * phone has no call.
 */
internal object NoLiveCalls : LiveCallControl {
    private val refused = ActionResult.Refused(ActionRefusal.NoSuchCall)

    override val calls: StateFlow<List<PhoneCall>> = MutableStateFlow(emptyList<PhoneCall>()).asStateFlow()
    override val audio: StateFlow<CallAudio> = MutableStateFlow(CallAudio()).asStateFlow()
    override val keypad: StateFlow<Map<CallId, KeypadState>> =
        MutableStateFlow(emptyMap<CallId, KeypadState>()).asStateFlow()
    override val events: Flow<TelecomEvent> = emptyFlow()

    override fun send(id: CallId, action: CallAction): ActionResult = refused

    override fun setMuted(muted: Boolean): ActionResult = refused

    override fun setRoute(route: AudioRouteId): ActionResult = refused

    override fun silenceRinger(): ActionResult = refused
}

/**
 * The real phone. Calls are placed through [OutgoingCallRouter], which keeps the emergency call
 * rules. Live calls come from [live], which today has none.
 */
internal class RealTelecomGateway(
    private val system: PhoneSystem,
    emergency: EmergencyNumbers,
    private val readSims: suspend () -> List<Sim>,
    private val scope: CoroutineScope,
    private val main: CoroutineDispatcher,
    live: LiveCallControl = NoLiveCalls,
) : TelecomGateway,
    LiveCallControl by live {
    private val router = OutgoingCallRouter(system, emergency)
    private val simList = MutableStateFlow<List<Sim>>(emptyList())
    private var reading: Job? = null

    override val sims: StateFlow<List<Sim>> = simList.asStateFlow()

    init {
        refresh()
    }

    /** Reads the SIMs again: they come and go, and permission to read them may have changed. */
    @Synchronized
    fun refresh() {
        reading?.cancel()
        reading = scope.launch { simList.value = readSims() }
    }

    override fun placeBlocker() = system.blocker()

    override suspend fun place(number: PhoneNumber, sim: SimId?) = withContext(main) { router.place(number, sim) }

    override suspend fun callVoicemail(sim: SimId?): VoicemailResult = withContext(main) {
        try {
            system.blocker()?.let { VoicemailResult.NotAllowed(it) } ?: system.voicemail(sim)
        } catch (failed: RuntimeException) {
            VoicemailResult.Failed
        }
    }
}
