package dev.smartdialer.feature.calls

import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.feature.calls.recording.RecordingUi
import dev.smartdialer.feature.calls.recording.UnavailableRecorder
import dev.smartdialer.feature.calls.state.CallSupport
import dev.smartdialer.feature.calls.state.CallViewModel
import dev.smartdialer.model.CallAbility
import dev.smartdialer.model.CallAudio
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class CallViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val phone = FakePhone()
    private val a = CallId("a")

    private fun model() = CallViewModel(phone, CallSupport())

    @Test
    fun theViewStartsWithTheCallsAsTheyAreAndFollowsThem() = runTest(main.dispatcher) {
        phone.calls.value = listOf(call("a", CallState.Ringing))
        val model = model()
        assertEquals(CallState.Ringing, model.view.value.front?.state)
        model.answer(a)
        assertEquals(CallState.Active, model.view.value.front?.state)
        assertEquals(listOf(a to CallAction.Answer), phone.sent)
    }

    @Test
    fun aTextReplyDeclinesTheCallItWasChosenFor() = runTest(main.dispatcher) {
        val texting = setOf(CallAbility.RespondWithText)
        phone.calls.value = listOf(call("b"), call("a", CallState.Ringing, abilities = texting))

        assertTrue(model().replyWithText(a, "On my way"))

        assertEquals(listOf(a to CallAction.RejectWithMessage("On my way")), phone.sent)
        assertEquals(listOf(CallId("b")), phone.calls.value.map { it.id })
    }

    @Test
    fun aTextForACallThatStoppedRingingTouchesNoOtherCall() = runTest(main.dispatcher) {
        val texting = setOf(CallAbility.RespondWithText)
        phone.calls.value = listOf(call("b", CallState.Ringing, abilities = texting))
        val model = model()

        // The choices were opened for a call that has gone, and another rings now.
        assertFalse(model.replyWithText(a, "On my way"))
        // Or the call has been answered meanwhile.
        phone.calls.value = listOf(call("a", abilities = texting))
        assertFalse(model.replyWithText(a, "On my way"))

        assertTrue(phone.sent.isEmpty())
    }

    @Test
    fun endingARingingCallDeclinesIt() = runTest(main.dispatcher) {
        phone.calls.value = listOf(call("a", CallState.Ringing))
        model().end(a)
        assertEquals(listOf(a to CallAction.Reject), phone.sent)
    }

    @Test
    fun theLastCallEndedHereIsReportedOnce() = runTest(main.dispatcher) {
        phone.calls.value = listOf(call("a"), call("b", CallState.Holding))
        val model = model()
        model.end(a)
        assertNull(model.takeFinished())
        model.end(CallId("b"))
        val finished = model.takeFinished()
        assertEquals(CallId("b"), finished?.call?.id)
        assertEquals(false, finished?.recorded)
        assertNull(model.takeFinished())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aSpamMarkReachesTheViewAndOutlastsTheCall() = runTest(main.dispatcher) {
        phone.calls.value = listOf(call("a", CallState.Ringing))
        val spam = MutableStateFlow(emptySet<CallId>())
        val model = CallViewModel(phone, CallSupport(spam = spam))
        assertEquals(false, model.view.value.front?.spam)
        spam.value = setOf(a)
        runCurrent()
        assertEquals(true, model.view.value.front?.spam)
        model.decline(a)
        assertEquals(true, model.takeFinished()?.spam)
    }

    @Test
    fun holdTogglesByTheCallsState() = runTest(main.dispatcher) {
        phone.calls.value = listOf(call("a"))
        val model = model()
        model.toggleHold(a)
        model.toggleHold(a)
        assertEquals(listOf(a to CallAction.Hold, a to CallAction.Resume), phone.sent)
    }

    @Test
    fun theSpeakerGoesBackToTheOutputUsedBefore() = runTest(main.dispatcher) {
        phone.calls.value = listOf(call("a"))
        val model = model()
        model.toggleSpeaker()
        assertTrue(model.view.value.audio.speakerOn)
        model.toggleSpeaker()
        assertEquals(EARPIECE, phone.audio.value.route)
    }

    @Test
    fun withOnlyASpeakerNothingIsAsked() = runTest(main.dispatcher) {
        phone.calls.value = listOf(call("a"))
        phone.audio.value = CallAudio(route = SPEAKER, available = listOf(SPEAKER))
        val model = model()
        assertNull(model.view.value.audio.speakerTarget)
        model.toggleSpeaker()
        assertEquals(SPEAKER, phone.audio.value.route)
    }

    @Test
    fun muteTurnsOnAndOff() = runTest(main.dispatcher) {
        phone.calls.value = listOf(call("a"))
        val model = model()
        model.toggleMute()
        assertTrue(model.view.value.audio.muted)
        model.toggleMute()
        assertFalse(model.view.value.audio.muted)
    }

    @Test
    fun mergeAsksOnlyForWhatAndroidAllows() = runTest(main.dispatcher) {
        phone.calls.value = listOf(call("a"))
        val model = model()
        model.merge(a)
        assertTrue(phone.sent.isEmpty())
        phone.calls.value = listOf(call("a", abilities = setOf(CallAbility.Merge)))
        model.merge(a)
        assertEquals(listOf(a to CallAction.Merge()), phone.sent)
    }

    /** What every real call gets: no recorder, so no notice and no recording. */
    @Test
    fun realCallsCannotBeRecorded() = runTest(main.dispatcher) {
        phone.calls.value = listOf(call("a"))
        val support = CallSupport()
        val model = CallViewModel(phone, support)
        assertEquals(UnavailableRecorder, support.recorder)
        assertEquals(RecordingUi.Unavailable, model.view.value.recording)
        model.toggleRecording(a)
        assertEquals(RecordingUi.Unavailable, model.view.value.recording)
        model.end(a)
        assertEquals(false, model.takeFinished()?.recorded)
    }
}
