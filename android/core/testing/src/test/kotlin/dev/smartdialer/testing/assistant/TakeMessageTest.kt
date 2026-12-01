package dev.smartdialer.testing.assistant

import dev.smartdialer.domain.assistant.AssistantFailure
import dev.smartdialer.domain.assistant.AssistantMode
import dev.smartdialer.domain.assistant.AssistantOutcome
import dev.smartdialer.domain.assistant.AssistantPhase
import dev.smartdialer.domain.assistant.AssistantScript
import dev.smartdialer.domain.assistant.AutomaticChoice
import dev.smartdialer.domain.assistant.CallerFacts
import dev.smartdialer.domain.assistant.MessageTrigger
import dev.smartdialer.domain.assistant.NotStartedReason
import dev.smartdialer.domain.assistant.Reply
import dev.smartdialer.domain.assistant.RingReason
import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.domain.recording.ConsentReason
import dev.smartdialer.domain.recording.RECORDING_NOTICE
import dev.smartdialer.domain.recording.RecordingState
import dev.smartdialer.domain.rules.ContactStatus
import dev.smartdialer.domain.rules.RuleDecision
import dev.smartdialer.domain.rules.RuleReason
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.CallState
import dev.smartdialer.model.ConsentAction
import dev.smartdialer.model.ConsentRecord
import dev.smartdialer.model.MessageOrigin
import dev.smartdialer.model.NoticeOccasion
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RecordingRuleSettings
import dev.smartdialer.model.RuleAction
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.VoiceId
import dev.smartdialer.testing.recording.ONE_PARTY_NUMBER
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Duration
import dev.smartdialer.domain.telecom.CallAction as Action

class TakeMessageTest {
    private val script = AssistantScript()
    private val doNotRecord = RecordingRuleSettings(everyone = ConsentAction.Off)

    @Test
    fun `a caller hears the greeting and the notice, leaves a message and hangs up`() = everyWiring {
        takeMessage()
        assertEquals(AssistantPhase.GivingNotice, phase)
        assertEquals(listOf(Action.Answer), phone.actionsOn(CALL))
        assertTrue(phone.muted)
        advance(3_900)
        // Nothing before the notice has finished.
        assertNothingKept()
        assertFalse(transcriber.listening)

        untilListening()
        assertEquals(
            listOf(script.messageGreeting, RECORDING_NOTICE, script.messageInvitation),
            voice.texts,
        )
        callerSays("It’s Sam, call me.")
        seconds(2)
        phone.remove(CALL)

        assertEquals(AssistantOutcome.CallerLeft, untilOver())
        assertQuiet()
        val entry = archive.kept.single()
        assertEquals(MessageOrigin.TakenHere, entry.header.origin)
        assertEquals(NoticeOccasion.TakingMessage, (entry.consent as ConsentRecord.NoticeGiven).occasion)
        val contents = checkNotNull(entry.contents)
        assertEquals("It’s Sam, call me.", contents.transcript)
        assertTrue(contents.complete)
        assertTrue(contents.transcriptComplete)
        assertFalse(contents.answeredByUser)
        assertTrue(contents.duration >= Duration.ofSeconds(2))
        assertEquals(contents.duration, entry.audio)
        assertEquals(listOf(Speaker.Assistant, Speaker.Them), saved().map { it.speaker })
        val report = history.reports.single()
        assertEquals(CallKind.Rejected, report.kind)
        assertEquals(entry.consent, report.consent)
        assertTrue(report.messageKept)
        // The call was gone: nothing more was asked of it.
        assertEquals(listOf(Action.Answer), phone.actionsOn(CALL))
    }

    @Test
    fun `hanging up during the notice keeps nothing`() = everyWiring {
        takeMessage(MessageTrigger.Missed)
        advance(3_999)
        phone.remove(CALL)

        assertEquals(AssistantOutcome.CallerLeft, untilOver())
        assertQuiet()
        assertNothingKept()
        val report = history.reports.single()
        assertNull(report.consent)
        assertFalse(report.messageKept)
        assertEquals(CallKind.Missed, report.kind)
    }

    @Test
    fun `a pause after the caller has spoken ends the message with a goodbye`() = everyWiring {
        takeMessage()
        untilListening()
        callerSays("Hello")
        seconds(9)
        assertEquals(AssistantPhase.Listening, phase)

        assertEquals(AssistantOutcome.MessageTaken, untilOver())
        assertEquals(script.messageGoodbye, voice.texts.last())
        assertEquals(listOf(Action.Answer, Action.End), phone.actionsOn(CALL))
        assertTrue(archive.kept.single().contents!!.complete)
        assertQuiet()
    }

