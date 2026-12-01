package dev.smartdialer.feature.records

import dev.smartdialer.domain.data.TranscriptProof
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
import dev.smartdialer.model.CallNotes
import dev.smartdialer.model.ConsentRecord
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.LineId
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.MessageOrigin
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Recording
import dev.smartdialer.model.RecordingId
import dev.smartdialer.model.SavedCall
import dev.smartdialer.model.Sim
import dev.smartdialer.model.SimId
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.model.VoiceMessage
import dev.smartdialer.testing.data.FakeRepositories
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import java.time.Duration
import java.time.Instant

/** Runs `viewModelScope` on virtual time. Pass [dispatcher] to `runTest`. */
@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule : TestWatcher() {
    val dispatcher = StandardTestDispatcher()

    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)

    override fun finished(description: Description) = Dispatchers.resetMain()
}

val START: Instant = Instant.parse("2026-03-10T14:00:00Z")

fun seconds(value: Long): Duration = Duration.ofSeconds(value)

fun party(number: String) = Party.Known(PhoneNumber(number))

fun message(
    id: String,
    number: String = "+15550100",
    minutesAgo: Long = 0,
    unread: Boolean = true,
    origin: MessageOrigin = MessageOrigin.TakenHere,
    audio: FileRef? = null,
) = VoiceMessage(
    id = MessageId(id),
    party = party(number),
    receivedAt = START.minusSeconds(minutesAgo * 60),
    duration = seconds(30),
    origin = origin,
    unread = unread,
    transcript = "Message $id",
    audio = audio,
)

fun savedCall(name: String?, number: String = "+15550101", daysAgo: Long = 0) = SavedCall(
    party = party(number),
    startedAt = START.minusSeconds(daysAgo * 86_400),
    duration = seconds(120),
    name = name,
)

fun line(call: String, at: Long, text: String, speaker: Speaker = Speaker.Them) =
    TranscriptLine(LineId("$call-$at"), seconds(at), speaker, text)

/** Saves a call's notes and, when [recorded], its recording and the words of [lines]. */
suspend fun FakeRepositories.addCall(
    id: String,
    name: String? = "Ada",
    daysAgo: Long = 0,
    recorded: Boolean = true,
    lines: List<TranscriptLine> = emptyList(),
    startsAfter: Long = 0,
    change: (CallNotes) -> CallNotes = { it },
): CallId {
    val call = CallId(id)
    val saved = savedCall(name, daysAgo = daysAgo)
    val consent = ConsentRecord.NoticeGiven(seconds(startsAfter))
    notes.put(change(CallNotes(call, saved, consent = if (recorded) listOf(consent) else emptyList())))
    if (recorded) {
        val recording = Recording(
            id = RecordingId("recording-$id"),
            call = call,
            startedAt = saved.startedAt.plusSeconds(startsAfter),
            duration = saved.duration.minusSeconds(startsAfter),
            audio = FileRef("audio/$id"),
            consent = consent,
        )
        recordings.put(recording)
        lines.forEach { transcripts.append(call, it, TranscriptProof.StoredRecording(recording.id)) }
    }
    return call
}

/** A phone that does nothing but remember what it was asked. */
class FakeTelecom : TelecomGateway {
    var placeResult: PlaceResult = PlaceResult.Placed()
    var voicemailResult: VoicemailResult = VoicemailResult.Calling
    val placed = mutableListOf<PhoneNumber>()

    /** The SIM each of [placed] was asked to use. */
    val placedSims = mutableListOf<SimId?>()
    var voicemailCalls = 0

    override val calls: StateFlow<List<PhoneCall>> = MutableStateFlow(emptyList())
    override val audio: StateFlow<CallAudio> = MutableStateFlow(CallAudio())
    override val sims: StateFlow<List<Sim>> = MutableStateFlow(emptyList())
    override val keypad: StateFlow<Map<CallId, KeypadState>> = MutableStateFlow(emptyMap())
    override val events: Flow<TelecomEvent> = emptyFlow()

    override fun placeBlocker(): PlaceBlocker? = null

    override fun mayBeEmergency(number: PhoneNumber): Boolean = false

    override suspend fun place(number: PhoneNumber, sim: SimId?): PlaceResult {
        placed += number
        placedSims += sim
        return placeResult
    }

    override suspend fun callVoicemail(sim: SimId?): VoicemailResult {
        voicemailCalls++
        return voicemailResult
    }

    override fun send(id: CallId, action: CallAction): ActionResult = refused()

    override fun setMuted(muted: Boolean): ActionResult = refused()

    override fun setRoute(route: AudioRouteId): ActionResult = refused()

    override fun silenceRinger(): ActionResult = refused()

    private fun refused() = ActionResult.Refused(ActionRefusal.NoSuchCall)
}

internal class FakeActions(var outcome: ActionOutcome = ActionOutcome.Done) : SystemActions {
    val asked = mutableListOf<String>()

    private fun ask(what: String): ActionOutcome {
        asked += what
        return outcome
    }

    override fun copy(label: String, text: String) = ask("copy $text")

    override fun share(title: String, text: String) = ask("share $text")

    override fun addToCalendar(title: String, description: String) = ask("calendar $title")

    override fun text(number: PhoneNumber) = ask("text ${number.raw}")
}
