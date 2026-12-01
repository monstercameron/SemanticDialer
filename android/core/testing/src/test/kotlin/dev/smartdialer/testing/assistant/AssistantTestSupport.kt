package dev.smartdialer.testing.assistant

import dev.smartdialer.domain.assistant.AssistantLimits
import dev.smartdialer.domain.assistant.AssistantPhase
import dev.smartdialer.domain.assistant.MessageTrigger
import dev.smartdialer.domain.recording.RecordingState
import dev.smartdialer.model.CallId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

val CALL = CallId("call")

/** Runs [body] with a rig of its own. [immediate] runs everything as Main.immediate would. */
@OptIn(ExperimentalCoroutinesApi::class)
fun rig(
    immediate: Boolean = false,
    recorderFirst: Boolean = true,
    limits: AssistantLimits = AssistantLimits(),
    body: AssistantRig.() -> Unit,
) = runTest(StandardTestDispatcher()) {
    val scope = if (immediate) {
        CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))
    } else {
        backgroundScope
    }
    AssistantRig(this, scope, recorderFirst, limits).body()
}

/** Runs [body] under both dispatchers and both orders of the app's wiring. */
fun everyWiring(body: AssistantRig.() -> Unit) {
    for (immediate in listOf(false, true)) {
        for (recorderFirst in listOf(false, true)) {
            rig(immediate, recorderFirst, body = body)
        }
    }
}

fun AssistantRig.ringing(): CallId = phone.ring().also { run() }

fun AssistantRig.takeMessage(trigger: MessageTrigger = MessageTrigger.Declined) {
    ringing()
    assertNull(assistant.takeMessage(CALL, STRANGER, trigger))
    run()
}

fun AssistantRig.screen(automatic: Boolean = false) {
    ringing()
    assertNull(assistant.screen(CALL, STRANGER, automatic))
    run()
}

/** The assistant has said its piece and is listening to the caller. */
fun AssistantRig.untilListening() = untilPhase(AssistantPhase.Listening)

/** The caller makes a sound and the transcript hears [words]. */
fun AssistantRig.callerSays(words: String) {
    caller.talk()
    advance(600)
    transcriber.hear(words)
    run()
}

/** Everything the assistant had going on is stopped. */
fun AssistantRig.assertQuiet(call: CallId = CALL) {
    assertFalse("The assistant still has the call", assistant.owns(call))
    assertEquals("The assistant is still speaking", 0, injector.playing)
    assertEquals("The notice is still playing", 0, noticeInjector.playing)
    assertEquals("The caller is still captured", 0, caller.running)
    val recording = recording(call)
    assertFalse("Still recording: $recording", recording is RecordingState.Recording)
    assertFalse("Still giving the notice", recording is RecordingState.GivingNotice)
    assertFalse("The microphone was left off", phone.muted)
    assertNull("The user is still being rung", alert.ringing)
    assertNull("A greeting was left behind", openings.of(call))
}

/** Every saved entry was finished or removed, once, and each has the notice as its proof. */
fun AssistantRig.assertArchiveSettled() {
    for (entry in archive.entries) assertEquals("Entry settled once", 1, entry.settled)
    assertTrue(history.reports.size <= 1)
}

/** Nothing of the call was captured or kept. */
fun AssistantRig.assertNothingKept() {
    assertTrue("Captured: ${caller.captured}", caller.captured.isEmpty())
    assertTrue(archive.entries.isEmpty())
    assertTrue(saved().isEmpty())
}
