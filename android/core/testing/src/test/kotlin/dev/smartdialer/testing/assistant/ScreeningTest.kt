package dev.smartdialer.testing.assistant

import dev.smartdialer.domain.assistant.AssistantFailure
import dev.smartdialer.domain.assistant.AssistantMode
import dev.smartdialer.domain.assistant.AssistantOutcome
import dev.smartdialer.domain.assistant.AssistantPhase
import dev.smartdialer.domain.assistant.AssistantScript
import dev.smartdialer.domain.assistant.AutomaticChoice
import dev.smartdialer.domain.assistant.CallerFacts
import dev.smartdialer.domain.assistant.NotStartedReason
import dev.smartdialer.domain.assistant.Reply
import dev.smartdialer.domain.assistant.RingReason
import dev.smartdialer.domain.recording.InjectResult
import dev.smartdialer.domain.recording.RECORDING_NOTICE
import dev.smartdialer.domain.recording.RecordingState
import dev.smartdialer.domain.rules.ContactStatus
import dev.smartdialer.domain.rules.RuleDecision
import dev.smartdialer.domain.rules.RuleReason
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.ConsentAction
import dev.smartdialer.model.ConsentRecord
import dev.smartdialer.model.MessageOrigin
import dev.smartdialer.model.ModelKind
import dev.smartdialer.model.NoticeOccasion
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonScreening
import dev.smartdialer.model.RecordingRuleSettings
import dev.smartdialer.model.RuleAction
import dev.smartdialer.model.Speaker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import dev.smartdialer.domain.telecom.CallAction as Action

class ScreeningTest {
    private val script = AssistantScript()
    private val screenRule = RuleDecision(RuleAction.Screen, RuleReason.UnknownCaller)

    private fun AssistantRig.automatic(caller: CallerFacts = STRANGER) {
        ringing()
        assertEquals(AutomaticChoice.ScreenNow, assistant.incoming(CALL, caller, screenRule))
        run()
    }

    private fun AssistantRig.untilRinging(reason: RingReason) {
        until { alert.ringing != null }
        assertEquals(reason, alert.ringing)
    }

    @Test
    fun `screening opens with the notice, then asks who is calling`() = everyWiring {
        screen()
        assertEquals(AssistantPhase.GivingNotice, phase)
        assertFalse(state!!.repliesAllowed)
        assertFalse(assistant.reply(CALL, Reply.WhoIsThis))
        assertEquals("${script.screeningGreeting} $RECORDING_NOTICE", state!!.lines.single().text)
        advance(3_900)
        assertNothingKept()

        untilListening()
        assertTrue(state!!.recording)
        assertTrue(state!!.repliesAllowed)
        assertEquals(
            listOf(script.screeningGreeting, RECORDING_NOTICE, script.screeningInvitation),
            voice.texts,
        )
        callerSays("A delivery.")
        assertEquals("A delivery.", state!!.lines.last().text)
        assertEquals(Speaker.Them, state!!.lines.last().speaker)
        val grant = (recording() as RecordingState.Recording).grant
        assertEquals(NoticeOccasion.Screening, (grant.consent as ConsentRecord.NoticeGiven).occasion)
    }

    @Test
    fun `the user's own opening words keep the notice after them`() = rig {
        setScreening { it.copy(script = "Alex's assistant here.") }
        screen()
        untilListening()
        assertEquals(listOf("Alex's assistant here.", RECORDING_NOTICE), voice.texts.take(2))
    }

    @Test
    fun `replies are spoken in order and shown`() = everyWiring {
        screen()
        untilListening()
        assertTrue(assistant.reply(CALL, Reply.WhoIsThis))
        assertTrue(assistant.reply(CALL, Reply.IsItUrgent))
        run()
        assertEquals(script.whoIsThis, voice.texts.last())
        untilListening()
        seconds(2)
        assertEquals(listOf(script.whoIsThis, script.isItUrgent), voice.texts.takeLast(2))
        assertEquals(1, injector.most)
        assertEquals(script.isItUrgent, saved().last().text)
        assertEquals(Speaker.Assistant, saved().last().speaker)
        assertTrue(phone.muted)
    }

    @Test
    fun `I'll call you back says so and ends the call`() = everyWiring {
        screen()
        untilListening()
        callerSays("It's about the car.")
        assistant.reply(CALL, Reply.CallYouBack)
        assertEquals(AssistantOutcome.EndedByReply, untilOver())
        assertEquals(script.callYouBack, voice.texts.last())
        assertEquals(listOf(Action.Answer, Action.End), phone.actionsOn(CALL))
        assertEquals(CallKind.Screened, history.reports.single().kind)
        assertEquals(MessageOrigin.Screened, archive.kept.single().header.origin)
        assertQuiet()
    }

