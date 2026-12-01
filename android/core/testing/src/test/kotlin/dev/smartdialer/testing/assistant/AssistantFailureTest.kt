package dev.smartdialer.testing.assistant

import dev.smartdialer.domain.assistant.AssistantFailure
import dev.smartdialer.domain.assistant.AssistantOutcome
import dev.smartdialer.domain.assistant.AssistantPhase
import dev.smartdialer.domain.assistant.AssistantScript
import dev.smartdialer.domain.assistant.CallerFacts
import dev.smartdialer.domain.assistant.InterruptReason
import dev.smartdialer.domain.assistant.MessageTrigger
import dev.smartdialer.domain.assistant.NotStartedReason
import dev.smartdialer.domain.assistant.Reply
import dev.smartdialer.domain.assistant.RingReason
import dev.smartdialer.domain.recording.InjectResult
import dev.smartdialer.domain.rules.ContactStatus
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.model.CallDirection
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.ConsentAction
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.RecordingRuleSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import dev.smartdialer.domain.telecom.CallAction as Action

class AssistantFailureTest {
    private val script = AssistantScript()

    /** The user is rung without a dead line: once, then the call is ended. */
    private fun AssistantRig.assertRungThenEnded(failure: AssistantFailure) {
        until { alert.ringing != null }
        assertEquals(RingReason.Failed(failure), alert.ringing)
        assertEquals(0, caller.running)
        assertFalse(state!!.recording)
        assertFalse(state!!.repliesAllowed)
        assertEquals(CallState.Active, phone.call(CALL)?.state)
        val since = time.elapsed()
        until { outcome != null }
        assertTrue(time.elapsed().minus(since).seconds <= 45)
        assertEquals(AssistantOutcome.Failed(failure), outcome)
        assertEquals(Action.End, phone.actionsOn(CALL).last())
        assertNull(phone.call(CALL))
        seconds(10)
        assertEquals(failure, history.reports.single().failure)
        assertArchiveSettled()
        assertQuiet()
    }

    @Test
    fun `a notice that does not play rings the user and records nothing`() {
        for (result in listOf(InjectResult.Unavailable, InjectResult.Failed, InjectResult.Interrupted)) {
            everyWiring {
                noticeInjector.result = result
                takeMessage()
                assertRungThenEnded(AssistantFailure.NoticeFailed)
                assertNothingKept()
                // Nothing more is spoken on a line that cannot be spoken into.
                assertTrue(injector.playbacks.isEmpty())
            }
        }
    }

    @Test
    fun `a notice that never ends is cut off`() = everyWiring {
        noticeInjector.hangs = true
        screen()
        seconds(80)
        assertNull(alert.ringing)
        assertRungThenEnded(AssistantFailure.NoticeTimedOut)
        assertTrue(noticeInjector.playbacks.single().cancelled)
        assertNothingKept()
    }

    @Test
    fun `facts that never reach the recorder do not leave the caller waiting`() = rig {
        reportsCalls = false
        takeMessage()
        assertRungThenEnded(AssistantFailure.NoticeTimedOut)
    }

    @Test
    fun `a phone that cannot speak the notice rings the user`() = everyWiring {
        canSpeakNotice = false
        report()
        takeMessage()
        assertRungThenEnded(AssistantFailure.CannotSpeak)
        assertTrue(injector.playbacks.isEmpty())
        assertNothingKept()
    }

    @Test
    fun `speech that does not reach the caller rings the user`() {
        val faults = listOf<AssistantRig.() -> Unit>(
            { injector.result = InjectResult.Unavailable },
            { injector.result = InjectResult.Failed },
            { injector.result = InjectResult.Interrupted },
            { injector.throws = true },
            { injector.hangs = true },
            { voice.silentOn += script.messageInvitation },
            { voice.failsOn += script.messageInvitation },
        )
        for (fault in faults) {
            everyWiring {
                fault()
                takeMessage()
                assertRungThenEnded(AssistantFailure.SpeechFailed)
                assertTrue(archive.kept.isEmpty())
            }
        }
    }

    @Test
    fun `an injector that will not stop does not hold the assistant up`() = rig {
        injector.hangs = true
        injector.ignoresCancellation = true
        takeMessage()
        until { alert.ringing != null }
        until { outcome != null }
        assertEquals(Action.End, phone.actionsOn(CALL).last())
        injector.playbacks.forEach { it.finish() }
        run()
        assertQuiet()
    }

