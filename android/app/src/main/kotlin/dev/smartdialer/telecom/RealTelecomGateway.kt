package dev.smartdialer.telecom

import dev.smartdialer.domain.telecom.ActionResult
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.domain.telecom.EmergencyNumbers
import dev.smartdialer.domain.telecom.KeypadState
import dev.smartdialer.domain.telecom.OutgoingCallRouter
import dev.smartdialer.domain.telecom.OutgoingCallSystem
import dev.smartdialer.domain.telecom.RttBlocker
import dev.smartdialer.domain.telecom.RttCallRouter
import dev.smartdialer.domain.telecom.RttCallSystem
import dev.smartdialer.domain.telecom.RttResult
import dev.smartdialer.domain.telecom.TelecomEvent
import dev.smartdialer.domain.telecom.TelecomGateway
import dev.smartdialer.domain.telecom.VideoBlocker
import dev.smartdialer.domain.telecom.VideoCallRouter
import dev.smartdialer.domain.telecom.VideoResult
import dev.smartdialer.domain.telecom.VoicemailResult
import dev.smartdialer.model.AudioRouteId
import dev.smartdialer.model.CallAudio
import dev.smartdialer.model.CallId
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RttSession
import dev.smartdialer.model.Sim
import dev.smartdialer.model.SimId
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The parts of the real phone that placing calls needs. */
internal interface PhoneSystem :
    OutgoingCallSystem,
    RttCallSystem {
    /** Calls voicemail, of [sim] when it is still there, or opens its setting. */
    fun voicemail(sim: SimId?): VoicemailResult
}

/**
 * The live calls and their audio: the part of [TelecomGateway] that follows calls Android has
 * handed to the app. `phone/` owns the Android calls and implements this seam; platform:telecom
 * (BUILD-LIST B1) is to take it over.
 */
internal interface LiveCallControl {
    val calls: StateFlow<List<PhoneCall>>
    val audio: StateFlow<CallAudio>
    val keypad: StateFlow<Map<CallId, KeypadState>>
    val events: Flow<TelecomEvent>

    /** The accounts the live calls use or offer, with the labels the calls themselves give. */
    val accounts: StateFlow<List<Sim>>

    /** The real-time text of each live call. */
    val rtt: StateFlow<Map<CallId, RttSession>>

    fun send(id: CallId, action: CallAction): ActionResult

    fun setMuted(muted: Boolean): ActionResult

    fun setRoute(route: AudioRouteId): ActionResult

    fun silenceRinger(): ActionResult
}

/** The SIMs that were [read], with any name or account only the live calls know of ([named]). */
internal fun withNamed(read: List<Sim>, named: List<Sim>): List<Sim> {
    val byId = named.associateBy { it.id }
    val known = read.map { it.id }.toSet()
    return read.map { if (it.name == null) it.copy(name = byId[it.id]?.name) else it } +
        named.filter { it.id !in known }
}

/**
 * The real phone. Calls are placed through [OutgoingCallRouter], which keeps the emergency call
 * rules. Live calls and their audio come from [live].
 */
internal class RealTelecomGateway(
    private val system: PhoneSystem,
    emergency: EmergencyNumbers,
    private val readSims: suspend () -> List<Sim>,
    private val scope: CoroutineScope,
    private val main: CoroutineDispatcher,
    live: LiveCallControl,
) : TelecomGateway,
    LiveCallControl by live {
    private val router = OutgoingCallRouter(system, emergency)
    private val video = VideoCallRouter(system, emergency)
    private val withText = RttCallRouter(system, emergency)
    private val readList = MutableStateFlow<List<Sim>>(emptyList())
    private val simList = MutableStateFlow<List<Sim>>(emptyList())
    private var reading: Job? = null

    override val sims: StateFlow<List<Sim>> = simList.asStateFlow()

    // Said here as well, because the gateway has a default of its own.
    override val rtt: StateFlow<Map<CallId, RttSession>> = live.rtt

    init {
        scope.launch { combine(readList, live.accounts, ::withNamed).collect { simList.value = it } }
        refresh()
    }

    /** Reads the SIMs again: they come and go, and permission to read them may have changed. */
    @Synchronized
    fun refresh() {
        reading?.cancel()
        reading = scope.launch { readList.value = readSims() }
    }

    override fun placeBlocker() = system.blocker()

    override suspend fun place(number: PhoneNumber, sim: SimId?) = withContext(main) { router.place(number, sim) }

    override fun mayBeEmergency(number: PhoneNumber): Boolean = router.mayBeEmergency(number)

    override suspend fun videoBlocker(number: PhoneNumber, sim: SimId?): VideoBlocker? =
        withContext(main) { video.blocker(number, sim) }

    override suspend fun placeVideo(number: PhoneNumber, sim: SimId?): VideoResult =
        withContext(main) { video.place(number, sim) }

    override suspend fun rttBlocker(number: PhoneNumber, sim: SimId?): RttBlocker? =
        withContext(main) { withText.blocker(number, sim) }

    override suspend fun placeRtt(number: PhoneNumber, sim: SimId?): RttResult =
        withContext(main) { withText.place(number, sim) }

    override suspend fun callVoicemail(sim: SimId?): VoicemailResult = withContext(main) {
        try {
            system.blocker()?.let { VoicemailResult.NotAllowed(it) } ?: system.voicemail(sim)
        } catch (failed: RuntimeException) {
            VoicemailResult.Failed
        }
    }
}