    @Test
    fun `a silent caller is asked once, then the call ends and nothing is kept`() = everyWiring {
        takeMessage(MessageTrigger.Missed)
        untilListening()
        seconds(7)
        assertFalse(script.stillThere in voice.texts)
        seconds(2)
        assertTrue(script.stillThere in voice.texts)

        assertEquals(AssistantOutcome.NothingSaid, untilOver())
        assertEquals(1, voice.texts.count { it == script.stillThere })
        assertTrue(archive.entries.single().discarded)
        assertFalse(history.reports.single().messageKept)
        assertEquals(Action.End, phone.actionsOn(CALL).last())
        assertQuiet()
    }

    @Test
    fun `a caller who answers the question is listened to`() = rig {
        takeMessage()
        untilListening()
        seconds(9)
        untilListening()
        callerSays("Yes, still here")
        assertEquals(AssistantOutcome.MessageTaken, untilOver())
        assertEquals("Yes, still here", archive.kept.single().contents!!.transcript)
    }

    @Test
    fun `sound alone keeps a message when no words come out`() = rig {
        takeMessage()
        untilListening()
        caller.talk(Duration.ofSeconds(5))
        assertEquals(AssistantOutcome.MessageTaken, untilOver())
        val contents = archive.kept.single().contents!!
        assertNull(contents.transcript)
        assertTrue(contents.duration > Duration.ofSeconds(10))
    }

    @Test
    fun `a message has a longest length`() = everyWiring {
        takeMessage()
        untilListening()
        caller.talk(Duration.ofMinutes(10))
        until { outcome != null }
        seconds(10)

        assertEquals(AssistantOutcome.MessageTaken, outcome)
        assertEquals(script.timeUpGoodbye, voice.texts.last())
        val length = archive.kept.single().audio
        assertTrue("$length", length in Duration.ofSeconds(175)..Duration.ofSeconds(182))
        assertQuiet()
    }

    @Test
    fun `where the rule is not to record, the caller is asked to text or call back and nothing is kept`() =
        everyWiring {
            rules = doNotRecord
            report()
            takeMessage(MessageTrigger.Missed)
            val outcome = untilOver()

            assertTrue(outcome is AssistantOutcome.Declined)
            assertEquals(listOf(script.messageRefusal), voice.texts)
            assertEquals(0, noticeInjector.playbacks.size)
            assertEquals(listOf(Action.Answer, Action.End), phone.actionsOn(CALL))
            assertNothingKept()
            val entry = history.reports.single()
            assertEquals(CallKind.Rejected, entry.kind)
            assertNull(entry.consent)
            assertFalse(entry.messageKept)
            assertTrue(alert.reasons.isEmpty())
            assertQuiet()
        }

    @Test
    fun `a call involving Australia is refused whatever is set`() = rig {
        phone.ring(party = Party.Known(PhoneNumber("+61 2 5550 1234")))
        run()
        assistant.takeMessage(CALL, STRANGER, MessageTrigger.Declined)
        val outcome = untilOver() as AssistantOutcome.Declined
        assertTrue(outcome.reason is ConsentReason.RecordingOffRegion)
        assertNothingKept()
    }

    @Test
    fun `the notice is given even where every side is one-party`() = rig {
        phone.ring(party = Party.Known(PhoneNumber(ONE_PARTY_NUMBER)))
        run()
        assistant.takeMessage(CALL, STRANGER, MessageTrigger.Declined)
        untilListening()
        assertTrue(RECORDING_NOTICE in voice.texts)
        assertTrue(archive.entries.single().consent is ConsentRecord.NoticeGiven)
    }

    @Test
    fun `a refusal that cannot be spoken rings the user`() = rig {
        rules = doNotRecord
        report()
        injector.result = dev.smartdialer.domain.recording.InjectResult.Failed
        takeMessage()
        until { alert.ringing != null }
        assertEquals(RingReason.Failed(AssistantFailure.SpeechFailed), alert.ringing)
        assertEquals(AssistantOutcome.Failed(AssistantFailure.SpeechFailed), untilOver())
        assertNothingKept()
        assertQuiet()
    }

    @Test
    fun `a missed call is answered after 25 seconds`() = everyWiring {
        ringing()
        val decision = RuleDecision(RuleAction.Allow, RuleReason.NothingMatched)
        assertEquals(AutomaticChoice.OfferScreening, assistant.incoming(CALL, STRANGER, decision))
        advance(24_999)
        assertTrue(phone.sent.isEmpty())
        advance(1)
        assertEquals(listOf(Action.Answer), phone.actionsOn(CALL))
        assertTrue(assistant.owns(CALL))
    }

