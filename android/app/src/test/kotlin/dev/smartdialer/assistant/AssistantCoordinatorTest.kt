// The app's wiring of the assistant to the phone, with the real assistant and pretend parts.

package dev.smartdialer.assistant

import dev.smartdialer.domain.assistant.AssistantOutcome
import dev.smartdialer.domain.assistant.AssistantPhase
import dev.smartdialer.domain.assistant.AssistantTask
import dev.smartdialer.domain.assistant.CallerFacts
import dev.smartdialer.domain.assistant.InterruptReason
import dev.smartdialer.domain.assistant.MessageTrigger
import dev.smartdialer.domain.assistant.NotStartedReason
import dev.smartdialer.domain.assistant.RingReason
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.domain.rules.RuleDecision
import dev.smartdialer.domain.rules.RuleReason
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.model.CallDirection
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonScreening
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.RuleAction
import dev.smartdialer.models.KeepAlive
import dev.smartdialer.testing.assistant.AssistantRig
import dev.smartdialer.testing.assistant.STRANGER
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val CALL = CallId("call")
private val OTHER = CallId("other")

private val ALLOW = RuleDecision(RuleAction.Allow, RuleReason.NothingMatched)
private val SCREEN = RuleDecision(RuleAction.Screen, RuleReason.UnknownCaller)
private val MESSAGE = RuleDecision(RuleAction.TakeMessage, RuleReason.UnknownCaller)

private class FakeLookup : CallLookup {
    var judgement: Judgement? = Judgement(STRANGER, ALLOW)
    var hangs = false
    var fails = false
    val asked = mutableListOf<CallId>()

    override suspend fun judge(call: PhoneCall): Judgement? {
        asked += call.id
        if (hangs) awaitCancellation()
        if (fails) error("The saved choices cannot be read.")
        return judgement
    }
}

private class Wired(val rig: AssistantRig, scope: CoroutineScope) {
    val lookup = FakeLookup()
    val features = HashMap<FeatureId, CapabilityState>()
    val emergencies = mutableSetOf<CallId>()
    val consentOff = mutableSetOf<CallId>()
    var held = 0
    var ringingChanges = 0
    var ownershipChanges = 0

    val coordinator = AssistantCoordinator(
        rig.assistant,
        rig.typing,
        AssistantWorld(
            calls = rig.phone.calls,
            audio = rig.phone.audio,
            lookup = lookup,
            emergency = { it.id in emergencies || it.emergencyCallback },
            feature = { features[it] ?: CapabilityState.Available },
            takeMessage = { rig.takeMessage.value.value },
            keepAlive = object : KeepAlive {
                override fun begin() {
                    held++
                }

                override fun end() {
                    held--
                }
            },
            ringingChanged = { ringingChanges++ },
            ownershipChanged = { ownershipChanges++ },
            screeningAllowed = { it !in consentOff },
        ),
        scope,
        log = {},
    )

    val gateway = AssistantGateway(rig.phone) { coordinator }

    fun ring(id: CallId = CALL): CallId = rig.phone.ring(id).also { rig.run() }

    fun actions(id: CallId = CALL) = rig.phone.actionsOn(id)

    fun answered(): Boolean = CallAction.Answer in actions()

    fun pause(feature: FeatureId) {
        features[feature] = CapabilityState.Paused(PauseReason.NoSpeechIntoCalls)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
private fun wired(immediate: Boolean, body: Wired.() -> Unit) = runTest(StandardTestDispatcher()) {
    val scope = if (immediate) {
        CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))
    } else {
        backgroundScope
    }
    val wired = Wired(AssistantRig(this, scope), scope)
    wired.coordinator.start()
    wired.rig.run()
    wired.body()
}

/** Under a queued dispatcher and one that runs at once, as Main.immediate does. */
private fun everyDispatcher(body: Wired.() -> Unit) {
    wired(immediate = false, body)
    wired(immediate = true, body)
}