    @Test
    fun `please leave a message goes on as a message, and its audio is saved from then on`() = everyWiring {
        screen()
        untilListening()
        callerSays("It's about the car.")
        seconds(2)
        val entry = archive.entries.single()
        assertFalse(entry.keeping)
        assistant.reply(CALL, Reply.LeaveMessage)
        run()
        untilListening()
        assertEquals(AssistantMode.TakingMessage, state!!.mode)
        assertFalse(state!!.repliesAllowed)
        assertTrue(entry.keeping)
        callerSays("Ring me on Monday.")
        assertEquals(AssistantOutcome.MessageTaken, untilOver())
        assertEquals("It's about the car.\nRing me on Monday.", entry.contents!!.transcript)
        assertTrue(entry.audio > Duration.ZERO)
        assertEquals(entry.audio, entry.contents!!.duration)
        assertEquals(CallKind.Screened, history.reports.single().kind)
        assertEquals(1, archive.entries.size)
        assertQuiet()
    }

    @Test
    fun `screening audio is saved only when switched on`() {
        rig {
            screen()
            untilListening()
            callerSays("Hello")
            phone.remove(CALL)
            untilOver()
            val entry = archive.kept.single()
            assertFalse(entry.keeping)
            assertEquals("Hello", entry.contents!!.transcript)
        }
        rig {
            setScreening { it.copy(saveAudio = true) }
            screen()
            untilListening()
            callerSays("Hello")
            seconds(2)
            phone.remove(CALL)
            untilOver()
            assertTrue(archive.kept.single().audio >= Duration.ofSeconds(2))
        }
    }

    @Test
    fun `a screening in which nothing was heard leaves no message`() = rig {
        setScreening { it.copy(saveAudio = true) }
        screen()
        untilListening()
        seconds(3)
        phone.remove(CALL)
        untilOver()
        assertTrue(archive.entries.single().discarded)
    }

    @Test
    fun `the switch hides the caller's words`() = rig {
        setScreening { it.copy(liveTranscript = false) }
        screen()
        assertFalse(state!!.showTranscript)
    }

    @Test
    fun `where the rule is not to record, screening says so and rings the phone`() = everyWiring {
        rules = RecordingRuleSettings(everyone = ConsentAction.Off)
        report()
        screen()
        until { alert.ringing != null }
        assertTrue(alert.ringing is RingReason.RecordingRefused)
        assertEquals(listOf(script.screeningRefusal), voice.texts)
        assertTrue(state!!.refusal != null)
        assertFalse(state!!.repliesAllowed)
        assertNothingKept()
        assertTrue(assistant.takeOver(CALL))
        run()
        assertEquals(AssistantOutcome.TakenOver, outcome)
        assertEquals(listOf(Action.Answer), phone.actionsOn(CALL))
        seconds(120)
        assertEquals(listOf(Action.Answer), phone.actionsOn(CALL))
        assertQuiet()
    }

    @Test
    fun `a refused screening nobody takes ends with a goodbye`() = rig {
        rules = RecordingRuleSettings(everyone = ConsentAction.Off)
        report()
        screen()
        assertEquals(AssistantOutcome.Unanswered, untilOver())
        assertEquals(listOf(script.screeningRefusal, script.unavailableGoodbye), voice.texts)
        assertEquals(Action.End, phone.actionsOn(CALL).last())
        assertNothingKept()
        assertEquals(CallKind.Screened, history.reports.single().kind)
    }

    @Test
    fun `automatic screening rings the user once the caller has answered`() = everyWiring {
        automatic()
        untilListening()
        callerSays("It's the plumber.")
        seconds(3)
        assertNull(alert.ringing)
        untilRinging(RingReason.CallerAnswered)
        assertEquals(script.pleaseHold, voice.texts.last())
        assertTrue(state!!.repliesAllowed)
        // Still listening while it rings.
        callerSays("I'm outside.")
        assertEquals("I'm outside.", state!!.lines.last().text)
        assertEquals(AssistantPhase.RingingUser(RingReason.CallerAnswered), phase)

        assertTrue(assistant.takeOver(CALL))
        run()
        assertQuiet()
        untilOver()
        assertEquals(CallKind.Incoming, history.reports.single().kind)
        assertTrue(archive.kept.single().contents!!.answeredByUser)
        assertEquals(listOf(Action.Answer), phone.actionsOn(CALL))
    }

