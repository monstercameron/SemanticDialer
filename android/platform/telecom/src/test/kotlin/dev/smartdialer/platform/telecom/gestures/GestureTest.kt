package dev.smartdialer.platform.telecom.gestures

import dev.smartdialer.model.GestureSettings
import dev.smartdialer.platform.telecom.Cancellable
import dev.smartdialer.platform.telecom.VirtualScheduler
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration

private const val UP = 9.8f
private const val DOWN = -9.8f

/** Feeds a detector one reading every 50 milliseconds. */
private class Table(private val detector: FlipDetector = FlipDetector()) {
    private var now = 0L
    var fired = 0
        private set

    fun lie(z: Float, millis: Long, covered: Boolean = false, x: Float = 0f): Table {
        repeat((millis / 50).toInt()) {
            now += 50
            if (detector.sample(Motion(x, 0f, z, Duration.ofMillis(now)), covered)) fired++
        }
        return this
    }
}

internal class FakeSensors : GestureSensors {
    var motionListener: ((Motion) -> Unit)? = null
    var proximityListener: ((Boolean) -> Unit)? = null
    var hasMotion = true
    var broken = false
    var registrations = 0
    private var now = 0L

    override fun motion(listener: (Motion) -> Unit): Cancellable? {
        check(!broken)
        if (!hasMotion) return null
        registrations++
        motionListener = listener
        return Cancellable { motionListener = null }
    }

    override fun proximity(listener: (covered: Boolean) -> Unit): Cancellable {
        registrations++
        proximityListener = listener
        return Cancellable { proximityListener = null }
    }

    fun lie(z: Float, millis: Long) = repeat((millis / 50).toInt()) {
        now += 50
        motionListener?.invoke(Motion(0f, 0f, z, Duration.ofMillis(now)))
    }

    fun flip() {
        lie(UP, 400)
        lie(DOWN, 600)
    }

    val off: Boolean get() = motionListener == null && proximityListener == null
}

internal class FakeWake : WakeHold {
    var held = false

    override fun acquire(atMost: Duration) {
        held = true
    }

    override fun release() {
        held = false
    }
}

class FlipDetectorTest {
    @Test
    fun firesOnceWhenTurnedFaceDownWithinASecond() {
        val table = Table().lie(UP, 500).lie(0f, 200, x = 9.8f)

        table.lie(DOWN, 350)
        assertEquals(0, table.fired)
        table.lie(DOWN, 50)
        assertEquals(1, table.fired)
        table.lie(UP, 500).lie(DOWN, 1_000)
        assertEquals(1, table.fired)
    }

    @Test
    fun ignoresAPhoneAlreadyFaceDown() {
        assertEquals(0, Table().lie(DOWN, 5_000).fired)
    }

    @Test
    fun ignoresAPhoneThatWasCoveredWhileFaceUp() {
        assertEquals(0, Table().lie(UP, 1_000, covered = true).lie(DOWN, 1_000, covered = true).fired)
    }

    @Test
    fun givesUpWhenThePhoneGoesIntoAPocket() {
        val table = Table().lie(UP, 500).lie(0f, 300, covered = true, x = 9.8f).lie(DOWN, 1_000, covered = true)

        assertEquals(0, table.fired)
    }

    @Test
    fun countsATableCoveringTheScreenAsTheEndOfTheFlip() {
        assertEquals(1, Table().lie(UP, 500).lie(DOWN, 500, covered = true).fired)
    }

