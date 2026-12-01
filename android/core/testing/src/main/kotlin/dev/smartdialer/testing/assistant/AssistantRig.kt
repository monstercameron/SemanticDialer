// The assistant wired to fakes and to the real recording controller, the way the app wires it.

package dev.smartdialer.testing.assistant

import dev.smartdialer.domain.assistant.AssistantLimits
import dev.smartdialer.domain.assistant.AssistantNoticeAudio
import dev.smartdialer.domain.assistant.AssistantOutcome
import dev.smartdialer.domain.assistant.AssistantPhase
import dev.smartdialer.domain.assistant.AssistantPorts
import dev.smartdialer.domain.assistant.AssistantState
import dev.smartdialer.domain.assistant.CallAssistant
import dev.smartdialer.domain.assistant.CallOpenings
import dev.smartdialer.domain.assistant.CallerFacts
import dev.smartdialer.domain.assistant.SpeechTurns
import dev.smartdialer.domain.assistant.TypeToSpeak
import dev.smartdialer.domain.recording.CallConditions
import dev.smartdialer.domain.recording.CallPhase
import dev.smartdialer.domain.recording.ConsentInput
import dev.smartdialer.domain.recording.NoticeRecordingController
import dev.smartdialer.domain.recording.RecordingState
import dev.smartdialer.domain.rules.ContactStatus
import dev.smartdialer.domain.telecom.EmergencyNumbers
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RecordingRuleSettings
import dev.smartdialer.model.ScreeningSettings
import dev.smartdialer.model.TakeMessageSettings
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.testing.SequentialIds
import dev.smartdialer.testing.data.FakeSettingsStore
import dev.smartdialer.testing.data.FakeTranscriptRepository
import dev.smartdialer.testing.platform.TestTimeSource
import dev.smartdialer.testing.recording.FakeConnectedAt
import dev.smartdialer.testing.recording.callConditions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import java.time.Duration

/** A number the fake phone counts as an emergency number. It is no real one. */
val FAKE_EMERGENCY_NUMBER = PhoneNumber("000-TEST-EMERGENCY")

/** A caller who is not in the contacts. */
val STRANGER = CallerFacts(contact = ContactStatus.NotContact)

