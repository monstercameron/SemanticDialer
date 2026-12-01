package dev.smartdialer.platform.telecom.gestures

import java.time.Duration
import kotlin.math.sqrt

/** One accelerometer reading in meters per second squared, [z] pointing out of the screen. */
data class Motion(val x: Float, val y: Float, val z: Float, val at: Duration)

/** A phone that is held or lying still measures about gravity. */
private val STILL = 7.0f..12.5f
private const val FACE_UP = 6.5f
private const val FACE_DOWN = -7.5f

/** Covered while tilted further up than this means something other than a table covers it. */
private const val TURNED_AWAY = -4.0f

private val UP_FOR: Duration = Duration.ofMillis(200)
private val DOWN_FOR: Duration = Duration.ofMillis(350)

/**
 * Notices a phone being turned face down. It must first have been seen face up with nothing over it,
 * so that a phone that already lies face down, or sits in a pocket, silences nothing. Fires once.
 */
class FlipDetector {
    private var upSince: Duration? = null
    private var downSince: Duration? = null
    private var armed = false
    private var fired = false

    /** True for the reading that completes the flip. [covered] is the proximity sensor's answer. */
    fun sample(motion: Motion, covered: Boolean): Boolean {
        if (fired) return false
        val (x, y, z, at) = motion
        val still = sqrt(x * x + y * y + z * z) in STILL
        if (armed && covered && z > TURNED_AWAY) {
            armed = false
            upSince = null
        }
        if (!armed) {
            if (still && z > FACE_UP && !covered) {
                val since = upSince ?: at.also { upSince = it }
                armed = at - since >= UP_FOR
                downSince = null
            } else {
                upSince = null
            }
            return false
        }
        if (!still || z >= FACE_DOWN) {
            downSince = null
            return false
        }
        val since = downSince ?: at.also { downSince = it }
        fired = at - since >= DOWN_FOR
        return fired
    }
}
