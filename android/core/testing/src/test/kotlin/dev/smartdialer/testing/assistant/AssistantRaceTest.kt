// Every interruption, at every moment of every kind of conversation, under both dispatchers and
// both orders of the app's wiring.

package dev.smartdialer.testing.assistant

import dev.smartdialer.domain.assistant.AssistantLimits
import dev.smartdialer.domain.assistant.AssistantPhase
import dev.smartdialer.domain.assistant.MessageTrigger
import dev.smartdialer.domain.assistant.Reply
import dev.smartdialer.domain.assistant.RingReason
import dev.smartdialer.domain.recording.InjectResult
import dev.smartdialer.model.CallDirection
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.ConsentAction
import dev.smartdialer.model.ConsentRecord
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.RecordingRuleSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import dev.smartdialer.domain.telecom.CallAction as Action

/** Short waits, so that a whole conversation is soon over. */
private val SHORT = AssistantLimits(
    firstSilence = Duration.ofSeconds(2),
    answerPause = Duration.ofSeconds(1),
    longestAnswer = Duration.ofSeconds(6),
    watchedSilence = Duration.ofSeconds(2),
    screening = Duration.ofSeconds(12),
    messageSilence = Duration.ofSeconds(2),
    message = Duration.ofSeconds(8),
    ringUser = Duration.ofSeconds(3),
)

private val OTHER = CallId("other")

/** A conversation: how it starts, and what happens at which millisecond. */
private class Story(
    val name: String,
    val prepare: AssistantRig.() -> Unit = {},
    val start: AssistantRig.() -> Unit,
    val script: Map<Long, AssistantRig.() -> Unit> = emptyMap(),
)

private val stories = listOf(
    Story(
        "message",
        start = { assistant.takeMessage(CALL, STRANGER, MessageTrigger.Declined) },
        script = mapOf(
            6_000L to { caller.talk() },
            6_750L to { transcriber.hear("Hello") },
            7_000L to { transcriber.partial("and") },
        ),
    ),
    Story(
        "screening with replies",
        start = { assistant.screen(CALL, STRANGER) },
        script = mapOf(
            6_000L to { caller.talk() },
            6_500L to { assistant.reply(CALL, Reply.WhoIsThis) },
            6_750L to { transcriber.hear("It is Sam") },
            9_000L to { assistant.reply(CALL, Reply.LeaveMessage) },
            11_000L to { transcriber.hear("Bye") },
        ),
    ),
    Story(
        "automatic screening",
        start = { assistant.screen(CALL, STRANGER, automatic = true) },
        script = mapOf(
            6_000L to { caller.talk() },
            6_750L to { transcriber.hear("A delivery") },
        ),
    ),
    Story(
        "refusal",
        prepare = {
            rules = RecordingRuleSettings(everyone = ConsentAction.Off)
            report()
        },
        start = { assistant.screen(CALL, STRANGER) },
    ),
    Story(
        "failure",
        prepare = { injector.next += InjectResult.Failed },
        start = { assistant.takeMessage(CALL, STRANGER, MessageTrigger.Missed) },
    ),
)

private enum class Interrupt(val act: AssistantRig.() -> Unit) {
    TakeOver({ assistant.takeOver(CALL) }),
    HangUp({ assistant.hangUp(CALL) }),
    ReportSpam({ assistant.reportSpam(CALL) }),
    CallerHangsUp({ phone.remove(CALL) }),
    Hold({ if (phone.call(CALL)?.state == CallState.Active) phone.setState(CALL, CallState.Holding) }),
    OtherCall({
        phone.add(PhoneCall(OTHER, Party.Hidden, CallState.Dialing, CallDirection.Outgoing))
    }),
    EmergencyCall({
        phone.add(
            PhoneCall(OTHER, Party.Known(FAKE_EMERGENCY_NUMBER), CallState.Dialing, CallDirection.Outgoing),
        )
    }),
    CallbackFlag({ phone.change(CALL) { it.copy(emergencyCallback = true) } }),
    RulesForbid({
        rules = RecordingRuleSettings(everyone = ConsentAction.Off)
        report()
    }),
    CaptureFails({ caller.fails = true }),
}