    @Test
    fun `taking over does not wait for an injector that will not stop`() = everyWiring {
        injector.hangs = true
        injector.ignoresCancellation = true
        takeMessage()
        until { injector.playing == 1 }
        assistant.takeOver(CALL)
        run()
        assertEquals(AssistantOutcome.TakenOver, outcome)
        assertFalse(phone.muted)
        assertEquals(0, caller.running)
        injector.playbacks.single().finish()
        seconds(60)
        assertEquals(listOf(Action.Answer), phone.actionsOn(CALL))
        assertQuiet()
    }

    @Test
    fun `taking over stops the sound at once`() = everyWiring {
        injector.hangs = true
        takeMessage()
        until { injector.playing == 1 }
        assistant.takeOver(CALL)
        run()
        assertTrue(injector.playbacks.single().cancelled)
        assertQuiet()
    }

    @Test
    fun `a capture that fails, stalls or ends rings the user`() {
        val faults = listOf<AssistantRig.() -> Unit>(
            { caller.fails = true },
            { caller.stalls = true },
            { caller.ends = true },
        )
        for (fault in faults) {
            everyWiring {
                takeMessage()
                untilListening()
                callerSays("Hello")
                fault()
                assertRungThenEnded(AssistantFailure.CaptureFailed)
                // What was heard is kept, marked as cut short.
                assertFalse(archive.kept.single().contents!!.complete)
            }
        }
    }

    @Test
    fun `storage that fails rings the user`() {
        val faults = listOf<AssistantRig.() -> Unit>(
            { archive.failsOpen = true },
            { archive.hangsOpen = true },
            { archive.failsAudio = true },
        )
        for (fault in faults) {
            everyWiring {
                fault()
                takeMessage()
                assertRungThenEnded(AssistantFailure.StorageFailed)
            }
        }
    }

    @Test
    fun `recording rules that change during a message stop it`() = everyWiring {
        takeMessage()
        untilListening()
        callerSays("Hello")
        rules = RecordingRuleSettings(everyone = ConsentAction.Off)
        report()
        assertRungThenEnded(AssistantFailure.RecordingStopped)
        assertFalse(archive.kept.single().contents!!.complete)
    }

    @Test
    fun `a recording stopped by hand stops the assistant`() = everyWiring {
        takeMessage()
        untilListening()
        recorder.stop(CALL)
        assertRungThenEnded(AssistantFailure.RecordingStopped)
    }

    @Test
    fun `taking over while the user is rung stops everything`() = everyWiring {
        injector.next += InjectResult.Failed
        takeMessage()
        until { alert.ringing != null }
        assistant.takeOver(CALL)
        run()
        assertQuiet()
        seconds(120)
        assertEquals(listOf(Action.Answer), phone.actionsOn(CALL))
    }

    @Test
    fun `an alert that fails ends the call rather than leaving it`() = rig {
        alert.throws = true
        caller.fails = true
        takeMessage()
        assertEquals(AssistantOutcome.Failed(AssistantFailure.CaptureFailed), untilOver())
        assertEquals(Action.End, phone.actionsOn(CALL).last())
        assertQuiet()
    }

    @Test
    fun `a call the phone will not end stays with the user`() {
        for (refuses in listOf(true, false)) {
            everyWiring {
                phone.refusesEnd = refuses
                phone.keepsCallsOnEnd = true
                takeMessage()
                until { alert.ringing == RingReason.CouldNotEnd }
                seconds(300)
                assertTrue(assistant.owns(CALL))
                assistant.takeOver(CALL)
                run()
                assertQuiet()
            }
        }
    }

    @Test
    fun `an emergency callback or number is never answered`() {
        val calls = listOf<AssistantRig.() -> CallerFacts>(
            {
                phone.ring(emergencyCallback = true)
                STRANGER
            },
            {
                phone.ring(party = Party.Known(FAKE_EMERGENCY_NUMBER))
                STRANGER
            },
            {
                phone.ring()
                CallerFacts(ContactStatus.NotContact, possibleEmergencyCallback = true)
            },
        )
        for (arrange in calls) {
            everyWiring {
                val facts = arrange()
                run()
                assertEquals(NotStartedReason.Emergency, assistant.screen(CALL, facts))
                assertEquals(NotStartedReason.Emergency, assistant.screen(CALL, facts, automatic = true))
                assertEquals(
                    NotStartedReason.Emergency,
                    assistant.takeMessage(CALL, facts, MessageTrigger.Missed),
                )
                assistant.watchForMissed(CALL, facts)
                seconds(120)
                assertTrue(phone.sent.isEmpty())
                assertTrue(voice.texts.isEmpty())
            }
        }
    }

