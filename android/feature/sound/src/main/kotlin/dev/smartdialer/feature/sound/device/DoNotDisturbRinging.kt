// How a call that Do Not Disturb lets through can still be heard and felt. In priority mode Android
// may drop a ringtone's sound and vibration from every app but its own, even for those callers.

package dev.smartdialer.feature.sound.device

import android.app.NotificationManager
import android.app.NotificationManager.Policy
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.provider.Settings
import kotlin.math.pow

/** What can announce a call that Do Not Disturb, as the phone is now, does not hold back. */
enum class RingVia {
    /** The app's sound and vibration, as a ringtone's. */
    Ringtone,

    /** The app's sound and vibration, as an alarm's, no louder than the ring volume. */
    Alarm,

    /** Neither would get through, so Android is asked to ring itself ([SystemRing]). */
    System,

    /** No call gets through: alarms only, or total silence. */
    Nothing,
}

/**
 * [interruptionFilter] is `NotificationManager.getCurrentInterruptionFilter`. [categories] and
 * [callSenders] are `priorityCategories` and `priorityCallSenders` of the policy in force, null
 * when it cannot be read; alarms are then taken to be allowed, as they are to begin with.
 * [alarmUsable] is false when an alarm would not do: the alarm volume is nothing, or the ringer
 * switch cannot be told, so that an alarm might sound or shake a silent phone.
 *
 * In priority mode Android mutes ringtones unless every caller and repeat callers may get through.
 */
internal fun ringVia(
    interruptionFilter: Int?,
    categories: Int?,
    callSenders: Int?,
    alarmUsable: Boolean = true,
): RingVia = when (interruptionFilter) {
    NotificationManager.INTERRUPTION_FILTER_ALARMS,
    NotificationManager.INTERRUPTION_FILTER_NONE,
    -> RingVia.Nothing

    NotificationManager.INTERRUPTION_FILTER_PRIORITY -> {
        fun has(category: Int) = categories != null && categories and category != 0
        val alarms = categories == null || has(Policy.PRIORITY_CATEGORY_ALARMS)
        val ringtones = has(Policy.PRIORITY_CATEGORY_CALLS) &&
            has(Policy.PRIORITY_CATEGORY_REPEAT_CALLERS) &&
            callSenders == Policy.PRIORITY_SENDERS_ANY
        when {
            alarms && alarmUsable -> RingVia.Alarm
            ringtones -> RingVia.Ringtone
            else -> RingVia.System
        }
    }

    else -> RingVia.Ringtone
}

/** One volume setting: its step, the highest step, and the step's gain in decibels if known. */
internal data class StreamLevel(val index: Int, val max: Int, val decibels: Float? = null)

/** The span assumed between silence and full volume when the phone does not tell the gains. */
private const val ASSUMED_RANGE_DECIBELS = 60f

private const val DECIBELS_PER_TENFOLD = 20f

/**
 * The share of full volume, from 0 to 1, at which a player on the [alarm] volume is no louder than
 * one on the [ring] volume. A quieter alarm volume cannot be made up for, so it stays at 1.
 */
internal fun alarmShare(ring: StreamLevel, alarm: StreamLevel): Float {
    if (ring.index <= 0 || ring.max <= 0 || alarm.max <= 0) return 0f
    val ringGain = ring.decibels?.takeIf { it.isFinite() }
    val alarmGain = alarm.decibels?.takeIf { it.isFinite() }
    val difference = if (ringGain != null && alarmGain != null) {
        ringGain - alarmGain
    } else {
        ASSUMED_RANGE_DECIBELS * (ring.index.toFloat() / ring.max - alarm.index.toFloat() / alarm.max)
    }
    return 10f.pow(difference / DECIBELS_PER_TENFOLD).coerceIn(0f, 1f)
}

/** What the phone's Do Not Disturb and volumes leave of ringing. It changes none of them. */
class DoNotDisturbRinging(context: Context) {
    private val resolver = context.contentResolver
    private val audio = context.getSystemService(AudioManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)

    /** [RingVia] for a call the phone does not hold back. May throw. */
    fun via(): RingVia {
        val filter = notifications?.currentInterruptionFilter
        if (filter != NotificationManager.INTERRUPTION_FILTER_PRIORITY) return ringVia(filter, null, null)
        // Needs no access to the Do Not Disturb settings.
        val policy = readable { notifications.consolidatedNotificationPolicy }
        val saved = readable { Settings.Global.getInt(resolver, Settings.Global.MODE_RINGER, -1) } ?: -1
        // Without a record of the switch, a ring volume of nothing may mean a silent phone.
        val switchKnown = saved >= 0 || audio?.getStreamVolume(AudioManager.STREAM_RING) != 0
        val alarmUsable = switchKnown && audio?.getStreamVolume(AudioManager.STREAM_ALARM) != 0
        return ringVia(filter, policy?.priorityCategories, policy?.priorityCallSenders, alarmUsable)
    }

    /** [alarmShare] of the volumes as they are, on the phone's own speaker. May throw. */
    fun alarmShareOfRing(): Float = shareOfRing(AudioManager.STREAM_ALARM)

    internal fun callShareOfRing(): Float = shareOfRing(AudioManager.STREAM_VOICE_CALL)

    private fun shareOfRing(stream: Int): Float {
        val manager = checkNotNull(audio) { "No audio service" }
        fun level(stream: Int): StreamLevel {
            val index = manager.getStreamVolume(stream)
            val gain = readable {
                manager.getStreamVolumeDb(stream, index, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
            }
            return StreamLevel(index, manager.getStreamMaxVolume(stream), gain)
        }
        return alarmShare(level(AudioManager.STREAM_RING), level(stream))
    }

    // What a phone keeps from apps is done without.
    @Suppress("TooGenericExceptionCaught")
    private fun <T> readable(read: () -> T): T? = try {
        read()
    } catch (_: Exception) {
        null
    }
}