    @Test
    fun `an unanswered screening takes a message`() = rig {
        automatic()
        untilListening()
        callerSays("It's the plumber.")
        untilRinging(RingReason.CallerAnswered)
        until { script.leaveMessageNow in voice.texts }
        assertNull(alert.ringing)
        untilListening()
        assertEquals(AssistantMode.TakingMessage, state!!.mode)
        callerSays("Tomorrow at nine.")
        assertEquals(AssistantOutcome.MessageTaken, untilOver())
        assertTrue(archive.kept.single().audio > Duration.ZERO)
    }

    @Test
    fun `with messages off, an unanswered screening says goodbye`() = rig {
        setTakeMessage { it.copy(onMissed = false) }
        automatic()
        untilListening()
        callerSays("It's the plumber.")
        assertEquals(AssistantOutcome.Unanswered, untilOver())
        assertEquals(script.unavailableGoodbye, voice.texts.last())
        assertEquals(Action.End, phone.actionsOn(CALL).last())
        assertQuiet()
    }

    @Test
    fun `replies work while the user is being rung`() = rig {
        automatic()
        untilListening()
        callerSays("It's the plumber.")
        untilRinging(RingReason.CallerAnswered)
        assistant.reply(CALL, Reply.WhoIsThis)
        run()
        assertEquals(script.whoIsThis, voice.texts.last())
        seconds(2)
        assertEquals(RingReason.CallerAnswered, alert.ringing)
        assistant.reply(CALL, Reply.CallYouBack)
        run()
        assertNull(alert.ringing)
        assertEquals(AssistantOutcome.EndedByReply, untilOver())
    }

    @Test
    fun `leaving a message while ringing stops the ringing`() = rig {
        automatic()
        untilListening()
        callerSays("Hi")
        untilRinging(RingReason.CallerAnswered)
        assistant.reply(CALL, Reply.LeaveMessage)
        run()
        assertNull(alert.ringing)
        untilListening()
        assertEquals(AssistantMode.TakingMessage, state!!.mode)
    }

    @Test
    fun `a user who replies during automatic screening is not rung over their shoulder`() = rig {
        automatic()
        untilListening()
        assistant.reply(CALL, Reply.WhoIsThis)
        run()
        untilListening()
        callerSays("Sam")
        seconds(10)
        assertNull(alert.ringing)
    }

    @Test
    fun `an unknown caller who says nothing is asked, then the user is rung`() = everyWiring {
        automatic()
        untilListening()
        seconds(9)
        assertTrue(script.stillThere in voice.texts)
        untilRinging(RingReason.CallerSilent)
        assertEquals(1, voice.texts.count { it == script.stillThere })
    }

    @Test
    fun `a caller who answers the second question is passed on`() = rig {
        automatic()
        untilListening()
        seconds(10)
        untilListening()
        callerSays("Oh, hello")
        untilRinging(RingReason.CallerAnswered)
    }

    @Test
    fun `a silent likely spam caller is hung up on`() = rig {
        automatic(CallerFacts(ContactStatus.NotContact, likelySpam = true))
        assertEquals(AssistantOutcome.SilentCaller, untilOver())
        assertTrue(alert.reasons.isEmpty())
        assertEquals(Action.End, phone.actionsOn(CALL).last())
        assertQuiet()
    }

    @Test
    fun `a caller who goes on and on is passed on`() = rig {
        automatic()
        untilListening()
        caller.talk(Duration.ofMinutes(5))
        seconds(40)
        assertNull(alert.ringing)
        untilRinging(RingReason.TimeLimit)
    }

    @Test
    fun `manual screening waits for the user while the caller pauses`() = rig {
        screen()
        untilListening()
        callerSays("Hello")
        seconds(19)
        assertNull(alert.ringing)
        assertFalse(script.stillThere in voice.texts)
        seconds(3)
        assertTrue(script.stillThere in voice.texts)
        callerSays("Yes")
        seconds(22)
        // Asked again, because they answered in between.
        assertEquals(2, voice.texts.count { it == script.stillThere })
        untilRinging(RingReason.CallerSilent)
    }

    @Test
    fun `manual screening has a longest length`() = rig {
        screen()
        untilListening()
        caller.talk(Duration.ofMinutes(10))
        seconds(100)
        assertNull(alert.ringing)
        untilRinging(RingReason.TimeLimit)
        until { outcome != null }
        assertQuiet()
    }