private const val STEP = 250L

class AssistantRaceTest {
    private fun AssistantRig.check(interrupt: Interrupt, label: String) {
        val live = phone.call(CALL)
        val before = phone.actionsOn(CALL).size
        val hadOwned = assistant.owns(CALL)
        interrupt.act(this)
        run()
        // The notice may have been due to end in this same moment.
        val noticeDone = noticeInjector.playbacks.any { it.over && !it.cancelled }
        if (!noticeDone) assertTrue("$label: captured before the notice", caller.captured.isEmpty())
        if (!hadOwned) return

        val parked = phase == AssistantPhase.RingingUser(RingReason.Emergency)
        val ends = interrupt != Interrupt.RulesForbid && interrupt != Interrupt.CaptureFails
        // A hold that came before the call was answered holds nothing.
        val held = interrupt == Interrupt.Hold && live?.state != CallState.Active
        if (ends && !held) {
            if (parked) {
                assertEquals("$label: speaking", 0, injector.playing + noticeInjector.playing)
                assertEquals("$label: capturing", 0, caller.running)
                assertFalse("$label: muted", phone.muted)
            } else {
                assertQuiet()
            }
        }
        val spoken = voice.texts.size
        val asked = phone.actionsOn(CALL).size

        advance(SHORT_SETTLE)
        if (ends && !held && !parked) {
            assertEquals("$label: spoke afterwards", spoken, voice.texts.size)
            assertEquals("$label: asked afterwards", asked, phone.actionsOn(CALL).size)
        }
        if (parked) {
            assertEquals("$label: spoke on an emergency call", spoken, voice.texts.size)
            assertFalse("$label: ended an emergency callback", Action.End in phone.actionsOn(CALL).drop(before))
            assistant.takeOver(CALL)
            run()
        }
        // Whatever happened, the assistant lets go in the end and leaves nobody on a silent line.
        seconds(120)
        assertQuiet()
        assertArchiveSettled()
        for (entry in archive.entries) assertTrue("$label: no notice", entry.consent is ConsentRecord.NoticeGiven)
        if (!noticeDone && archive.entries.isEmpty()) assertTrue(saved().isEmpty())
        val ours = phone.call(CALL)
        if (ours != null && ours.state == CallState.Active) {
            val users = interrupt == Interrupt.TakeOver ||
                interrupt == Interrupt.Hold ||
                interrupt == Interrupt.OtherCall ||
                interrupt == Interrupt.EmergencyCall ||
                interrupt == Interrupt.CallbackFlag
            assertTrue("$label: a caller was left on the line", users)
        }
    }

    private fun sweep(interrupt: Interrupt) {
        for (story in stories) {
            for (immediate in listOf(false, true)) {
                for (recorderFirst in listOf(false, true)) {
                    var at = 0L
                    var running = true
                    while (running) {
                        for (dueFirst in listOf(false, true)) {
                            val label = "${story.name}, $interrupt at $at, immediate $immediate, " +
                                "recorder first $recorderFirst, due first $dueFirst"
                            rig(immediate, recorderFirst, SHORT) {
                                try {
                                    play(story, at, dueFirst)
                                    running = assistant.owns(CALL)
                                    check(interrupt, label)
                                } catch (failed: Throwable) {
                                    throw AssertionError(label, failed)
                                }
                            }
                        }
                        at += STEP
                        assertTrue("${story.name} never ends", at < 120_000)
                    }
                }
            }
        }
    }