class AssistantCoordinatorTest {
    @Test
    fun `the notification starts manual screening of only the selected ringing call`() = everyDispatcher {
        ring()
        ring(OTHER)

        assertTrue(coordinator.offersScreening(OTHER))
        coordinator.screenFromNotification(OTHER)
        rig.run()

        assertEquals(AssistantTask.Screen(automatic = false), coordinator.state.value?.task)
        assertEquals(OTHER, coordinator.state.value?.call)
        assertEquals(emptyList<CallAction>(), actions())
        assertEquals(listOf(CallAction.Answer), actions(OTHER))
    }

    @Test
    fun `notification screening checks consent capability emergency and current caller choice`() = everyDispatcher {
        ring()
        assertTrue(coordinator.offersScreening(CALL))
        consentOff += CALL
        assertFalse(coordinator.offersScreening(CALL))
        coordinator.screenFromNotification(CALL)
        consentOff.clear()
        pause(FeatureId.ManualScreening)
        assertFalse(coordinator.offersScreening(CALL))
        coordinator.screenFromNotification(CALL)
        features.clear()
        emergencies += CALL
        assertFalse(coordinator.offersScreening(CALL))
        coordinator.screenFromNotification(CALL)
        emergencies.clear()

        // The button was offered before the contact was set to Never.
        lookup.judgement = Judgement(STRANGER.copy(screening = PersonScreening.Never), ALLOW)
        coordinator.screenFromNotification(CALL)
        rig.run()
        assertTrue(actions().isEmpty())
    }

    @Test
    fun `a screening rule screens the call, and everything ends with it`() = everyDispatcher {
        lookup.judgement = Judgement(STRANGER, SCREEN)
        ring()
        assertTrue(answered())
        assertTrue(coordinator.owns(CALL))
        assertEquals(1, held)
        assertTrue(ownershipChanges > 0)
        assertTrue(coordinator.holdsMicrophone())

        rig.phone.remove(CALL)
        rig.seconds(10)
        assertFalse(coordinator.owns(CALL))
        assertFalse(coordinator.holdsMicrophone())
        assertEquals(0, held)
    }

    @Test
    fun `a take message rule takes a message`() = everyDispatcher {
        lookup.judgement = Judgement(STRANGER, MESSAGE)
        ring()
        assertEquals(AssistantTask.TakeMessage(MessageTrigger.Rule), rig.state?.task)
        assertTrue(answered())
    }

    @Test
    fun `a call stays quiet while the assistant prepares and rings again when it cannot`() = everyDispatcher {
        rig.voice.hangsOnCheck = true
        lookup.judgement = Judgement(STRANGER, SCREEN)
        ring()
        assertTrue(coordinator.holdsRinging(CALL))
        val changes = ringingChanges

        rig.seconds(6)
        assertEquals(
            AssistantPhase.Over(AssistantOutcome.NotStarted(NotStartedReason.VoiceUnavailable)),
            rig.phase,
        )
        assertFalse(coordinator.holdsRinging(CALL))
        assertTrue(ringingChanges > changes)
        assertTrue(actions().isEmpty())
        assertEquals(0, held)
    }

    @Test
    fun `slow rules never keep a call quiet, and are given up`() = everyDispatcher {
        lookup.hangs = true
        ring()
        assertTrue(coordinator.holdsRinging(CALL))
        rig.advance(RING_HOLD.toMillis())
        assertFalse(coordinator.holdsRinging(CALL))
        rig.seconds(60)
        assertTrue(actions().isEmpty())
    }

    @Test
    fun `rules that fail or say nothing leave the call ringing`() {
        everyDispatcher {
            lookup.fails = true
            ring()
            assertFalse(coordinator.holdsRinging(CALL))
            rig.seconds(60)
            assertTrue(actions().isEmpty())
        }
        everyDispatcher {
            lookup.judgement = null
            ring()
            assertFalse(coordinator.holdsRinging(CALL))
            rig.seconds(60)
            assertTrue(actions().isEmpty())
        }
    }

