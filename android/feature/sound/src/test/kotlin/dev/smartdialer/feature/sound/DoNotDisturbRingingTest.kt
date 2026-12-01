package dev.smartdialer.feature.sound

import android.app.NotificationManager
import android.app.NotificationManager.Policy
import dev.smartdialer.feature.sound.device.PhoneAudio
import dev.smartdialer.feature.sound.device.RingVia
import dev.smartdialer.feature.sound.device.RingerSwitch
import dev.smartdialer.feature.sound.device.StreamLevel
import dev.smartdialer.feature.sound.device.alarmShare
import dev.smartdialer.feature.sound.device.ringVia
import dev.smartdialer.feature.sound.ring.RingPlan
import dev.smartdialer.feature.sound.ring.planRing
import dev.smartdialer.model.RingMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val ALL = NotificationManager.INTERRUPTION_FILTER_ALL
private const val PRIORITY = NotificationManager.INTERRUPTION_FILTER_PRIORITY
private const val ALARMS_ONLY = NotificationManager.INTERRUPTION_FILTER_ALARMS
private const val TOTAL_SILENCE = NotificationManager.INTERRUPTION_FILTER_NONE
private const val UNKNOWN = NotificationManager.INTERRUPTION_FILTER_UNKNOWN

private const val CALLS = Policy.PRIORITY_CATEGORY_CALLS
private const val REPEAT = Policy.PRIORITY_CATEGORY_REPEAT_CALLERS
private const val ALARMS = Policy.PRIORITY_CATEGORY_ALARMS

class DoNotDisturbRingingTest {
    private fun priority(categories: Int?, senders: Int = Policy.PRIORITY_SENDERS_STARRED, usable: Boolean = true) =
        ringVia(PRIORITY, categories, senders, usable)

    @Test
    fun withoutDoNotDisturbARingtoneIsARingtone() {
        listOf(ALL, UNKNOWN, null).forEach {
            assertEquals(RingVia.Ringtone, ringVia(it, 0, Policy.PRIORITY_SENDERS_STARRED))
        }
    }

    @Test
    fun alarmsOnlyAndTotalSilenceLetNoCallBeHeard() {
        listOf(ALARMS_ONLY, TOTAL_SILENCE).forEach {
            assertEquals(RingVia.Nothing, ringVia(it, CALLS or REPEAT or ALARMS, Policy.PRIORITY_SENDERS_ANY))
        }
    }

    @Test
    fun inPriorityModeAnAlarmIsUsedWhereAlarmsAreAllowed() {
        assertEquals(RingVia.Alarm, priority(CALLS or REPEAT or ALARMS))
        assertEquals(RingVia.Alarm, priority(ALARMS))
        assertEquals(RingVia.Alarm, priority(CALLS or REPEAT or ALARMS, Policy.PRIORITY_SENDERS_ANY))
        // As Do Not Disturb starts out, which is what is assumed when it cannot be read.
        assertEquals(RingVia.Alarm, priority(null))
    }

    @Test
    fun withoutAlarmsAndroidRingsUnlessRingtonesAreNotMutedAtAll() {
        assertEquals(RingVia.System, priority(CALLS or REPEAT))
        assertEquals(RingVia.System, priority(CALLS, Policy.PRIORITY_SENDERS_ANY))
        assertEquals(RingVia.System, priority(REPEAT, Policy.PRIORITY_SENDERS_ANY))
        assertEquals(RingVia.Ringtone, priority(CALLS or REPEAT, Policy.PRIORITY_SENDERS_ANY))
    }

    @Test
    fun anAlarmThatWouldNotDoIsNotUsed() {
        assertEquals(RingVia.System, priority(CALLS or REPEAT or ALARMS, usable = false))
        assertEquals(RingVia.Ringtone, priority(CALLS or REPEAT or ALARMS, Policy.PRIORITY_SENDERS_ANY, false))
    }