    @Test
    fun `a contact who is missed gets a message too`() = rig {
        ringing()
        assistant.watchForMissed(CALL, CallerFacts(ContactStatus.Contact))
        seconds(26)
        assertTrue(assistant.owns(CALL))
    }

    @Test
    fun `no message is taken when missed calls are switched off, answered or gone`() {
        rig {
            ringing()
            assistant.watchForMissed(CALL, STRANGER)
            seconds(10)
            phone.connect(CALL)
            seconds(60)
            assertTrue(phone.sent.isEmpty())
        }
        rig {
            ringing()
            assistant.watchForMissed(CALL, STRANGER)
            seconds(10)
            phone.remove(CALL)
            seconds(60)
            assertTrue(phone.sent.isEmpty())
            assertNull(state)
        }
        rig {
            setTakeMessage { it.copy(onMissed = false) }
            ringing()
            assistant.watchForMissed(CALL, STRANGER)
            seconds(60)
            assertTrue(phone.sent.isEmpty())
        }
    }

    @Test
    fun `a blocked call is never watched`() = rig {
        ringing()
        val decision = RuleDecision(RuleAction.Block, RuleReason.BlockedNumber)
        assertEquals(AutomaticChoice.Ring, assistant.incoming(CALL, STRANGER, decision))
        seconds(60)
        assertTrue(phone.sent.isEmpty())
    }

    @Test
    fun `a paused feature declines a declined call and leaves a missed one ringing`() {
        val paused = PauseReason.NoSpeechIntoCalls
        rig {
            abilities.blocker = paused
            ringing()
            val reason = assistant.takeMessage(CALL, STRANGER, MessageTrigger.Declined)
            assertEquals(NotStartedReason.Paused(paused), reason)
            assertEquals(listOf(Action.Reject), phone.actionsOn(CALL))
            assertEquals(AssistantOutcome.NotStarted(NotStartedReason.Paused(paused)), outcome)
        }
        rig {
            abilities.blocker = paused
            ringing()
            assistant.takeMessage(CALL, STRANGER, MessageTrigger.Missed)
            seconds(60)
            assertTrue(phone.sent.isEmpty())
            assertEquals(CallState.Ringing, phone.call(CALL)?.state)
        }
        rig {
            abilities.throws = true
            ringing()
            val reason = assistant.takeMessage(CALL, STRANGER, MessageTrigger.Missed)
            assertEquals(NotStartedReason.Paused(PauseReason.Unknown), reason)
        }
    }

    @Test
    fun `without a voice the call is not answered`() {
        everyWiring {
            voice.missing += null
            takeMessage(MessageTrigger.Missed)
            assertEquals(AssistantOutcome.NotStarted(NotStartedReason.VoiceUnavailable), untilOver())
            assertTrue(phone.sent.isEmpty())
            assertTrue(history.reports.isEmpty())
            assertQuiet()
        }
        everyWiring {
            voice.unknownWords += "recorded."
            takeMessage()
            assertEquals(AssistantOutcome.NotStarted(NotStartedReason.VoiceUnavailable), untilOver())
            assertEquals(listOf(Action.Reject), phone.actionsOn(CALL))
        }
        everyWiring {
            voice.hangsOnCheck = true
            takeMessage()
            seconds(4)
            assertTrue(phone.sent.isEmpty())
            assertEquals(AssistantOutcome.NotStarted(NotStartedReason.VoiceUnavailable), untilOver())
        }
    }

    @Test
    fun `a chosen voice that is gone is replaced by the phone's own`() = rig {
        val gone = VoiceId("gone")
        voice.missing += gone
        setScreening { it.copy(voice = gone) }
        takeMessage()
        untilListening()
        assertTrue(voice.said.any { it.first == RECORDING_NOTICE && it.second == null })
        assertTrue(voice.said.any { it.first == script.messageInvitation && it.second == null })
    }

    @Test
    fun `a call that cannot be answered is not taken`() {
        everyWiring {
            phone.refusesAnswer = true
            takeMessage(MessageTrigger.Missed)
            assertEquals(AssistantOutcome.NotStarted(NotStartedReason.AnswerFailed), untilOver())
            assertEquals(CallState.Ringing, phone.call(CALL)?.state)
            assertQuiet()
        }
        everyWiring {
            phone.answers = false
            takeMessage()
            seconds(9)
            assertEquals(AssistantPhase.Answering, phase)
            assertEquals(AssistantOutcome.NotStarted(NotStartedReason.AnswerFailed), untilOver())
            assertEquals(listOf(Action.Answer, Action.Reject), phone.actionsOn(CALL))
            assertQuiet()
        }
    }