    @Test
    fun `an emergency callback is never judged, held, screened or recorded`() = everyDispatcher {
        emergencies += CALL
        lookup.judgement = Judgement(STRANGER, SCREEN)
        ring()
        assertTrue(lookup.asked.isEmpty())
        assertFalse(coordinator.holdsRinging(CALL))
        rig.seconds(60)
        assertTrue(actions().isEmpty())
        assertFalse(coordinator.onDecline(CALL))

        coordinator.screen(CALL)
        rig.run()
        assertEquals(
            AssistantPhase.Over(AssistantOutcome.NotStarted(NotStartedReason.Emergency)),
            rig.phase,
        )
        assertTrue(actions().isEmpty())
    }

    @Test
    fun `automatic screening that is paused rings`() = everyDispatcher {
        pause(FeatureId.AutoScreening)
        rig.setTakeMessage { it.copy(onMissed = false) }
        lookup.judgement = Judgement(STRANGER, SCREEN)
        ring()
        rig.seconds(60)
        assertTrue(actions().isEmpty())
    }

    @Test
    fun `a call nobody answers gets a message taken`() = everyDispatcher {
        ring()
        assertFalse(coordinator.holdsRinging(CALL))
        rig.seconds(24)
        assertTrue(actions().isEmpty())
        rig.seconds(2)
        assertTrue(answered())
        assertEquals(AssistantTask.TakeMessage(MessageTrigger.Missed), rig.state?.task)
    }

    @Test
    fun `declining takes a message when that is chosen`() = everyDispatcher {
        ring()
        assertTrue(coordinator.onDecline(CALL))
        rig.run()
        assertEquals(listOf<CallAction>(CallAction.Answer), actions())
        assertEquals(AssistantTask.TakeMessage(MessageTrigger.Declined), rig.state?.task)
    }

    @Test
    fun `declining is left to the phone where no message is to be taken`() {
        everyDispatcher {
            rig.setTakeMessage { it.copy(onDeclined = false) }
            ring()
            assertFalse(coordinator.onDecline(CALL))
            gateway.send(CALL, CallAction.Reject)
            assertEquals(listOf<CallAction>(CallAction.Reject), actions())
        }
        everyDispatcher {
            pause(FeatureId.TakeMessage)
            ring()
            assertFalse(coordinator.onDecline(CALL))
        }
        everyDispatcher {
            // Pressed before the caller has been looked up.
            lookup.hangs = true
            ring()
            gateway.send(CALL, CallAction.Reject)
            assertEquals(listOf<CallAction>(CallAction.Reject), actions())
        }
        everyDispatcher {
            lookup.judgement = Judgement(CallerFacts(possibleEmergencyCallback = true), ALLOW)
            ring()
            assertFalse(coordinator.onDecline(CALL))
        }
    }

    @Test
    fun `a call declined when no message can be taken is declined`() = everyDispatcher {
        ring()
        rig.abilities.blocker = PauseReason.NoCallAudio
        assertTrue(coordinator.onDecline(CALL))
        rig.run()
        assertEquals(listOf<CallAction>(CallAction.Reject), actions())
    }

    @Test
    fun `declining a second time ends the call`() = everyDispatcher {
        rig.voice.hangsOnCheck = true
        ring()
        assertTrue(coordinator.onDecline(CALL))
        rig.run()
        assertTrue(coordinator.onDecline(CALL))
        rig.run()
        assertEquals(listOf<CallAction>(CallAction.Reject), actions())
        assertNull(rig.phone.call(CALL))
    }

    @Test
    fun `declining replaces automatic screening that is preparing`() = everyDispatcher {
        rig.voice.hangsOnCheck = true
        lookup.judgement = Judgement(STRANGER, SCREEN)
        ring()
        assertTrue(coordinator.onDecline(CALL))
        rig.run()
        assertEquals(AssistantTask.TakeMessage(MessageTrigger.Declined), rig.state?.task)
        assertTrue(actions().isEmpty())
        assertEquals(1, held)
        rig.seconds(10)
        // It could not speak, so the call is declined as asked.
        assertEquals(listOf<CallAction>(CallAction.Reject), actions())
        assertEquals(0, held)
    }