    /** Every filter, caller, switch, choice and alarm setting, against the rule said once. */
    @Test
    fun theWholeMatrix() {
        var seen = 0
        listOf(ALL, PRIORITY, ALARMS_ONLY, TOTAL_SILENCE).forEach { filter ->
            listOf(true, false).forEach { alarms ->
                val via = ringVia(filter, CALLS or REPEAT or if (alarms) ALARMS else 0, Policy.PRIORITY_SENDERS_STARRED)
                listOf(true, false).forEach { allowed ->
                    RingerSwitch.entries.forEach { switch ->
                        RingMode.entries.forEach { mode ->
                            listOf(true, false).forEach { through ->
                                val phone = PhoneAudio(switch, doNotDisturb = filter != ALL, via = via)
                                val plan = planRing(
                                    mode,
                                    phone,
                                    allowed,
                                    emergencyCallback = false,
                                    ringThroughSilent = through,
                                )
                                assertEquals(
                                    "filter $filter alarms $alarms allowed $allowed $switch $mode through $through",
                                    expected(filter, alarms, allowed, switch, mode, through),
                                    plan,
                                )
                                seen++
                            }
                        }
                    }
                }
            }
        }
        assertEquals(4 * 2 * 2 * 3 * 4 * 2, seen)
    }

    private fun expected(
        filter: Int,
        alarms: Boolean,
        allowed: Boolean,
        switch: RingerSwitch,
        mode: RingMode,
        through: Boolean,
    ): RingPlan {
        val nothing = RingPlan()
        if (!allowed || filter == ALARMS_ONLY || filter == TOTAL_SILENCE || mode == RingMode.Silent) return nothing
        val via = when {
            filter == ALL -> RingVia.Ringtone
            alarms -> RingVia.Alarm
            else -> RingVia.System
        }
        val sounds = mode == RingMode.Both || mode == RingMode.Ring
        val vibrates = mode == RingMode.Both || mode == RingMode.Vibrate
        // Ringing through silent needs an alarm to get through.
        if (through && switch != RingerSwitch.Normal && via != RingVia.System) {
            return RingPlan(sounds, vibrates, throughSilent = true, via = via)
        }
        return when (switch) {
            RingerSwitch.Silent -> nothing
            RingerSwitch.Vibrate -> RingPlan(vibrate = true, via = via)
            RingerSwitch.Normal -> RingPlan(sounds, vibrates, via = via)
        }
    }

    @Test
    fun anAlarmStandingInForARingtoneIsHeldToTheRingVolume() {
        val plan = RingPlan(sound = true, via = RingVia.Alarm)

        assertTrue(plan.asAlarm && plan.heldToRingVolume)
        assertTrue(!plan.copy(throughSilent = true).heldToRingVolume)
        assertTrue(!RingPlan(sound = true).asAlarm)
    }

    private fun level(index: Int, decibels: Float? = null, max: Int = 10) = StreamLevel(index, max, decibels)

    @Test
    fun theAlarmIsTurnedDownByTheDifferenceInGain() {
        // 20 decibels is a tenth of the amplitude.
        assertEquals(0.1f, alarmShare(level(3, -30f), level(6, -10f)), 0.001f)
        assertEquals(1f, alarmShare(level(5, -20f), level(5, -20f)), 0.001f)
    }

    @Test
    fun aQuieterAlarmVolumeStaysAsItIs() {
        assertEquals(1f, alarmShare(level(8, -5f), level(2, -40f)), 0f)
    }

    @Test
    fun noRingVolumeMeansNoSound() {
        assertEquals(0f, alarmShare(level(0, -10f), level(5, -10f)), 0f)
    }

    @Test
    fun withoutGainsTheStepsAreCompared() {
        // A third of the steps below, of an assumed 60 decibels: 20 decibels.
        val share = alarmShare(level(2, max = 6), level(4, max = 6))
        assertEquals(0.1f, share, 0.001f)
        assertEquals(share, alarmShare(level(2, Float.NEGATIVE_INFINITY, 6), level(4, -3f, 6)), 0f)
    }
}