    @Test
    fun `a call that cannot be kept as the assistant's is never answered`() {
        val failures = listOf<suspend (CallId) -> Boolean>(
            { false },
            { error("The mark cannot be written.") },
            { throw IOException("The disk is gone.") },
            { awaitCancellation() },
        )
        for (failure in failures) {
            everyWiring {
                ownership.keeping = failure
                takeMessage(MessageTrigger.Missed)
                assertEquals(AssistantOutcome.NotStarted(NotStartedReason.AnswerFailed), untilOver())
                assertTrue(phone.sent.isEmpty())
                assertEquals(CallState.Ringing, phone.call(CALL)?.state)
                assertNothingKept()
                assertQuiet()
            }
        }
    }

    @Test
    fun `the wait for the mark is bounded, and a declined call is then declined`() = everyWiring {
        ownership.keeping = { awaitCancellation() }
        takeMessage()
        advance(limits.marking.toMillis() - 100)
        assertEquals(AssistantPhase.Answering, phase)
        assertTrue(phone.sent.isEmpty())
        assertFalse(phone.muted)
        advance(100)
        assertEquals(AssistantOutcome.NotStarted(NotStartedReason.AnswerFailed), outcome)
        assertEquals(listOf<Action>(Action.Reject), phone.actionsOn(CALL))
        assertQuiet()
    }

    @Test
    fun `the call is answered only once it is kept`() = everyWiring {
        val written = CompletableDeferred<Boolean>()
        ownership.keeping = { written.await() }
        takeMessage(MessageTrigger.Missed)
        advance(1_000)
        assertEquals(listOf(CALL), ownership.asked)
        assertTrue(phone.sent.isEmpty())
        written.complete(true)
        run()
        assertEquals(listOf<Action>(Action.Answer), phone.actionsOn(CALL))
        assertTrue(phone.muted)
    }

    @Test
    fun `what happens to the call while it is being kept comes first`() {
        fun duringTheWait(expected: AssistantOutcome, actions: List<Action>, change: AssistantRig.() -> Unit) =
            everyWiring {
                val written = CompletableDeferred<Boolean>()
                ownership.keeping = { written.await() }
                takeMessage(MessageTrigger.Missed)
                change()
                run()
                written.complete(true)
                assertEquals(expected, untilOver())
                assertEquals(actions, phone.actionsOn(CALL))
                assertQuiet()
            }
        duringTheWait(AssistantOutcome.TakenOver, listOf(Action.Answer)) { assistant.takeOver(CALL) }
        duringTheWait(AssistantOutcome.CallerLeft, emptyList()) { phone.remove(CALL) }
        duringTheWait(AssistantOutcome.NotStarted(NotStartedReason.Emergency), emptyList()) {
            phone.change(CALL) { it.copy(emergencyCallback = true) }
        }
    }

    @Test
    fun `a refused mute leaves the call ringing`() = everyWiring {
        phone.refusesMute = true
        screen()
        assertEquals(AssistantOutcome.NotStarted(NotStartedReason.AnswerFailed), untilOver())
        assertEquals(CallState.Ringing, phone.call(CALL)?.state)
        assertTrue(phone.sent.isEmpty())
        assertNothingKept()
        assertQuiet()
    }

    @Test
    fun `an accepted mute without an observation leaves the call ringing`() = everyWiring {
        phone.ignoresMute = true
        screen()
        assertEquals(AssistantOutcome.NotStarted(NotStartedReason.AnswerFailed), untilOver())
        assertEquals(CallState.Ringing, phone.call(CALL)?.state)
        assertTrue(phone.sent.isEmpty())
        assertNothingKept()
        assertQuiet()
    }

    @Test
    fun `uncertain emergency status while waiting for mute leaves the call ringing`() = everyWiring {
        phone.ignoresMute = true
        screen()
        phone.change(CALL) { it.copy(emergencyUndecided = true) }
        phone.userMutes(true)
        assertEquals(AssistantOutcome.NotStarted(NotStartedReason.Emergency), untilOver())
        assertEquals(CallState.Ringing, phone.call(CALL)?.state)
        assertTrue(phone.sent.isEmpty())
        assertNothingKept()
    }