    @Test
    fun `the buttons screen and take a message`() {
        everyDispatcher {
            ring()
            coordinator.screen(CALL)
            rig.run()
            assertEquals(AssistantTask.Screen(automatic = false), rig.state?.task)
            assertTrue(answered())
        }
        everyDispatcher {
            ring()
            coordinator.takeMessage(CALL)
            rig.run()
            assertEquals(AssistantTask.TakeMessage(MessageTrigger.Rule), rig.state?.task)
            assertTrue(answered())
        }
    }

    @Test
    fun `a button says why it cannot work and the call goes on ringing`() = everyDispatcher {
        rig.abilities.blocker = PauseReason.NoSpeechIntoCalls
        ring()
        coordinator.screen(CALL)
        rig.run()
        assertEquals(
            AssistantPhase.Over(
                AssistantOutcome.NotStarted(NotStartedReason.Paused(PauseReason.NoSpeechIntoCalls)),
            ),
            rig.phase,
        )
        assertTrue(actions().isEmpty())
    }

    @Test
    fun `a button pressed for a caller who cannot be looked up leaves the call ringing`() = everyDispatcher {
        lookup.hangs = true
        ring()
        coordinator.takeMessage(CALL)
        rig.seconds(5)
        assertEquals(
            AssistantPhase.Over(AssistantOutcome.NotStarted(NotStartedReason.Emergency)),
            rig.phase,
        )
        assertTrue(actions().isEmpty())
    }

    @Test
    fun `answer, unmute and hang up go to the assistant while it has the call`() {
        everyDispatcher {
            lookup.judgement = Judgement(STRANGER, SCREEN)
            ring()
            rig.advance(500)
            gateway.send(CALL, CallAction.Answer)
            rig.seconds(5)
            assertEquals(AssistantPhase.Over(AssistantOutcome.TakenOver), rig.phase)
            assertFalse(rig.phone.muted)
            assertEquals(listOf<CallAction>(CallAction.Answer), actions())
        }
        everyDispatcher {
            lookup.judgement = Judgement(STRANGER, SCREEN)
            ring()
            rig.advance(500)
            gateway.setMuted(false)
            rig.seconds(5)
            assertEquals(AssistantPhase.Over(AssistantOutcome.TakenOver), rig.phase)
            assertFalse(rig.phone.muted)
        }
        everyDispatcher {
            lookup.judgement = Judgement(STRANGER, SCREEN)
            ring()
            rig.advance(500)
            gateway.send(CALL, CallAction.End)
            rig.seconds(5)
            assertEquals(AssistantPhase.Over(AssistantOutcome.HungUp), rig.phase)
        }
    }

    @Test
    fun `a microphone turned on elsewhere gives the user the call`() = everyDispatcher {
        lookup.judgement = Judgement(STRANGER, SCREEN)
        ring()
        rig.advance(500)
        assertTrue(rig.phone.muted)
        // As a headset does, past the app's own controls.
        rig.phone.userMutes(false)
        rig.seconds(1)
        assertEquals(AssistantPhase.Over(AssistantOutcome.TakenOver), rig.phase)
    }

    @Test
    fun `a call answered elsewhere while the assistant prepares is left alone`() = everyDispatcher {
        rig.voice.hangsOnCheck = true
        lookup.judgement = Judgement(STRANGER, SCREEN)
        ring()
        // As a watch or a car does, past the app's own controls.
        rig.phone.connect(CALL)
        rig.seconds(300)
        assertEquals(AssistantPhase.Over(AssistantOutcome.TakenOver), rig.phase)
        assertFalse(coordinator.holdsRinging(CALL))
        assertFalse(rig.phone.muted)
        assertTrue(actions().isEmpty())
        assertEquals(0, held)
    }