    @Test
    fun ignoresShakingAndTilting() {
        val shaken = Table().lie(UP, 500)
        repeat(10) { shaken.lie(DOWN, 200).lie(-20f, 100) }
        assertEquals(0, shaken.fired)

        assertEquals(0, Table().lie(UP, 500).lie(-5f, 2_000, x = 8.4f).fired)
        // A moment face up is not enough to start from.
        assertEquals(0, Table().lie(UP, 150).lie(DOWN, 1_000).fired)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class CallGesturesTest {
    private val sensors = FakeSensors()
    private val wake = FakeWake()
    private var flips = 0

    private fun TestScope.gestures() = CallGestures(sensors, wake, VirtualScheduler(backgroundScope), { flips++ })

    @Test
    fun usesNoSensorUntilACallRingsAndLetsGoAfterwards() = runTest {
        val gestures = gestures()
        assertTrue(sensors.off)
        gestures.update(null, GestureSettings())
        assertTrue(sensors.off)

        gestures.update("call", GestureSettings())
        assertTrue(sensors.motionListener != null && sensors.proximityListener != null && wake.held)
        gestures.update("call", GestureSettings())
        assertEquals(2, sensors.registrations)

        gestures.update(null, GestureSettings())
        assertTrue(sensors.off)
        assertFalse(wake.held)
    }

    @Test
    fun usesNothingWithBothGesturesOff() = runTest {
        gestures().update("call", GestureSettings(flipToSilence = false, pocketProtection = false))

        assertEquals(0, sensors.registrations)
        assertFalse(wake.held)
    }

    @Test
    fun flipSilencesOnceAndFreesTheMotionSensor() = runTest {
        val gestures = gestures()
        gestures.update("call", GestureSettings())

        sensors.flip()

        assertEquals(1, flips)
        assertTrue(sensors.motionListener == null && !wake.held)
        assertTrue(sensors.proximityListener != null)
    }

    @Test
    fun pocketProtectionAloneNeedsNoMotionSensorOrWakeLock() = runTest {
        gestures().update("call", GestureSettings(flipToSilence = false))

        assertTrue(sensors.motionListener == null && !wake.held)
        assertTrue(sensors.proximityListener != null)
    }

    @Test
    fun blocksTouchesWhileCoveredAndAMomentAfter() = runTest {
        val gestures = gestures()
        gestures.update("call", GestureSettings())

        sensors.proximityListener?.invoke(true)
        assertTrue(gestures.touchBlocked.value)
        sensors.proximityListener?.invoke(false)
        advanceTimeBy(250)
        assertTrue(gestures.touchBlocked.value)
        // Covered again before the moment is over.
        sensors.proximityListener?.invoke(true)
        advanceTimeBy(1_000)
        assertTrue(gestures.touchBlocked.value)
        sensors.proximityListener?.invoke(false)
        advanceTimeBy(301)
        assertFalse(gestures.touchBlocked.value)
    }

    @Test
    fun neverBlocksTouchesWithPocketProtectionOffOrAfterTheCall() = runTest {
        val gestures = gestures()
        gestures.update("call", GestureSettings(pocketProtection = false))
        sensors.proximityListener?.invoke(true)
        assertFalse(gestures.touchBlocked.value)

        gestures.update("call", GestureSettings())
        val late = sensors.proximityListener
        late?.invoke(true)
        gestures.stop()
        assertFalse(gestures.touchBlocked.value)
        late?.invoke(true)
        assertFalse(gestures.touchBlocked.value)
    }

    @Test
    fun turnsEverythingOffAfterThreeMinutes() = runTest {
        val gestures = gestures()
        gestures.update("call", GestureSettings())
        sensors.proximityListener?.invoke(true)

        advanceTimeBy(180_001)

        assertTrue(sensors.off)
        assertFalse(wake.held)
        assertFalse(gestures.touchBlocked.value)
        // The same call does not turn them on again.
        gestures.update("call", GestureSettings())
        assertTrue(sensors.off)
    }

    @Test
    fun aSilencedCallStopsListeningForTheFlip() = runTest {
        val gestures = gestures()
        gestures.update("call", GestureSettings())

        gestures.flipNotNeeded()
        sensors.flip()

        assertEquals(0, flips)
        assertFalse(wake.held)
    }

    @Test
    fun aMissingOrBrokenMotionSensorCostsOnlyTheFlip() = runTest {
        sensors.hasMotion = false
        gestures().update("call", GestureSettings())
        assertFalse(wake.held)
        assertTrue(sensors.proximityListener != null)

        sensors.broken = true
        sensors.hasMotion = true
        gestures().update("call", GestureSettings())
        assertFalse(wake.held)
    }
}
