// Whether a call may make noise, as plain functions.

package dev.smartdialer.feature.sound.ring

import dev.smartdialer.feature.sound.device.PhoneAudio
import dev.smartdialer.feature.sound.device.RingerSwitch
import dev.smartdialer.model.RingMode

/**
 * Whether a call sounds, vibrates, both or neither. [throughSilent] says that the phone's silent
 * switch or ring volume would stop it, and the person is allowed to ring all the same.
 */
internal data class RingPlan(
    val sound: Boolean = false,
    val vibrate: Boolean = false,
    val throughSilent: Boolean = false,
) {
    val quiet: Boolean get() = !sound && !vibrate
}

internal val RingMode.sounds: Boolean get() = this == RingMode.Both || this == RingMode.Ring

internal val RingMode.vibrates: Boolean get() = this == RingMode.Both || this == RingMode.Vibrate

/**
 * What a ringing call does. The phone comes first: another call, Do Not Disturb
 * ([allowedByDoNotDisturb] is false) and the silent switch each end all noise. On vibrate, every
 * call that is not silent vibrates and none sounds. Otherwise [mode], the person's choice or
 * everyone's, decides.
 *
 * A request to ring silently and a [mode] of Silent also end all noise, but only when
 * [emergencyCallback] is false. A call that is or may be a call back after an emergency ignores the
 * request, and rings and vibrates in place of Silent.
 *
 * [ringThroughSilent] is the person's own opt-in. It sets aside the silent switch, vibrate and a
 * ring volume of nothing, so that [mode] alone decides. It never sets aside Do Not Disturb, another
 * call, a request to ring silently or a [mode] of Silent.
 */
internal fun planRing(
    mode: RingMode,
    phone: PhoneAudio,
    allowedByDoNotDisturb: Boolean,
    silentRequested: Boolean = false,
    otherCall: Boolean = false,
    emergencyCallback: Boolean? = null,
    ringThroughSilent: Boolean = false,
): RingPlan {
    val maySilence = emergencyCallback == false
    val chosen = if (mode == RingMode.Silent && !maySilence) RingMode.Both else mode
    val muted = phone.ringer != RingerSwitch.Normal || phone.ringVolumeZero
    return when {
        otherCall || !allowedByDoNotDisturb -> RingPlan()
        silentRequested && maySilence -> RingPlan()
        chosen == RingMode.Silent -> RingPlan()
        ringThroughSilent && muted -> RingPlan(chosen.sounds, chosen.vibrates, throughSilent = true)
        phone.ringer == RingerSwitch.Silent -> RingPlan()
        phone.ringer == RingerSwitch.Vibrate -> RingPlan(vibrate = true)
        else -> RingPlan(sound = chosen.sounds && !phone.ringVolumeZero, vibrate = chosen.vibrates)
    }
}

/** How long a ringtone that starts quiet takes to reach full volume. */
internal const val RAMP_MILLIS = 8_000L

private const val QUIET_VOLUME = 0.15f

/** The volume, as a share of the ring volume, [elapsedMillis] after ringing began. */
internal fun ringVolume(elapsedMillis: Long, startQuiet: Boolean): Float {
    if (!startQuiet) return 1f
    val share = (elapsedMillis.toFloat() / RAMP_MILLIS).coerceIn(0f, 1f)
    return QUIET_VOLUME + (1f - QUIET_VOLUME) * share
}
