package dev.smartdialer.feature.calls

import dev.smartdialer.domain.recording.ConsentReason
import dev.smartdialer.domain.recording.NoticeRecordingController
import dev.smartdialer.feature.calls.recording.ControlledRecorder
import dev.smartdialer.feature.calls.recording.RecordingFacts
import dev.smartdialer.feature.calls.recording.RecordingUi
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.NoticeOccasion
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.RecordingRuleSettings
import dev.smartdialer.model.RegionCode
import dev.smartdialer.testing.recording.EVERYONE_NUMBER
import dev.smartdialer.testing.recording.FakeCallAudioInjector
import dev.smartdialer.testing.recording.FakeNoticeAudio
import dev.smartdialer.testing.recording.ONE_PARTY_NUMBER
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ControlledRecorderTest {
    private val phone = FakePhone()
    private val injector = FakeCallAudioInjector()
    private val notice = FakeNoticeAudio()
    private val id = CallId("a")

    private fun facts(vararg numbers: String = arrayOf(EVERYONE_NUMBER), canSpeak: Boolean = true) = RecordingFacts(
        settings = RecordingRuleSettings(),
        here = listOf(Place(PlaceId("home"), "Home", region = RegionCode("US-TX"))),
        regions = numbers.associate { PhoneNumber(it) to null },
        canSpeakNotice = canSpeak,
    )

    private val known = MutableStateFlow<RecordingFacts?>(facts())

    private fun TestScope.recorder(): ControlledRecorder {
        val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
        val controller = NoticeRecordingController(injector, notice, scope) { CONNECTED_AT.plusSeconds(5) }
        return ControlledRecorder(controller, phone.calls, known, scope)
    }

    private fun ring(number: String = EVERYONE_NUMBER) {
        phone.calls.value = listOf(call("a", number = number))
    }

    @Test
    fun nothingIsRecordedUntilTheNoticeHasFinished() = runTest {
        val recorder = recorder()
        ring()
        assertEquals(RecordingUi.Telling, recorder.states.value[id])
        assertFalse(recorder.wasRecorded(id))

        injector.playbacks.single().finish()

        assertEquals(RecordingUi.On(noticeGiven = true), recorder.states.value[id])
        assertTrue(recorder.wasRecorded(id))
    }

    @Test
    fun aCallThatEndsDuringTheNoticeKeepsNothing() = runTest {
        val recorder = recorder()
        ring()
        phone.calls.value = emptyList()
        recorder.refresh()
        assertFalse(recorder.wasRecorded(id))
        assertTrue(injector.playbacks.single().cancelled)
    }

    @Test
    fun stoppingDuringTheNoticeCancelsItAndAskingAgainStartsItAgain() = runTest {
        val recorder = recorder()
        ring()
        recorder.toggle(id)
        assertEquals(RecordingUi.Stopped(hadRecorded = false), recorder.states.value[id])
        recorder.refresh()
        assertEquals(1, injector.playbacks.size)

        recorder.toggle(id)
        assertEquals(RecordingUi.Telling, recorder.states.value[id])
        assertEquals(2, injector.playbacks.size)
    }

    @Test
    fun recordingCanBeStoppedAfterTheNotice() = runTest {
        val recorder = recorder()
        ring()
        injector.playbacks.single().finish()
        recorder.toggle(id)
        assertEquals(RecordingUi.Stopped(hadRecorded = true), recorder.states.value[id])
        phone.calls.value = emptyList()
        recorder.refresh()
        assertTrue(recorder.wasRecorded(id))
    }

    @Test
    fun aCallWaitsUntilItsNumberHasBeenLookedUp() = runTest {
        known.value = facts(numbers = emptyArray())
        val recorder = recorder()
        ring()
        assertTrue(injector.playbacks.isEmpty())
        known.value = facts()
        assertEquals(RecordingUi.Telling, recorder.states.value[id])
    }

    @Test
    fun nothingStartsBeforeTheCallConnects() = runTest {
        val recorder = recorder()
        phone.calls.value = listOf(call("a", CallState.Ringing, EVERYONE_NUMBER))
        assertTrue(injector.playbacks.isEmpty())
        assertFalse(recorder.wasRecorded(id))
    }

    @Test
    fun aPhoneThatCannotSpeakIsRefusedAndAskedAgainOnceItCan() = runTest {
        known.value = facts(canSpeak = false)
        val recorder = recorder()
        ring()
        assertEquals(RecordingUi.Blocked(ConsentReason.CannotSpeakNotice), recorder.states.value[id])
        assertTrue(injector.playbacks.isEmpty())
        known.value = facts()
        assertEquals(RecordingUi.Telling, recorder.states.value[id])
    }

    @Test
    fun theAssistantGivesTheNoticeEvenWhereNoneIsNeeded() = runTest {
        known.value = facts(ONE_PARTY_NUMBER)
        val recorder = recorder()
        phone.calls.value = listOf(call("a", CallState.Ringing, ONE_PARTY_NUMBER))
        recorder.assist(id, NoticeOccasion.Screening)
        phone.connect(id)
        assertEquals(RecordingUi.Telling, recorder.states.value[id])
        assertEquals(NoticeOccasion.Screening, notice.requests.single().occasion)
    }

    @Test
    fun whereEverySideIsOnePartyNoNoticeIsGiven() = runTest {
        known.value = facts(ONE_PARTY_NUMBER)
        val recorder = recorder()
        ring(ONE_PARTY_NUMBER)
        assertEquals(RecordingUi.On(noticeGiven = false), recorder.states.value[id])
        assertTrue(injector.playbacks.isEmpty())
    }
}
