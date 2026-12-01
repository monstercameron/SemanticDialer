package dev.smartdialer.platform.telecom.incall

import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.CallRule
import dev.smartdialer.model.CallerVerification
import dev.smartdialer.model.GestureSettings
import dev.smartdialer.model.Party
import dev.smartdialer.model.RuleAction
import dev.smartdialer.model.RuleId
import dev.smartdialer.model.RuleMatch
import dev.smartdialer.platform.telecom.CALLER
import dev.smartdialer.platform.telecom.EMERGENCY
import dev.smartdialer.platform.telecom.Phone
import dev.smartdialer.platform.telecom.VirtualScheduler
import dev.smartdialer.platform.telecom.gestures.CallGestures
import dev.smartdialer.platform.telecom.gestures.FakeSensors
import dev.smartdialer.platform.telecom.gestures.FakeWake
import dev.smartdialer.platform.telecom.registered
import dev.smartdialer.platform.telecom.screening.ScreenedCall
import dev.smartdialer.platform.telecom.screening.ScreenedDirection
import dev.smartdialer.platform.telecom.screening.ScreeningSource
import dev.smartdialer.platform.telecom.spam
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration

private class FakeCall(var call: ScreenedCall, override val key: String = "a") : ObservedCall<String> {
    var ringing = true
    var rejected = 0

    override fun facts() = InCallFacts(call, ringing)