    @Test
    fun `immediate connection waits for mute and the opening waits for mute again`() = everyWiring {
        phone.ignoresMute = true
        screen()
        assertTrue(phone.sent.isEmpty())
        phone.onUse = {
            if (phone.call(CALL)?.state == CallState.Active) phone.userMutes(false)
        }
        phone.userMutes(true)
        run()
        assertEquals(listOf(true), phone.mutedAtAnswer)
        assertEquals(CallState.Active, phone.call(CALL)?.state)
        assertTrue(noticeInjector.playbacks.isEmpty())
        phone.onUse = {}
        phone.userMutes(true)
        untilListening()
    }

    @Test
    fun `slow input marks the omitted audio between heard lines and keeps the recorded sound`() = rig {
        takeMessage(MessageTrigger.Rule)
        untilListening()
        callerSays("Before")
        val stalled = CompletableDeferred<Unit>()
        transcriber.inputPaused = stalled
        caller.talk(Duration.ofSeconds(30))
        seconds(25)
        stalled.complete(Unit)
        run()
        callerSays("After")

        val saved = saved()
        val gap = saved.single { it.isGap }
        val before = saved.single { it.text == "Before" }
        val after = saved.single { it.text == "After" }
        assertTrue(before.at <= gap.at)
        assertTrue(gap.at + Duration.ofSeconds(1) < after.at)
        assertEquals(gap.id, state!!.lines.single { it.text == gap.text }.id)
        assertEquals(AssistantOutcome.MessageTaken, untilOver())
        val contents = archive.kept.single().contents!!
        assertTrue(contents.complete)
        assertFalse(contents.transcriptComplete)
        assertEquals("Before\n${gap.text}\nAfter", contents.transcript)
    }

    @Test
    fun `an engine skipped event is live and saved at its offset from capture start`() = rig {
        screen()
        untilListening()
        transcriber.skip(Duration.ofMillis(100), Duration.ofMillis(300))
        run()

        val gap = saved().single { it.isGap }
        assertTrue(gap.at > Duration.ofMillis(100))
        assertEquals("Skipped 300 ms", gap.text)
        assertEquals(gap.at, state!!.lines.single { it.id == gap.id }.at)
    }

    @Test
    fun `only ringing incoming calls are taken`() = rig {
        assertEquals(NotStartedReason.NotRingingIncoming, assistant.screen(CALL, STRANGER))
        ringing()
        phone.connect(CALL)
        assertEquals(NotStartedReason.NotRingingIncoming, assistant.screen(CALL, STRANGER))
        phone.change(CALL) { it.copy(state = CallState.Ringing, isConference = true) }
        assertEquals(NotStartedReason.NotRingingIncoming, assistant.screen(CALL, STRANGER))
        assertTrue(phone.sent.isEmpty())
    }

    @Test
    fun `the assistant has one call at a time`() = rig {
        takeMessage()
        val second = CallId("second")
        phone.ring(second)
        run()
        assertEquals(NotStartedReason.Busy, assistant.screen(second, STRANGER))
        assertEquals(NotStartedReason.Busy, assistant.takeMessage(CALL, STRANGER, MessageTrigger.Declined))
        assertTrue(assistant.owns(CALL))
        assertTrue(phone.actionsOn(second).isEmpty())
        // Declining the other call is still done.
        assistant.takeMessage(second, STRANGER, MessageTrigger.Declined)
        assertEquals(listOf(Action.Reject), phone.actionsOn(second))
        // A second ringing call does not disturb the message.
        untilListening()
    }

    @Test
    fun `declining while the assistant is still preparing takes the message as declined`() = rig {
        ringing()
        assistant.takeMessage(CALL, STRANGER, MessageTrigger.Missed)
        assertNull(assistant.takeMessage(CALL, STRANGER, MessageTrigger.Declined))
        untilListening()
        phone.remove(CALL)
        untilOver()
        assertEquals(CallKind.Rejected, history.reports.single().kind)
        assertEquals(listOf(Action.Answer), phone.actionsOn(CALL))
    }

    @Test
    fun `there are no reply buttons`() = rig {
        takeMessage()
        untilListening()
        assertFalse(state!!.repliesAllowed)
        assertFalse(assistant.reply(CALL, Reply.WhoIsThis))
    }

