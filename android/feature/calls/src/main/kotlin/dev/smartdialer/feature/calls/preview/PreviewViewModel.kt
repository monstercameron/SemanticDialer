package dev.smartdialer.feature.calls.preview

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.platform.IdSource
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.domain.recording.NoticeRecordingController
import dev.smartdialer.domain.recording.RecordingController
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.domain.telecom.TelecomGateway
import dev.smartdialer.feature.calls.recording.ControlledRecorder
import dev.smartdialer.feature.calls.state.CallSupport
import dev.smartdialer.feature.calls.state.CallTitle
import dev.smartdialer.feature.calls.state.CallerNames
import dev.smartdialer.feature.calls.state.FinishedCall
import dev.smartdialer.feature.calls.state.titleOf
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.CallerVerification
import dev.smartdialer.model.LineId
import dev.smartdialer.model.NoticeOccasion
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.ui.nav.Page
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration

/** The invented caller of the ringing and screening previews. */
internal val UNKNOWN_CALLER = PhoneNumber("(707) 555-0190")

/** How long the second of two sample calls rings at the other end. */
private const val SECOND_CALL_ANSWERS_MILLIS = 4_000L

/** The call the assistant has, and whether it screens or takes a message. */
@Immutable
internal data class Assisted(val call: CallId, val takeMessage: Boolean)

/** The sample call that was ended last. */
@Immutable
internal data class EndedCall(
    val title: CallTitle,
    val party: Party,
    val person: PersonId?,
    val recorded: Boolean,
    val notes: CallId?,
    /** The caller was marked as likely spam. */
    val spam: Boolean = false,
)

/**
 * What the sample call pages share while their calls last, beyond the calls themselves: the sample
 * calls to show, the pretend recording, and what was typed. One exists for the sample phone.
 */
internal class PreviewViewModel(
    private val gateway: TelecomGateway,
    private val phone: PretendPhone,
    repositories: Repositories,
    private val ids: IdSource,
    time: TimeSource,
    canSpeakNotice: Flow<Boolean>,
    speaksNow: Boolean,
    makeController: (PreviewViewModel) -> RecordingController = { model ->
        val audio = PreviewCallAudio()
        NoticeRecordingController(audio, audio, model.viewModelScope, time::now)
    },
) : ViewModel() {
    val people = PreviewPeople(repositories)
    val notes = PreviewNotes(repositories, ids, time, viewModelScope)

    /** True while this sample phone is set to be able to speak into calls. */
    val canSpeak: StateFlow<Boolean> = canSpeakNotice.stateIn(viewModelScope, SharingStarted.Eagerly, speaksNow)

    private val names = CallerNames(gateway.calls, people::lookup, viewModelScope)

    private val recorder = ControlledRecorder(
        makeController(this),
        gateway.calls,
        people.recordingFacts(names.known, canSpeak).stateIn(viewModelScope, SharingStarted.Eagerly, null),
        viewModelScope,
    )

    /** What the call screens use on top of the sample gateway. */
    val support = CallSupport(names.known, recorder)

    private val scenario = PreviewScenario(gateway, phone, ::forgetCall)
    private val entering = Mutex()

    var noteOpen by mutableStateOf(false)

    var assisted by mutableStateOf<Assisted?>(null)
        private set

    /** The replies chosen for the assistant to say. */
    val replies = mutableStateListOf<Int>()

    /** Lines typed to be spoken into the current call. */
    val spoken = mutableStateListOf<TranscriptLine>()

    var ended by mutableStateOf<EndedCall?>(null)
        private set

    /** Nothing typed or chosen carries over to another call. */
    private fun forgetCall() {
        noteOpen = false
        assisted = null
        replies.clear()
        spoken.clear()
        ended = null
        notes.forget()
    }

    /**
     * Sets up the calls that [page] shows, about [person] where it names one. A [call] that is
     * still there is shown as it is.
     */
    fun enter(page: Page, person: PersonId?, call: CallId? = null) {
        viewModelScope.launch { entering.withLock { setUp(page, person, call) } }
    }

    private suspend fun setUp(page: Page, person: PersonId?, call: CallId?) {
        val live = gateway.calls.value
        if (live.any { it.id == call }) return
        // The keypad and the transcript belong to whichever call is under way, also in a side pane
        // whose person is an older choice.
        val beside = page == Page.InCallKeypad || page == Page.LiveTranscript
        if (beside && live.any { it.state != CallState.Ringing }) return
        val contacts = people.contacts()
        val first = contacts.firstOrNull()?.numbers?.firstOrNull()?.number ?: UNKNOWN_CALLER
        val second = contacts.getOrNull(1)?.numbers?.firstOrNull()?.number ?: UNKNOWN_CALLER
        val number = person?.let { people.numberOf(it) }
        when (page) {
            Page.Incoming -> scenario.ringing(UNKNOWN_CALLER, CallerVerification.Passed)

            // A portrait belongs to a contact.
            Page.IncomingPortrait ->
                scenario.ringing(number?.takeIf { people.lookup(it)?.isContact == true } ?: first)

            Page.InCall, Page.InCallKeypad, Page.LiveTranscript -> scenario.talking(number, first)

            Page.TwoCalls -> {
                val held = number?.takeIf { it != second } ?: first
                scenario.twoCalls(held, second)?.let(::answerLater)
            }

            Page.Screening -> setUpScreening()

            else -> Unit
        }
    }

    private fun answerLater(dialing: CallId) {
        viewModelScope.launch {
            delay(SECOND_CALL_ANSWERS_MILLIS)
            phone.connect(dialing)
        }
    }

    private fun setUpScreening() {
        val live = gateway.calls.value
        if (live.any { it.id == assisted?.call }) return
        val ringing = live.firstOrNull { it.state == CallState.Ringing }?.id
        assist(ringing ?: scenario.ringing(UNKNOWN_CALLER), takeMessage = false)
    }

    /**
     * The assistant takes a ringing call. On a phone that cannot speak into calls it only pauses:
     * the call goes on ringing, and nothing is said or recorded.
     */
    fun assist(call: CallId, takeMessage: Boolean) {
        replies.clear()
        assisted = Assisted(call, takeMessage)
        if (!canSpeak.value) return
        val occasion = if (takeMessage) NoticeOccasion.TakingMessage else NoticeOccasion.Screening
        recorder.assist(call, occasion)
        gateway.send(call, CallAction.Answer)
        recorder.refresh()
    }

    /** The assistant lets the phone ring: a call it had answered is ended, to ring again. */
    fun ringNormally() {
        val call = gateway.calls.value.firstOrNull { it.id == assisted?.call }
        if (call != null && call.state != CallState.Ringing) scenario.clear()
        assisted = null
    }

    /** Adds a typed line, said [at] this time into the call. Nothing is spoken. */
    fun speak(text: String, at: Duration): Boolean {
        val wanted = text.trim()
        if (wanted.isEmpty()) return false
        spoken.add(TranscriptLine(LineId(ids.newId()), at, Speaker.Me, wanted))
        return true
    }

    /** Notes how the last call ended, and returns the notes to show for it. */
    suspend fun finish(finished: FinishedCall): CallId? {
        val party = finished.call.party
        val number = (party as? Party.Known)?.number
        val caller = number?.let { people.lookup(it) }
        val title = titleOf(finished.call, if (number == null) emptyMap() else mapOf(number to caller))
        val found = notes.latestId(caller?.person)
        forgetCall()
        ended = EndedCall(title, party, caller?.person, finished.recorded, found, finished.spam)
        return found.takeIf { finished.recorded }
    }

    /** The user is done with the last call. */
    fun done() = forgetCall()
}
