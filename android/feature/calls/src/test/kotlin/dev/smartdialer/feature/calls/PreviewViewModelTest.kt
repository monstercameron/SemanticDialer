package dev.smartdialer.feature.calls

import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.feature.calls.preview.NoteTarget
import dev.smartdialer.feature.calls.preview.PreviewViewModel
import dev.smartdialer.feature.calls.preview.ScreeningStage
import dev.smartdialer.feature.calls.preview.UNKNOWN_CALLER
import dev.smartdialer.feature.calls.preview.screeningStage
import dev.smartdialer.feature.calls.recording.RecordingUi
import dev.smartdialer.feature.calls.state.CallViewModel
import dev.smartdialer.model.CallState
import dev.smartdialer.model.Contact
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonNumber
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.testing.SequentialIds
import dev.smartdialer.testing.data.FakeRepositories
import dev.smartdialer.testing.platform.TestTimeSource
import dev.smartdialer.ui.nav.Page
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Duration

@OptIn(ExperimentalCoroutinesApi::class)
class PreviewViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val phone = FakePhone()
    private val ada = contact("ada", "Ada Okafor", "(415) 555-0112")
    private val ben = contact("ben", "Ben Alvarez", "(415) 555-0134")
    private val data = FakeRepositories(DataOrigin.Sample).also {
        it.contacts.put(ada)
        it.contacts.put(ben)
    }
    private val canSpeak = MutableStateFlow(true)

    private fun contact(id: String, name: String, number: String) =
        Contact(PersonId("sample:$id"), name, listOf(PersonNumber(PhoneNumber(number))))

    private fun TestScope.preview() = PreviewViewModel(
        phone,
        phone,
        data.repositories,
        SequentialIds("sample:new"),
        TestTimeSource(testScheduler),
        canSpeak,
        speaksNow = canSpeak.value,
    ).also { runCurrent() }

    private fun numbers() = phone.calls.value.map { (it.party as Party.Known).number }

    @Test
    fun theCallPageSetsUpACallAndKeepsItBetweenPages() = runTest(main.dispatcher) {
        val preview = preview()
        preview.enter(Page.InCall, ben.id)
        runCurrent()
        val first = phone.calls.value.single()
        assertEquals(CallState.Active, first.state)
        assertEquals(listOf(PhoneNumber("(415) 555-0134")), numbers())

        // A side pane with an older choice of person does not end the call.
        preview.enter(Page.LiveTranscript, ada.id)
        preview.enter(Page.InCallKeypad, null)
        preview.enter(Page.InCall, ben.id)
        runCurrent()
        assertEquals(listOf(first.id), phone.calls.value.map { it.id })
    }

    @Test
    fun theIncomingPageRingsTheUnknownCaller() = runTest(main.dispatcher) {
        preview().enter(Page.Incoming, null)
        runCurrent()
        assertEquals(CallState.Ringing, phone.calls.value.single().state)
        assertEquals(listOf(UNKNOWN_CALLER), numbers())
    }

    @Test
    fun theSecondOfTwoCallsIsAnsweredAfterAWhile() = runTest(main.dispatcher) {
        preview().enter(Page.TwoCalls, ada.id)
        runCurrent()
        assertEquals(listOf(CallState.Holding, CallState.Dialing), phone.calls.value.map { it.state })
        advanceTimeBy(5_000)
        assertEquals(listOf(CallState.Holding, CallState.Active), phone.calls.value.map { it.state })
    }

    @Test
    fun aSampleCallIsToldAndThenRecordedAndSaysSoAfterwards() = runTest(main.dispatcher) {
        val preview = preview()
        val model = CallViewModel(phone, preview.support)
        preview.enter(Page.InCall, ada.id)
        runCurrent()
        val id = phone.calls.value.single().id
        assertEquals(RecordingUi.Telling, model.view.value.recording)
        advanceTimeBy(5_000)
        assertEquals(RecordingUi.On(noticeGiven = true), model.view.value.recording)

        model.end(id)
        val finished = model.takeFinished()!!
        assertTrue(finished.recorded)
        preview.finish(finished)
        assertEquals(ada.id, preview.ended?.person)
    }

    @Test
    fun theAssistantAnswersOnlyOnAPhoneThatCanSpeak() = runTest(main.dispatcher) {
        canSpeak.value = false
        val preview = preview()
        preview.enter(Page.Screening, null)
        runCurrent()
        assertEquals(CallState.Ringing, phone.calls.value.single().state)

        canSpeak.value = true
        preview.assist(phone.calls.value.single().id, takeMessage = true)
        runCurrent()
        assertEquals(CallState.Active, phone.calls.value.single().state)
        assertEquals(true, preview.assisted?.takeMessage)
    }

    @Test
    fun theScreeningStageFollowsRecording() {
        assertEquals(ScreeningStage.Paused, screeningStage(false, RecordingUi.Off))
        assertEquals(ScreeningStage.Telling, screeningStage(true, RecordingUi.Telling))
        assertEquals(
            ScreeningStage.Recording(on = true, noticeGiven = true),
            screeningStage(true, RecordingUi.On(noticeGiven = true)),
        )
        assertEquals(ScreeningStage.Telling, screeningStage(true, RecordingUi.Stopped(hadRecorded = false)))
    }

    @Test
    fun aTypedNoteIsSavedForThePerson() = runTest(main.dispatcher) {
        val preview = preview()
        val editor = preview.notes.editor(NoteTarget(null, ada.id, Party.Known(PhoneNumber("1"), ada.id)))
        editor.change("call")
        editor.change("call back")
        runCurrent()
        assertEquals("call back", preview.notes.latest(ada.id).first()?.note)
    }

    @Test
    fun blankTextIsNotSpoken() = runTest(main.dispatcher) {
        val preview = preview()
        assertEquals(false, preview.speak("  ", Duration.ZERO))
        assertTrue(preview.spoken.isEmpty())
        assertNull(preview.ended)
    }
}
