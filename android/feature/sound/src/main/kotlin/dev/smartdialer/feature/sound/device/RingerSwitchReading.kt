// Which way the user's ringer switch points, as a plain function.

package dev.smartdialer.feature.sound.device

import android.media.AudioManager

private fun switchOf(mode: Int?): RingerSwitch? = when (mode) {
    AudioManager.RINGER_MODE_SILENT -> RingerSwitch.Silent
    AudioManager.RINGER_MODE_VIBRATE -> RingerSwitch.Vibrate
    AudioManager.RINGER_MODE_NORMAL -> RingerSwitch.Normal
    else -> null
}

/**
 * The user's ringer switch. [reported] is `AudioManager.getRingerMode`, which under Do Not Disturb
 * may say silent whatever the switch says (the note in AOSP's Telecom `Ringer`). Then [saved], the
 * system's own record of the switch (`Settings.Global.MODE_RINGER`), decides. Without it, as
 * Telecom does, a ring volume above nothing means the phone rings; otherwise the app vibrates and
 * Android drops the vibration if the phone really is silent.
 */
internal fun ringerSwitch(reported: Int?, saved: Int?, doNotDisturb: Boolean, ringVolumeZero: Boolean): RingerSwitch =
    if (!doNotDisturb) {
        switchOf(reported) ?: RingerSwitch.Normal
    } else {
        switchOf(saved) ?: if (ringVolumeZero) RingerSwitch.Vibrate else RingerSwitch.Normal
    }

/**
 * The same reading as one of `AudioManager.RINGER_MODE_*`, for the call service's last-resort
 * ringer.
 */
fun ringerModeBySwitch(reported: Int?, saved: Int?, doNotDisturb: Boolean, ringVolumeZero: Boolean): Int =
    when (ringerSwitch(reported, saved, doNotDisturb, ringVolumeZero)) {
        RingerSwitch.Silent -> AudioManager.RINGER_MODE_SILENT
        RingerSwitch.Vibrate -> AudioManager.RINGER_MODE_VIBRATE
        RingerSwitch.Normal -> AudioManager.RINGER_MODE_NORMAL
    }
