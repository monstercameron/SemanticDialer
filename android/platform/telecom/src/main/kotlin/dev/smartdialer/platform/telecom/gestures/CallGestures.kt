package dev.smartdialer.platform.telecom.gestures

import dev.smartdialer.model.GestureSettings
import dev.smartdialer.platform.telecom.Cancellable
import dev.smartdialer.platform.telecom.Scheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Duration

/** The two sensors. Each returns null when the phone has none, and reports on the main thread. */
interface GestureSensors {
    fun motion(listener: (Motion) -> Unit): Cancellable?

    /** [listener] hears whether something is close to the screen. */
    fun proximity(listener: (covered: Boolean) -> Unit): Cancellable?
}

/** Keeps the processor awake so that sensor readings arrive with the screen off. */
interface WakeHold {
    /** Lets go by itself after [atMost]. */
    fun acquire(atMost: Duration)

    fun release()
}

/** No call rings longer than this; sensors still on by then are turned off. */
private val LONGEST_RING: Duration = Duration.ofMinutes(3)

/** A cover must be gone this long before touches count again. */
private val UNCOVERED_FOR: Duration = Duration.ofMillis(300)

/**
 * Flip to silence and pocket protection. Sensors are on only while a call rings, only those the
 * settings need, and the accelerometer only until the phone is silent. Main thread only.
 */
class CallGestures(
    private val sensors: GestureSensors,
    private val wake: WakeHold,
    private val timer: Scheduler,
    private val flipped: () -> Unit,
    private val log: (String) -> Unit = {},
) {
    private val blocked = MutableStateFlow(false)

    /**
     * While true, the ringing screen ignores touches on Answer and Decline: something covers the
     * phone. Hardware keys are not affected. False whenever nothing is known.
     */
    val touchBlocked: StateFlow<Boolean> = blocked.asStateFlow()

    private var ringing: Any? = null
    private var settings: GestureSettings? = null

    private var motion: Cancellable? = null
    private var proximity: Cancellable? = null
    private var uncovering: Cancellable? = null
    private var limit: Cancellable? = null
    private var covered = false

    /** Tells apart the readings of an earlier call that arrive late. */
    private var round = 0

    /** [call] names the ringing call, or is null when none rings. Safe to repeat. */
    fun update(call: Any?, gestures: GestureSettings) {
        if (call == ringing && gestures == settings) return
        turnOff()
        ringing = call
        settings = gestures
        if (call != null && (gestures.flipToSilence || gestures.pocketProtection)) turnOn(gestures)
    }

    /** The call has been silenced, so there is nothing left for a flip to do. */
    fun flipNotNeeded() = stopMotion()

    /** Turns everything off. Safe to repeat. */
    fun stop() {
        turnOff()
        ringing = null
        settings = null
    }

    private fun turnOn(gestures: GestureSettings) {
        val mine = round
        limit = timer.schedule(LONGEST_RING) { if (mine == round) turnOff() }
        // The flip needs it too, to tell a table from a pocket.
        proximity = register("proximity") {
            sensors.proximity { near -> if (mine == round) covered(near, gestures.pocketProtection) }
        }
        if (!gestures.flipToSilence) return
        val detector = FlipDetector()
        var done = false
        motion = register("motion") {
            sensors.motion { reading ->
                if (mine == round && !done && detector.sample(reading, covered)) {
                    done = true
                    stopMotion()
                    flipped()
                }
            }
        }
        if (motion != null) attempt("stay awake") { wake.acquire(LONGEST_RING) }
    }

    private fun covered(near: Boolean, protect: Boolean) {
        covered = near
        uncovering?.cancel()
        uncovering = null
        if (!protect) return
        if (near) {
            blocked.value = true
        } else if (blocked.value) {
            val mine = round
            uncovering = timer.schedule(UNCOVERED_FOR) { if (mine == round) blocked.value = false }
        }
    }

    private fun stopMotion() {
        val listening = motion ?: return
        motion = null
        attempt("stop the motion sensor", listening::cancel)
        attempt("sleep", wake::release)
    }

    private fun turnOff() {
        round++
        stopMotion()
        proximity?.let { attempt("stop the proximity sensor", it::cancel) }
        proximity = null
        uncovering?.cancel()
        uncovering = null
        limit?.cancel()
        limit = null
        covered = false
        blocked.value = false
    }

    // A sensor that fails only takes its gesture away.
    private fun register(name: String, start: () -> Cancellable?): Cancellable? = try {
        start()
    } catch (e: RuntimeException) {
        log("The $name sensor failed: ${e.javaClass.simpleName}")
        null
    }

    private fun attempt(what: String, action: () -> Unit) {
        try {
            action()
        } catch (e: RuntimeException) {
            log("Could not $what: ${e.javaClass.simpleName}")
        }
    }
}
