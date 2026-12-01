package dev.smartdialer.phone

import android.annotation.SuppressLint
import android.content.Context
import android.os.PowerManager
import android.telecom.Call
import android.telecom.CallAudioState

// Turning the screen off while the phone is against the cheek.

/**
 * Whether the screen should go dark when something is near it: a call is under way and heard through
 * the earpiece. Never while the user has a SIM to choose, and never before the audio route is known.
 */
internal fun wantsScreenOffNearEar(states: List<Int>, route: Int?): Boolean =
    route == CallAudioState.ROUTE_EARPIECE &&
        Call.STATE_SELECT_PHONE_ACCOUNT !in states &&
        states.any(::usesTheEar)

private fun usesTheEar(state: Int): Boolean = state == Call.STATE_DIALING ||
    state == Call.STATE_CONNECTING || state == Call.STATE_ACTIVE || state == Call.STATE_HOLDING

/** A lock that darkens the screen while the proximity sensor is covered. */
internal interface ScreenOffLock {
    val held: Boolean

    fun hold()

    /** With [waitUntilAway] the screen stays dark until the phone has been moved away. */
    fun release(waitUntilAway: Boolean)
}

/** Holds [lock] exactly while the calls call for it. */
internal class ProximityGuard(private val lock: ScreenOffLock) {
    /** Follows the [states] of the live calls and the audio [route]. */
    fun update(states: List<Int>, route: Int?) {
        if (wantsScreenOffNearEar(states, route)) {
            if (!lock.held) lock.hold()
        } else if (lock.held) {
            // A call that just ended may still be at the ear. Otherwise the screen is needed now.
            lock.release(waitUntilAway = states.all(::isOver))
        }
    }

    /** Lets go when there are no more calls to look after. */
    fun stop() {
        if (lock.held) lock.release(waitUntilAway = true)
    }
}

/** Android's proximity wake lock. Does nothing on a device that has none. */
internal class ProximityWakeLock(context: Context) : ScreenOffLock {
    private val lock: PowerManager.WakeLock? = context.getSystemService(PowerManager::class.java)
        ?.takeIf { it.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK) }
        ?.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "SmartDialer:proximity")
        ?.apply { setReferenceCounted(false) }

    override val held: Boolean get() = lock?.isHeld == true

    // No time limit: a call has none. The lock is released with the call, and by Android if the
    // process ends.
    @SuppressLint("WakelockTimeout")
    override fun hold() {
        lock?.acquire()
    }

    override fun release(waitUntilAway: Boolean) {
        if (!held) return
        lock?.release(if (waitUntilAway) PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY else 0)
    }
}