    @Test
    fun `a call flagged as an emergency callback before it is answered is let go`() = everyWiring {
        voice.hangsOnCheck = true
        screen()
        phone.change(CALL) { it.copy(emergencyCallback = true) }
        run()
        assertEquals(AssistantOutcome.NotStarted(NotStartedReason.Emergency), outcome)
        seconds(120)
        assertTrue(phone.sent.isEmpty())
        assertQuiet()
    }

    @Test
    fun `a call that turns out to be an emergency callback is left to the user and never ended`() {
        for (at in listOf(0L, 2_000L, 4_500L, 8_000L, 20_000L)) {
            everyWiring {
                takeMessage()
                advance(at)
                phone.change(CALL) { it.copy(emergencyCallback = true) }
                run()
                assertEquals(AssistantPhase.RingingUser(RingReason.Emergency), phase)
                assertEquals(RingReason.Emergency, alert.ringing)
                assertFalse(phone.muted)
                assertEquals(0, injector.playing)
                assertEquals(0, noticeInjector.playing)
                assertEquals(0, caller.running)
                val spoken = voice.texts.size
                seconds(600)
                assertEquals(AssistantPhase.RingingUser(RingReason.Emergency), phase)
                assertEquals(listOf(Action.Answer), phone.actionsOn(CALL))
                assertEquals(spoken, voice.texts.size)
                assertFalse(phone.muted)
                assertFalse(assistant.reply(CALL, Reply.CallYouBack))
                assertFalse(assistant.reportSpam(CALL))
                assertTrue(spam.reported.isEmpty())
                assistant.takeOver(CALL)
                run()
                assertQuiet()
            }
        }
    }

    @Test
    fun `an emergency call made meanwhile stops the assistant and frees the microphone`() = everyWiring {
        takeMessage()
        untilListening()
        phone.add(
            PhoneCall(
                CallId("urgent"),
                Party.Known(FAKE_EMERGENCY_NUMBER),
                CallState.Dialing,
                CallDirection.Outgoing,
            ),
        )
        run()
        assertEquals(AssistantOutcome.Interrupted(InterruptReason.Emergency), outcome)
        assertQuiet()
        seconds(120)
        assertEquals(listOf(Action.Answer), phone.actionsOn(CALL))
        assertTrue(phone.actionsOn(CallId("urgent")).isEmpty())
    }

    @Test
    fun `hold and another call make the assistant step back`() {
        val events = listOf<Pair<InterruptReason, AssistantRig.() -> Unit>>(
            InterruptReason.Held to { phone.setState(CALL, CallState.Holding) },
            InterruptReason.OtherCall to {
                phone.add(PhoneCall(CallId("other"), Party.Hidden, CallState.Dialing, CallDirection.Outgoing))
            },
            InterruptReason.OtherCall to { phone.change(CALL) { it.copy(parent = CallId("conference")) } },
        )
        for ((reason, happen) in events) {
            everyWiring {
                screen()
                untilListening()
                happen()
                run()
                assertEquals(AssistantOutcome.Interrupted(reason), outcome)
                assertQuiet()
            }
        }
    }

    @Test
    fun `nothing is taken while another call is under way`() = rig {
        phone.add(PhoneCall(CallId("other"), Party.Hidden, CallState.Active, CallDirection.Outgoing))
        ringing()
        assertEquals(NotStartedReason.Busy, assistant.screen(CALL, STRANGER))
    }

    @Test
    fun `a failure while a reply is waiting is not lost`() = rig {
        screen()
        untilListening()
        assistant.reply(CALL, Reply.WhoIsThis)
        run()
        caller.fails = true
        assertRungThenEnded(AssistantFailure.CaptureFailed)
    }

    @Test
    fun `an engine that fails during a message is not fatal`() = rig {
        transcriber.broken = EngineProblem.LoadFailed(dev.smartdialer.model.ModelKind.LiveTranscription)
        takeMessage()
        untilListening()
        caller.talk()
        assertEquals(AssistantOutcome.MessageTaken, untilOver())
        val gap = saved().single { it.isGap }
        assertEquals(gap.text, archive.kept.single().contents!!.transcript)
        assertFalse(archive.kept.single().contents!!.transcriptComplete)
    }
}