    @Test
    fun `words still being worked out are not saved when the caller hangs up`() = everyWiring {
        takeMessage()
        untilListening()
        callerSays("First line.")
        transcriber.partial("and then")
        run()
        assertEquals("and then", state!!.lines.last().text)
        assertFalse(state!!.lines.last().final)
        phone.remove(CALL)
        untilOver()
        val contents = archive.kept.single().contents!!
        assertEquals("First line.", contents.transcript)
        assertFalse(contents.transcriptComplete)
        assertFalse(saved().any { it.text == "and then" })
    }

    @Test
    fun `words still being worked out are finished when the assistant ends the message`() = everyWiring {
        takeMessage()
        untilListening()
        caller.talk()
        advance(600)
        transcriber.partial("Call me back")
        run()
        assertEquals(AssistantOutcome.MessageTaken, untilOver())
        assertEquals("Call me back", archive.kept.single().contents!!.transcript)
        assertTrue(archive.kept.single().contents!!.transcriptComplete)
    }

    @Test
    fun `a message is still taken when its words cannot be written down`() = everyWiring {
        takeMessage()
        untilListening()
        caller.talk(Duration.ofSeconds(3))
        advance(600)
        transcriber.fail()
        run()
        assertTrue(state!!.transcriptFailed)
        assertEquals(AssistantOutcome.MessageTaken, untilOver())
        val contents = archive.kept.single().contents!!
        assertFalse(contents.transcriptComplete)
        assertTrue(contents.complete)
        assertTrue(alert.reasons.isEmpty())
    }

    @Test
    fun `hanging up, reporting spam and taking over each keep what was heard`() {
        for (button in listOf("take", "hang", "spam")) {
            everyWiring {
                takeMessage()
                untilListening()
                callerSays("Hi")
                val done = when (button) {
                    "take" -> assistant.takeOver(CALL)
                    "hang" -> assistant.hangUp(CALL)
                    else -> assistant.reportSpam(CALL)
                }
                assertTrue(done)
                run()
                assertQuiet()
                seconds(10)
                val contents = archive.kept.single().contents!!
                assertEquals(button == "take", contents.answeredByUser)
                assertEquals(if (button == "spam") 1 else 0, spam.reported.size)
                val expected = if (button == "take") {
                    listOf(Action.Answer)
                } else {
                    listOf(Action.Answer, Action.End)
                }
                assertEquals(expected, phone.actionsOn(CALL))
                assertEquals(
                    if (button == "take") CallKind.Incoming else CallKind.Rejected,
                    history.reports.single().kind,
                )
                // Nothing works twice.
                assertFalse(assistant.takeOver(CALL))
                assertFalse(assistant.hangUp(CALL))
                assertFalse(assistant.reportSpam(CALL))
            }
        }
    }

    @Test
    fun `taking over while the call is still ringing answers it`() = rig {
        voice.hangsOnCheck = true
        takeMessage()
        assistant.takeOver(CALL)
        run()
        assertEquals(listOf(Action.Answer), phone.actionsOn(CALL))
        assertTrue(history.reports.isEmpty())
        assertQuiet()
    }

    @Test
    fun `hanging up while the call is still ringing declines it`() = rig {
        voice.hangsOnCheck = true
        takeMessage(MessageTrigger.Missed)
        assistant.hangUp(CALL)
        run()
        assertEquals(listOf(Action.Reject), phone.actionsOn(CALL))
    }

    @Test
    fun `a call answered elsewhere before the assistant did is the user's`() = rig {
        voice.hangsOnCheck = true
        takeMessage()
        phone.connect(CALL)
        run()
        assertEquals(AssistantOutcome.TakenOver, outcome)
        assertTrue(phone.sent.isEmpty())
    }

    @Test
    fun `the microphone is turned back on after speech turned it on`() = rig {
        injector.onUse = { phone.userMutes(false) }
        takeMessage()
        untilListening()
        assertTrue(phone.muted)
    }

    @Test
    fun `a recording already running without a notice is replaced by one with the notice`() = rig {
        injector.playTime = Duration.ofSeconds(1)
        phone.ring(party = Party.Known(PhoneNumber(ONE_PARTY_NUMBER)))
        run()
        // The app asks for recording before the assistant does.
        recorder.start(CALL)
        assistant.takeMessage(CALL, STRANGER, MessageTrigger.Declined)
        untilListening()
        val state = recording() as RecordingState.Recording
        assertEquals(NoticeOccasion.TakingMessage, (state.grant.consent as ConsentRecord.NoticeGiven).occasion)
    }

    @Test
    fun `the mode is shown`() = rig {
        takeMessage()
        assertEquals(AssistantMode.TakingMessage, state!!.mode)
    }
}