/**
 * Everything the assistant needs, on the virtual time of [test]. [scope] runs the assistant, its
 * recording controller and the pretend app; pass one on the test's background scope, with a
 * standard or an unconfined dispatcher.
 *
 * [recorderFirst] says whether the app tells the recording controller about a change of the calls
 * before the assistant sees it. Both happen in a real app.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AssistantRig(
    private val test: TestScope,
    private val scope: CoroutineScope,
    recorderFirst: Boolean = true,
    val limits: AssistantLimits = AssistantLimits(),
) {
    val time = TestTimeSource(test.testScheduler, start = FakeConnectedAt)
    val phone = AssistantFakePhone()
    val ownership = FakeCallOwnership()
    val voice = FakeAssistantVoice()

    /** What the assistant says. */
    val injector = FakeAssistantInjector()

    /** What the recording controller says: the greeting and the notice. */
    val noticeInjector = FakeAssistantInjector().apply { playTime = Duration.ofSeconds(4) }
    val typedInjector = FakeAssistantInjector()
    val turns = SpeechTurns()
    val caller = FakeCallerAudio(time::elapsed)
    val transcriber = FakeTranscriber()
    val transcripts = FakeTranscriptRepository()
    val archive = FakeAssistantArchive()
    val history = FakeAssistantHistory()
    val alert = FakeUserAlert()
    val spam = FakeSpamReports()
    val abilities = FakeAssistantAbilities()
    val greetings = FakeGreetingRecordings()
    val screening = FakeSettingsStore(ScreeningSettings())
    val takeMessage = FakeSettingsStore(TakeMessageSettings())
    val openings = CallOpenings()
    val emergency = EmergencyNumbers { it == FAKE_EMERGENCY_NUMBER }

    /** The recording rules, and whether the phone can speak the notice. Call [report] after a change. */
    var rules = RecordingRuleSettings()
    var canSpeakNotice = true

    /** Set to stop the pretend app telling the recording controller anything. */
    var reportsCalls = true

    val noticeAudio = AssistantNoticeAudio(
        openings,
        voice,
        greetings,
        { screening.value.value.voice },
        limits = limits,
    )

    val recorder = NoticeRecordingController(turns.taking(noticeInjector), noticeAudio, scope, time::now)

    private val known = mutableSetOf<CallId>()

    init {
        if (recorderFirst) watchCalls()
    }

    val ports = AssistantPorts(
        telecom = phone,
        ownership = ownership,
        recorder = recorder,
        voice = voice,
        speechToText = transcriber,
        injector = turns.taking(injector),
        capture = caller,
        transcripts = transcripts,
        archive = archive,
        history = history,
        alert = alert,
        spam = spam,
        abilities = abilities,
        emergency = emergency,
        screening = screening,
        takeMessage = takeMessage,
        openings = openings,
        ids = SequentialIds("line"),
        time = time,
        limits = limits,
        missedWords = { "Skipped ${it.toMillis()} ms" },
    )

    val assistant = CallAssistant(ports, scope)

    val typing = TypeToSpeak(
        telecom = phone,
        voice = voice,
        injector = turns.taking(typedInjector),
        recorder = recorder,
        transcripts = transcripts,
        emergency = emergency,
        ability = abilities,
        assistantOwns = assistant::owns,
        chosenVoice = { screening.value.value.voice },
        ids = SequentialIds("typed"),
        time = time,
        scope = scope,
    )

    init {
        if (!recorderFirst) watchCalls()
        run()
    }

    private fun watchCalls() {
        scope.launch(start = CoroutineStart.UNDISPATCHED) { phone.calls.collect { report(it) } }
    }

    /** Tells the recording controller about every call, as the app does. */
    fun report(calls: List<PhoneCall> = phone.calls.value) {
        if (!reportsCalls) return
        val present = calls.map { it.id }.toSet()
        known.filter { it !in present }.forEach {
            known -= it
            recorder.end(it)
        }
        for (call in calls) {
            known += call.id
            recorder.update(call.id, conditions(call))
        }
    }

    private fun conditions(call: PhoneCall): CallConditions {
        val phase = when (call.state) {
            CallState.Active -> CallPhase.Connected
            CallState.Holding -> CallPhase.Held
            else -> CallPhase.Connecting
        }
        val number = (call.party as? Party.Known)?.number?.raw ?: "unknown"
        val base = callConditions(number, phase, call.connectedAt, rules, canSpeakNotice)
        val consent: ConsentInput = base.consent.copy(emergency = call.emergencyCallback)
        return base.copy(consent = consent)
    }

    fun setScreening(change: (ScreeningSettings) -> ScreeningSettings) {
        scope.launch { screening.update(change) }
        run()
    }

    fun setTakeMessage(change: (TakeMessageSettings) -> TakeMessageSettings) {
        scope.launch { takeMessage.update(change) }
        run()
    }

    /** Runs everything that is due now. */
    fun run() = test.testScheduler.runCurrent()

    fun advance(millis: Long) {
        test.testScheduler.advanceTimeBy(millis)
        run()
    }

    /** Moves on by [millis], leaving what is due exactly then still to run. */
    fun advanceUpTo(millis: Long) = test.testScheduler.advanceTimeBy(millis)

    fun seconds(seconds: Int) = advance(seconds * 1000L)

    val state: AssistantState? get() = assistant.state.value

    val phase: AssistantPhase? get() = state?.phase

    val outcome: AssistantOutcome? get() = (phase as? AssistantPhase.Over)?.outcome

    fun recording(call: CallId = CallId("call")): RecordingState = recorder.state(call).value

    /** Moves on until [done], a tenth of a second at a time. Fails after [most]. */
    fun until(most: Duration = Duration.ofMinutes(10), done: () -> Boolean) {
        var waited = 0L
        while (!done()) {
            check(waited <= most.toMillis()) { "Still waiting. Phase: $phase, recording: ${recording()}" }
            advance(STEP_MILLIS)
            waited += STEP_MILLIS
        }
    }

    fun untilPhase(wanted: AssistantPhase) = until { phase == wanted }

    fun untilOver(): AssistantOutcome {
        until { outcome != null }
        // Let the message and the history be saved.
        seconds(SETTLE_SECONDS)
        return checkNotNull(outcome)
    }

    /** The saved transcript of [call]. */
    fun saved(call: CallId = CallId("call")): List<TranscriptLine> {
        var lines: List<TranscriptLine>? = null
        scope.launch { lines = transcripts.lines(call).first() }
        run()
        return checkNotNull(lines)
    }

    private companion object {
        const val STEP_MILLIS = 100L
        const val SETTLE_SECONDS = 10
    }
}