    @Test
    fun `contacts are never screened automatically, but may be by hand`() {
        rig {
            ringing()
            val contact = CallerFacts(ContactStatus.Contact)
            assertEquals(NotStartedReason.Contact, assistant.screen(CALL, contact, automatic = true))
            val unsure = CallerFacts(ContactStatus.Unknown)
            assertEquals(NotStartedReason.Contact, assistant.screen(CALL, unsure, automatic = true))
            assertEquals(AutomaticChoice.Ring, assistant.incoming(CALL, contact, screenRule))
            assertTrue(phone.sent.isEmpty())
            assertNull(assistant.screen(CALL, contact))
        }
        rig {
            phone.ring(party = Party.Hidden)
            run()
            assertNull(assistant.screen(CALL, CallerFacts(), automatic = true))
        }
    }

    @Test
    fun `someone chosen to be never screened is refused, by hand too`() {
        rig {
            ringing()
            val never = STRANGER.copy(screening = PersonScreening.Never)
            assertEquals(NotStartedReason.NeverScreened, assistant.screen(CALL, never))
            assertEquals(AutomaticChoice.Ring, assistant.incoming(CALL, never, screenRule))
            assertTrue(phone.sent.isEmpty())
        }
        rig {
            ringing()
            val ring = STRANGER.copy(screening = PersonScreening.Ring)
            assertEquals(AutomaticChoice.Ring, assistant.incoming(CALL, ring, screenRule))
            assertTrue(phone.sent.isEmpty())
            assertNull(assistant.screen(CALL, ring))
        }
    }

    @Test
    fun `screening that cannot write the caller's words rings the user`() {
        everyWiring {
            screen()
            untilListening()
            callerSays("Hel")
            transcriber.fail()
            untilRinging(RingReason.Failed(AssistantFailure.TranscriptFailed))
            assertTrue(state!!.transcriptFailed)
            assertEquals(script.pleaseHold, voice.texts.last())
            assertEquals(AssistantOutcome.Failed(AssistantFailure.TranscriptFailed), untilOver())
            assertQuiet()
        }
        everyWiring {
            transcriber.broken = EngineProblem.ModelMissing(ModelKind.LiveTranscription)
            screen()
            untilRinging(RingReason.Failed(AssistantFailure.TranscriptFailed))
        }
    }

    @Test
    fun `report spam ends the call at any time`() {
        for (after in listOf(0L, 2_000L, 6_000L)) {
            everyWiring {
                screen()
                advance(after)
                assertTrue(assistant.reportSpam(CALL))
                run()
                assertEquals(AssistantOutcome.SpamReported, outcome)
                assertEquals(CALL, spam.reported.single().first)
                assertEquals(Action.End, phone.actionsOn(CALL).last())
                assertQuiet()
                seconds(10)
                assertArchiveSettled()
                if (after < 4_000) assertNothingKept()
            }
        }
    }

    @Test
    fun `reply buttons are for this call only`() = rig {
        screen()
        untilListening()
        assertFalse(assistant.reply(dev.smartdialer.model.CallId("other"), Reply.WhoIsThis))
        assertFalse(assistant.takeOver(dev.smartdialer.model.CallId("other")))
        assertTrue(assistant.owns(CALL))
    }

    @Test
    fun `a reply that does not reach the caller rings the user`() = rig {
        screen()
        untilListening()
        injector.result = InjectResult.Interrupted
        assistant.reply(CALL, Reply.WhoIsThis)
        untilRinging(RingReason.Failed(AssistantFailure.SpeechFailed))
        assertFalse(state!!.lines.any { it.text == script.whoIsThis })
        assertEquals(AssistantOutcome.Failed(AssistantFailure.SpeechFailed), untilOver())
        assertQuiet()
    }

    @Test
    fun `custom typed TTS reply is spoken during screening and recorded as Me`() = everyWiring {
        screen()
        untilListening()
        assertFalse(assistant.sayCustom(CALL, "   "))
        assertTrue(assistant.sayCustom(CALL, "Leave the package by the side gate."))
        run()
        untilListening()
        assertEquals("Leave the package by the side gate.", voice.texts.last())
        assertEquals("Leave the package by the side gate.", saved().last().text)
        assertEquals(Speaker.Me, saved().last().speaker)
        assertTrue(phone.muted)
    }

    @Test
    fun `TellMeMore and OneMoment follow-up buttons speak and keep listening`() = rig {
        screen()
        untilListening()
        assertTrue(assistant.reply(CALL, Reply.TellMeMore))
        assertTrue(assistant.reply(CALL, Reply.OneMoment))
        run()
        untilListening()
        seconds(2)
        assertEquals(listOf(script.tellMeMore, script.oneMoment), voice.texts.takeLast(2))
        assertTrue(assistant.owns(CALL))
    }
}