    @Test
    fun `a call put on hold or ended elsewhere takes it from the assistant`() {
        everyDispatcher {
            lookup.judgement = Judgement(STRANGER, SCREEN)
            ring()
            rig.advance(500)
            rig.phone.setState(CALL, CallState.Holding)
            rig.seconds(1)
            assertEquals(
                AssistantPhase.Over(AssistantOutcome.Interrupted(InterruptReason.Held)),
                rig.phase,
            )
            assertFalse(rig.phone.muted)
            assertFalse(coordinator.holdsMicrophone())
            assertEquals(0, held)
        }
        everyDispatcher {
            lookup.judgement = Judgement(STRANGER, SCREEN)
            ring()
            rig.advance(500)
            // Hung up from a car: Android says the call is over, then takes it away.
            rig.phone.setState(CALL, CallState.Disconnected)
            rig.phone.remove(CALL)
            rig.seconds(1)
            assertEquals(AssistantPhase.Over(AssistantOutcome.CallerLeft), rig.phase)
            assertEquals(listOf<CallAction>(CallAction.Answer), actions())
            assertEquals(0, held)
        }
    }

    @Test
    fun `nothing is done to a call until it is known whether it may be a callback`() = everyDispatcher {
        lookup.judgement = Judgement(STRANGER, SCREEN)
        rig.phone.add(
            PhoneCall(
                CALL,
                Party.Hidden,
                CallState.Ringing,
                CallDirection.Incoming,
                emergencyUndecided = true,
            ),
        )
        rig.seconds(1)
        assertTrue(lookup.asked.isEmpty())
        assertTrue(actions().isEmpty())
        // It rings meanwhile.
        assertFalse(coordinator.holdsRinging(CALL))

        rig.phone.change(CALL) { it.copy(emergencyUndecided = false) }
        rig.seconds(1)

        assertEquals(listOf(CALL), lookup.asked)
    }

    @Test
    fun aRingingCallCanBeJudgedWhenTelecomLaterClearsItsAccount() = everyDispatcher {
        emergencies += CALL
        ring()
        assertTrue(lookup.asked.isEmpty())
        rig.phone.change(CALL) { it.copy(emergencyCallback = true) }
        rig.run()

        emergencies -= CALL
        rig.phone.change(CALL) { it.copy(emergencyCallback = false) }
        rig.run()

        assertEquals(listOf(CALL), lookup.asked)
    }

    @Test
    fun `a call that may be an emergency callback is left to the user`() = everyDispatcher {
        lookup.judgement = Judgement(STRANGER, SCREEN)
        ring()
        rig.advance(500)
        rig.phone.change(CALL) { it.copy(emergencyCallback = true) }
        rig.run()
        assertEquals(AssistantPhase.RingingUser(RingReason.Emergency), rig.phase)
        assertFalse(rig.phone.muted)
        assertFalse(coordinator.holdsMicrophone())
        rig.seconds(300)
        // It is never ended, and the alert goes on.
        assertFalse(CallAction.End in actions())
        assertEquals(RingReason.Emergency, rig.alert.ringing)
    }

    @Test
    fun `another call keeps ringing while the assistant is busy`() = everyDispatcher {
        lookup.judgement = Judgement(STRANGER, SCREEN)
        ring()
        rig.advance(500)
        ring(OTHER)
        assertFalse(coordinator.holdsRinging(OTHER))
        assertTrue(actions(OTHER).isEmpty())
        gateway.send(OTHER, CallAction.Reject)
        assertEquals(listOf<CallAction>(CallAction.Reject), actions(OTHER))
        assertTrue(coordinator.owns(CALL))
    }

    @Test
    fun `a broken assistant never stands between the user and the phone`() = everyDispatcher {
        val broken = AssistantGateway(rig.phone) { error("Broken.") }
        ring()
        broken.send(CALL, CallAction.Answer)
        broken.setMuted(true)
        assertTrue(answered())
        assertTrue(rig.phone.muted)
    }
}
