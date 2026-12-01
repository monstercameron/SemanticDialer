package dev.smartdialer.testing.assistant

import dev.smartdialer.domain.assistant.LONGEST_TYPED_LINE
import dev.smartdialer.domain.assistant.MessageTrigger
import dev.smartdialer.domain.assistant.TypeRefusal
import dev.smartdialer.domain.assistant.TypeResult
import dev.smartdialer.domain.assistant.TypedFailure
import dev.smartdialer.domain.assistant.TypedStatus
import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.domain.recording.InjectResult
import dev.smartdialer.model.CallDirection
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.LineId
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.VoiceId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TypeToSpeakTest {
    private fun AssistantRig.talking() {
        ringing()
        phone.connect(CALL)
        run()
    }

    private fun AssistantRig.type(text: String): LineId {
        val result = typing.say(CALL, text)
        run()
        return (result as TypeResult.Queued).id
    }

    private fun AssistantRig.statuses() = typing.lines.value.map { it.status }

    private fun failed(reason: TypedFailure) = TypedStatus.Failed(reason)

    @Test
    fun `lines are spoken one at a time and in order`() = everyWiring {
        talking()
        type("One")
        type("Two")
        type("Three")
        assertEquals(listOf(TypedStatus.Speaking, TypedStatus.Waiting, TypedStatus.Waiting), statuses())
        advance(1_000)
        assertEquals(listOf(TypedStatus.Spoken, TypedStatus.Speaking, TypedStatus.Waiting), statuses())
        seconds(5)
        assertEquals(List(3) { TypedStatus.Spoken }, statuses())
        assertEquals(listOf("One", "Two", "Three"), voice.texts)
        assertEquals(1, typedInjector.most)
        // Not recorded: shown, not saved.
        assertTrue(saved().isEmpty())
    }

    @Test
    fun `a waiting line can be dropped and a spoken one stopped`() = everyWiring {
        talking()
        val first = type("One")
        val second = type("Two")
        type("Three")
        assertTrue(typing.cancel(second))
        assertTrue(typing.cancel(first))
        run()
        assertTrue(typedInjector.playbacks.first().cancelled)
        assertEquals(listOf(TypedStatus.Cancelled, TypedStatus.Cancelled, TypedStatus.Speaking), statuses())
        seconds(5)
        assertEquals(TypedStatus.Spoken, statuses().last())
        assertEquals(listOf("One", "Three"), voice.texts)
        assertFalse(typing.cancel(first))
        assertFalse(typing.cancel(LineId("nothing")))
    }

    @Test
    fun `stop ends everything typed to the call`() = everyWiring {
        talking()
        type("One")
        type("Two")
        typing.stop(CALL)
        run()
        assertEquals(List(2) { TypedStatus.Cancelled }, statuses())
        assertEquals(0, typedInjector.playing)
        seconds(10)
        assertEquals(1, typedInjector.playbacks.size)
        type("Again")
        seconds(2)
        assertEquals(TypedStatus.Spoken, statuses().last())
        typing.forget(CALL)
        assertTrue(typing.lines.value.isEmpty())
    }

    @Test
    fun `failures are reported and later lines are not said out of order`() {
        val cases = listOf<Pair<TypedFailure, AssistantRig.() -> Unit>>(
            TypedFailure.Interrupted to { typedInjector.result = InjectResult.Interrupted },
            TypedFailure.Unavailable to { typedInjector.result = InjectResult.Unavailable },
            TypedFailure.PlaybackFailed to { typedInjector.result = InjectResult.Failed },
            TypedFailure.PlaybackFailed to { typedInjector.throws = true },
            TypedFailure.PlaybackFailed to { voice.silentOn += "One" },
            TypedFailure.TimedOut to { typedInjector.hangs = true },
            TypedFailure.VoiceUnavailable to { voice.failsOn += "One" },
            TypedFailure.VoiceUnavailable to { voice.missing += null },
            TypedFailure.UnsupportedWords(listOf("One")) to { voice.unknownWords += "One" },
        )
        for ((failure, fault) in cases) {
            rig {
                talking()
                fault()
                // Both are queued before either is tried.
                typing.say(CALL, "One")
                typing.say(CALL, "Two")
                seconds(40)
                assertEquals(
                    "$failure",
                    listOf(failed(failure), failed(TypedFailure.EarlierLineFailed)),
                    statuses(),
                )
                assertEquals(0, typedInjector.playing)
            }
        }
    }

    @Test
    fun `after a failure a new line is tried`() = rig {
        talking()
        typedInjector.next += InjectResult.Failed
        type("One")
        seconds(2)
        type("Two")
        seconds(2)
        assertEquals(TypedStatus.Spoken, statuses().last())
    }

    @Test
    fun `a chosen voice that is gone is replaced by the phone's own`() = rig {
        val gone = VoiceId("gone")
        setScreening { it.copy(voice = gone) }
        voice.missing += gone
        talking()
        type("One")
        seconds(2)
        assertEquals(listOf(TypedStatus.Spoken), statuses())
    }

    @Test
    fun `an injector that will not stop does not block cancelling`() = everyWiring {
        typedInjector.hangs = true
        typedInjector.ignoresCancellation = true
        talking()
        val first = type("One")
        seconds(1)
        typing.cancel(first)
        run()
        assertEquals(listOf(TypedStatus.Cancelled), statuses())
        type("Two")
        seconds(70)
        // The turn is still taken, so the next line gives up rather than overlap.
        assertEquals(failed(TypedFailure.TimedOut), statuses().last())
        assertEquals(1, typedInjector.most)
    }

    @Test
    fun `the call ending, being held or an emergency fails what is pending`() {
        val cases = listOf<Pair<TypedFailure, AssistantRig.() -> Unit>>(
            TypedFailure.CallEnded to { phone.remove(CALL) },
            TypedFailure.CallNotConnected to { phone.setState(CALL, CallState.Holding) },
            TypedFailure.Emergency to { phone.change(CALL) { it.copy(emergencyCallback = true) } },
            TypedFailure.Emergency to {
                phone.add(
                    PhoneCall(
                        CallId("urgent"),
                        Party.Known(FAKE_EMERGENCY_NUMBER),
                        CallState.Dialing,
                        CallDirection.Outgoing,
                    ),
                )
            },
        )
        for ((failure, happen) in cases) {
            for (at in listOf(0L, 500L, 999L, 1_000L)) {
                everyWiring {
                    talking()
                    type("One")
                    type("Two")
                    advance(at)
                    happen()
                    run()
                    assertEquals(failed(failure), statuses().last())
                    assertTrue(typing.lines.value.none { it.status == TypedStatus.Speaking })
                    assertEquals(0, typedInjector.playing)
                    seconds(10)
                    assertEquals(0, typedInjector.playing)
                }
            }
        }
    }

    @Test
    fun `nothing is accepted that cannot be spoken`() = rig {
        assertEquals(TypeRefusal.CallNotConnected, typing.unavailable(CALL))
        ringing()
        assertEquals(TypeResult.Refused(TypeRefusal.CallNotConnected), typing.say(CALL, "Hi"))
        phone.connect(CALL)
        run()
        assertEquals(TypeResult.Refused(TypeRefusal.Blank), typing.say(CALL, "  "))
        val long = "a".repeat(LONGEST_TYPED_LINE + 1)
        assertEquals(TypeResult.Refused(TypeRefusal.TooLong), typing.say(CALL, long))
        abilities.blocker = PauseReason.NoSpeechIntoCalls
        val paused = TypeRefusal.Paused(PauseReason.NoSpeechIntoCalls)
        assertEquals(paused, typing.unavailable(CALL))
        assertEquals(TypeResult.Refused(paused), typing.say(CALL, "Hi"))
        abilities.blocker = null
        abilities.throws = true
        assertEquals(TypeRefusal.Paused(PauseReason.Unknown), typing.unavailable(CALL))
        abilities.throws = false
        phone.change(CALL) { it.copy(emergencyCallback = true) }
        assertEquals(TypeResult.Refused(TypeRefusal.Emergency), typing.say(CALL, "Hi"))
        assertTrue(typing.lines.value.isEmpty())
        assertTrue(typedInjector.playbacks.isEmpty())
    }

    @Test
    fun `typing waits for nothing while the assistant has the call, and works after taking over`() = rig {
        ringing()
        assistant.takeMessage(CALL, STRANGER, MessageTrigger.Declined)
        run()
        assertEquals(TypeRefusal.AssistantHasCall, typing.unavailable(CALL))
        assistant.takeOver(CALL)
        run()
        type("Hi, it's me")
        seconds(3)
        assertEquals(listOf(TypedStatus.Spoken), statuses())
    }

    @Test
    fun `typed lines are saved while the call is recorded`() = everyWiring {
        talking()
        recorder.start(CALL)
        seconds(5)
        type("I am on my way")
        seconds(2)
        val line = saved().single()
        assertEquals(Speaker.Me, line.speaker)
        assertEquals("I am on my way", line.text)
    }

    @Test
    fun `nothing typed is saved while the call is only captioned`() = everyWiring {
        talking()
        recorder.start(CALL, keeping = false)
        seconds(5)
        assertTrue(recording() is dev.smartdialer.domain.recording.RecordingState.Recording)
        type("I am on my way")
        seconds(2)
        assertEquals(listOf(TypedStatus.Spoken), statuses())
        assertTrue(saved().isEmpty())
    }

    @Test
    fun `a line is not saved when recording stops while it plays`() = rig {
        talking()
        recorder.start(CALL)
        seconds(5)
        type("Private")
        recorder.stop(CALL)
        seconds(2)
        assertEquals(listOf(TypedStatus.Spoken), statuses())
        assertTrue(saved().isEmpty())
    }

    @Test
    fun `a typed line and the recording notice never play over each other`() = everyWiring {
        talking()
        type("One")
        recorder.start(CALL)
        type("Two")
        seconds(30)
        assertEquals(List(2) { TypedStatus.Spoken }, statuses())
        val states = recording()
        assertTrue("$states", states is dev.smartdialer.domain.recording.RecordingState.Recording)
        assertEquals(1, noticeInjector.playbacks.size)
    }
}