    /** Tells [story] up to the millisecond [until], with or without what is due exactly then. */
    private fun AssistantRig.play(story: Story, until: Long, dueFirst: Boolean) {
        phone.ring()
        run()
        story.prepare(this)
        story.start(this)
        if (dueFirst) run()
        var now = 0L
        while (now < until) {
            // Up to the next step, leaving what is due there for the next round or the interrupt.
            advanceUpTo(STEP)
            now += STEP
            val happening = story.script[now]
            if (now < until || dueFirst) {
                run()
                happening?.invoke(this)
                run()
            }
        }
    }

    @Test fun takeOver() = sweep(Interrupt.TakeOver)

    @Test fun hangUp() = sweep(Interrupt.HangUp)

    @Test fun reportSpam() = sweep(Interrupt.ReportSpam)

    @Test fun callerHangsUp() = sweep(Interrupt.CallerHangsUp)

    @Test fun hold() = sweep(Interrupt.Hold)

    @Test fun otherCall() = sweep(Interrupt.OtherCall)

    @Test fun emergencyCall() = sweep(Interrupt.EmergencyCall)

    @Test fun callbackFlag() = sweep(Interrupt.CallbackFlag)

    @Test fun rulesForbid() = sweep(Interrupt.RulesForbid)

    @Test fun captureFails() = sweep(Interrupt.CaptureFails)

    /**
     * The same interruptions from inside the assistant's own requests, as happens when a listener
     * runs at once.
     */
    @Test
    fun interruptionsFromInsideARequest() {
        for (story in stories) {
            for (interrupt in Interrupt.entries) {
                for (immediate in listOf(false, true)) {
                    for (recorderFirst in listOf(false, true)) {
                        var nth = 1
                        var reached = true
                        while (reached) {
                            reached = false
                            val label = "${story.name}, $interrupt inside request $nth, " +
                                "immediate $immediate, recorder first $recorderFirst"
                            rig(immediate, recorderFirst, SHORT) {
                                try {
                                    reached = interruptInside(story, interrupt, nth, label)
                                } catch (failed: Throwable) {
                                    throw AssertionError(label, failed)
                                }
                            }
                            nth++
                            assertTrue(nth < 200)
                        }
                    }
                }
            }
        }
    }

    private fun AssistantRig.interruptInside(story: Story, interrupt: Interrupt, nth: Int, label: String): Boolean {
        var uses = 0
        var fired = false
        var inside = false
        var spokenThen = 0
        val hook = {
            if (!inside) {
                uses++
                if (uses == nth && assistant.owns(CALL)) {
                    inside = true
                    fired = true
                    interrupt.act(this)
                    spokenThen = injector.playbacks.size
                    inside = false
                }
            }
        }
        phone.ring()
        run()
        story.prepare(this)
        phone.onUse = hook
        injector.onUse = hook
        noticeInjector.onUse = hook
        alert.onUse = hook
        archive.onUse = hook
        story.start(this)
        var now = 0L
        while (now < 60_000 && !fired) {
            advance(STEP)
            now += STEP
            story.script[now]?.invoke(this)
            run()
        }
        if (!fired) return uses >= nth
        run()
        val parked = phase == AssistantPhase.RingingUser(RingReason.Emergency)
        val ends = interrupt != Interrupt.RulesForbid &&
            interrupt != Interrupt.CaptureFails &&
            interrupt != Interrupt.Hold
        if (ends && !parked) {
            assertQuiet()
            assertEquals("$label: spoke afterwards", spokenThen, injector.playbacks.size)
        }
        if (parked) {
            seconds(60)
            assertFalse("$label: muted", phone.muted)
            assertEquals("$label: capturing", 0, caller.running)
            assertEquals("$label: speaking", 0, injector.playing + noticeInjector.playing)
            assertFalse("$label: ended", Action.End in phone.actionsOn(CALL))
            assistant.takeOver(CALL)
        }
        seconds(120)
        assertQuiet()
        assertArchiveSettled()
        return true
    }

    private companion object {
        const val SHORT_SETTLE = 100L
    }
}