    override fun rejectUnwanted() {
        rejected++
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class InCallCoordinatorTest {
    private val sensors = FakeSensors()
    private val wake = FakeWake()
    private var silences = 0
    private val silencedCalls = mutableListOf<String>()

    private class Service(val phone: Phone, val coordinator: InCallCoordinator<String>)

    private fun TestScope.service(config: BlockingConfig = BlockingConfig(blockHidden = true)): Service {
        val phone = Phone(this)
        phone.data.config = { config }
        lateinit var coordinator: InCallCoordinator<String>
        val gestures = CallGestures(sensors, wake, VirtualScheduler(backgroundScope), { coordinator.flipped() })
        coordinator = InCallCoordinator(
            screening = phone.deadline(),
            signalsFor = { phone.screener.screen(it).signals },
            journal = phone.journal,
            emergency = phone.emergency,
            decisions = phone.decisions,
            gestures = gestures,
            gestureSettings = { phone.data.gestureSettings() },
            silenceCall = { silencedCalls += it },
            silenceRinger = { silences++ },
            scope = phone.background,
            lookups = phone.background,
        )
        return Service(phone, coordinator)
    }

    private fun Service.hidden() = FakeCall(phone.incoming(number = null, hidden = true))

    @Test
    fun rejectsAHiddenCallerWhenTheUserBlocksThem() = runTest {
        val service = service()
        val call = service.hidden()

        service.coordinator.added(call)
        advanceTimeBy(5_000)
        service.coordinator.changed()
        advanceTimeBy(5_000)

        assertEquals(1, call.rejected)
        assertEquals(ScreeningSource.InCall, service.phone.journal.recent().single().source)
        assertEquals(Party.Hidden, service.phone.data.kept.single().second)
    }

    @Test
    fun letsAHiddenCallerRingUnlessAsked() = runTest {
        val service = service(BlockingConfig())
        val call = service.hidden()

        service.coordinator.added(call)
        advanceTimeBy(5_000)

        assertEquals(0, call.rejected)
        assertEquals(0, silences)
        assertTrue(silencedCalls.isEmpty())
    }

    @Test
    fun silencesAHiddenCallerForASilenceRule() = runTest {
        val rule = CallRule(RuleId("quiet"), RuleMatch.NotInContacts, RuleAction.Silence)
        val service = service(BlockingConfig(rules = listOf(rule)))
        val call = service.hidden()

        service.coordinator.added(call)
        advanceTimeBy(1_000)

        assertEquals(listOf("a"), silencedCalls)
        assertEquals(0, silences)
        assertEquals(0, call.rejected)
        assertNull(sensors.motionListener)
    }

    @Test
    fun aSilenceRuleTouchesOnlyItsOwnCallOfTwoRinging() = runTest {
        val rule = CallRule(RuleId("quiet"), RuleMatch.NotInContacts, RuleAction.Silence)
        val service = service(BlockingConfig(rules = listOf(rule)))
        val ordinary = FakeCall(service.phone.incoming(), "ordinary")
        service.phone.contacts += CALLER
        service.coordinator.added(ordinary)
        advanceTimeBy(100)
        val hidden = FakeCall(service.phone.incoming(number = null, hidden = true), "hidden")

        service.coordinator.added(hidden)
        advanceTimeBy(1_000)

        assertEquals(listOf("hidden"), silencedCalls)
        // Never everything: that would take the other call's ringing too.
        assertEquals(0, silences)
        // The ordinary call still rings, so turning the phone over still does something.
        assertTrue(sensors.motionListener != null)
    }

    @Test
    fun aCallbackKnownOnlyFromHistoryIsNeverActedOnAndGetsNoSensors() = runTest {
        // A new process: no mark from Android and nothing saved, only the call history.
        val rule = CallRule(RuleId("quiet"), RuleMatch.NotInContacts, RuleAction.Silence)
        val service = service(BlockingConfig(blockHidden = true, rules = listOf(rule)))
        service.phone.history = {
            delay(200)
            listOf(service.phone.dialed(EMERGENCY, Duration.ofMinutes(20)))
        }
        val call = service.hidden()

        service.coordinator.added(call)
        advanceTimeBy(100)
        assertEquals(0, sensors.registrations)
        advanceTimeBy(5_000)

        assertEquals(0, call.rejected)
        assertTrue(silencedCalls.isEmpty())
        assertEquals(0, sensors.registrations)
    }

    @Test
    fun aMarkThatArrivesWhileRingingTurnsTheSensorsOff() = runTest {
        val service = service(BlockingConfig())
        val call = FakeCall(service.phone.incoming())
        service.coordinator.added(call)
        advanceTimeBy(100)
        assertFalse(sensors.off)

        call.call = call.call.copy(emergencyCallbackMode = true)
        service.coordinator.changed()
        advanceTimeBy(100)

        assertTrue(sensors.off)
    }

    @Test
    fun neverRejectsAHiddenEmergencyCallback() = runTest {
        val service = service()
        val marked = service.hidden().apply { call = call.copy(emergencyCallbackMode = true) }
        service.coordinator.added(marked)
        advanceTimeBy(5_000)
        service.coordinator.removed("a")

        // And a later one, after an emergency call dialed from this app.
        val phone = Phone(this)
        val later = service()
        later.coordinator.added(
            FakeCall(phone.incoming(EMERGENCY, direction = ScreenedDirection.Outgoing), "out"),
        )
        val callback = later.hidden()
        later.coordinator.added(callback)
        advanceTimeBy(5_000)

        assertEquals(0, marked.rejected)
        assertEquals(0, callback.rejected)
    }

    @Test
    fun leavesACallThatWasAnsweredBeforeTheDecision() = runTest {
        val service = service()
        service.phone.data.config = {
            delay(500)
            BlockingConfig(blockHidden = true)
        }
        val call = service.hidden()
        service.coordinator.added(call)
        advanceTimeBy(100)

        call.ringing = false
        service.coordinator.changed()
        advanceTimeBy(5_000)

        assertEquals(0, call.rejected)
    }

    @Test
    fun showsWhatScreeningFoundWithoutAskingAgain() = runTest {
        val service = service(BlockingConfig(blockSpam = false))
        service.phone.data.lists = { spam() }
        val call = FakeCall(service.phone.incoming(verification = CallerVerification.Passed))
        service.phone.deadline().start(call.call, ScreeningSource.Screening) {}
        advanceTimeBy(1_000)
        service.phone.data.config = { error("must not be asked again") }

        service.coordinator.added(call)

        val shown = service.coordinator.signals.value.getValue("a")
        assertTrue(shown.likelySpam)
        assertEquals(CallerVerification.Passed, shown.verification)
    }

    @Test
    fun showsARegisteredNumberAgainAfterARestart() = runTest {
        val service = service(BlockingConfig())
        val call = FakeCall(service.phone.incoming())
        // An earlier process screened the call and saved its decision; this one has only the file.
        val earlier = Phone(this)
        earlier.data.lists = { registered("registry.csv") }
        earlier.deadline().start(call.call, ScreeningSource.Screening) {}
        advanceTimeBy(5_000)
        service.phone.store.values.putAll(earlier.store.values)
        service.phone.data.lists = { error("must not be asked again") }

        service.coordinator.added(call)
        advanceTimeBy(100)

        val shown = service.coordinator.signals.value.getValue("a")
        assertEquals("registry.csv", shown.doNotCall?.sourceName)
        // Being registered is no spam warning.
        assertFalse(shown.likelySpam)
    }

    @Test
    fun looksUpAnUnscreenedCallerButNeverActsOnTheAnswer() = runTest {
        val service = service(BlockingConfig(blockedNumbers = listOf(CALLER)))
        service.phone.data.lists = { spam() }
        val call = FakeCall(service.phone.incoming(verification = CallerVerification.Failed))

        service.coordinator.added(call)
        assertEquals(CallerVerification.Failed, service.coordinator.signals.value.getValue("a").verification)
        advanceTimeBy(5_000)

        assertTrue(service.coordinator.signals.value.getValue("a").likelySpam)
        assertEquals(0, call.rejected)
        assertEquals(0, silences)
        assertTrue(service.phone.journal.recent().isEmpty())

        service.coordinator.removed("a")
        assertTrue(service.coordinator.signals.value.isEmpty())
    }

    @Test
    fun sensorsFollowTheRingingCallAndAFlipSilencesIt() = runTest {
        val service = service(BlockingConfig())
        val call = FakeCall(service.phone.incoming())
        service.coordinator.added(call)
        advanceTimeBy(100)
        assertTrue(sensors.motionListener != null)

        sensors.flip()

        assertEquals(1, silences)
        assertEquals(0, call.rejected)
        call.ringing = false
        service.coordinator.changed()
        assertTrue(sensors.off)
    }

    @Test
    fun silencingWithAKeyStopsListeningForTheFlip() = runTest {
        val service = service(BlockingConfig())
        service.coordinator.added(FakeCall(service.phone.incoming()))
        // Before the settings have even been read.
        service.coordinator.silenced()
        advanceTimeBy(100)

        assertNull(sensors.motionListener)
        assertTrue(sensors.proximityListener != null)
    }

    @Test
    fun keepsTheSensorsOffWhenTheSettingsCannotBeRead() = runTest {
        val service = service(BlockingConfig())
        service.phone.data.gestures = { error("unreadable") }

        service.coordinator.added(FakeCall(service.phone.incoming()))
        advanceTimeBy(5_000)

        assertEquals(0, sensors.registrations)
    }

    @Test
    fun releaseTurnsEverythingOff() = runTest {
        val service = service()
        service.phone.data.gestures = { GestureSettings() }
        service.coordinator.added(FakeCall(service.phone.incoming()))
        advanceTimeBy(100)

        service.coordinator.release()

        assertTrue(sensors.off)
        assertTrue(service.coordinator.signals.value.isEmpty())
    }
}
