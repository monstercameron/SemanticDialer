package dev.smartdialer.feature.records

import dev.smartdialer.domain.telecom.ActionRefusal
import dev.smartdialer.domain.telecom.ActionResult
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.domain.telecom.KeypadState
import dev.smartdialer.domain.telecom.PlaceBlocker
import dev.smartdialer.domain.telecom.PlaceResult
import dev.smartdialer.domain.telecom.TelecomEvent
import dev.smartdialer.domain.telecom.TelecomGateway
import dev.smartdialer.domain.telecom.VoicemailResult
import dev.smartdialer.feature.records.common.ActionOutcome
import dev.smartdialer.feature.records.common.SystemActions
import dev.smartdialer.model.AudioRouteId
import dev.smartdialer.model.CallAudio
import dev.smartdialer.model.CallId
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Sim
import dev.smartdialer.model.SimId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow

/** A phone that never calls anyone. */
class QuietPhone : TelecomGateway {
    override val calls: StateFlow<List<PhoneCall>> = MutableStateFlow(emptyList())
    override val audio: StateFlow<CallAudio> = MutableStateFlow(CallAudio())
    override val sims: StateFlow<List<Sim>> = MutableStateFlow(emptyList())
    override val keypad: StateFlow<Map<CallId, KeypadState>> = MutableStateFlow(emptyMap())
    override val events: Flow<TelecomEvent> = emptyFlow()

    override fun placeBlocker(): PlaceBlocker = PlaceBlocker.NotDefaultDialer

    override suspend fun place(number: PhoneNumber, sim: SimId?): PlaceResult =
        PlaceResult.NotAllowed(PlaceBlocker.NotDefaultDialer)

    override suspend fun callVoicemail(sim: SimId?): VoicemailResult =
        VoicemailResult.NotAllowed(PlaceBlocker.NotDefaultDialer)

    override fun send(id: CallId, action: CallAction): ActionResult = refused()

    override fun setMuted(muted: Boolean): ActionResult = refused()

    override fun setRoute(route: AudioRouteId): ActionResult = refused()

    override fun silenceRinger(): ActionResult = refused()

    private fun refused() = ActionResult.Refused(ActionRefusal.NoSuchCall)
}

/** Opens no other app and leaves the clipboard alone. */
internal object QuietActions : SystemActions {
    override fun copy(label: String, text: String) = ActionOutcome.Done

    override fun share(title: String, text: String) = ActionOutcome.Done

    override fun addToCalendar(title: String, description: String) = ActionOutcome.Simulated

    override fun text(number: PhoneNumber) = ActionOutcome.Simulated
}
