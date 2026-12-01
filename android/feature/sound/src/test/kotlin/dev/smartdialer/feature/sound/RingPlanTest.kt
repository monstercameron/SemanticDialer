package dev.smartdialer.feature.sound

import dev.smartdialer.feature.sound.device.PhoneAudio
import dev.smartdialer.feature.sound.device.RingVia
import dev.smartdialer.feature.sound.device.RingerSwitch
import dev.smartdialer.feature.sound.device.ringerSwitch
import dev.smartdialer.feature.sound.ring.RAMP_MILLIS
import dev.smartdialer.feature.sound.ring.RingPlan
import dev.smartdialer.feature.sound.ring.planRing
import dev.smartdialer.feature.sound.ring.ringVolume
import dev.smartdialer.model.RingMode
import org.junit.Assert.assertEquals
import org.junit.Test

// AudioManager's ringer modes.
private const val SILENT = 0
private const val VIBRATE = 1
private const val NORMAL = 2

class RingPlanTest {
    private val both = RingPlan(sound = true, vibrate = true)
    private val sound = RingPlan(sound = true)
    private val vibrate = RingPlan(vibrate = true)
    private val nothing = RingPlan()

    private fun plans(phone: PhoneAudio, allowed: Boolean = true, emergency: Boolean? = false) =
        RingMode.entries.map { planRing(it, phone, allowed, emergencyCallback = emergency) }

    @Test
    fun theModeDecidesOnANormalPhone() {
        // Both, Ring, Vibrate, Silent.
        assertEquals(listOf(both, sound, vibrate, nothing), plans(PhoneAudio()))
    }

    @Test
    fun onVibrateEveryCallThatIsNotSilentVibrates() {
        assertEquals(
            listOf(vibrate, vibrate, vibrate, nothing),
            plans(PhoneAudio(ringer = RingerSwitch.Vibrate)),
        )
    }

    @Test
    fun aSilentPhoneIsSilent() {
        assertEquals(List(4) { nothing }, plans(PhoneAudio(ringer = RingerSwitch.Silent)))
    }

    @Test
    fun doNotDisturbWins() {
        assertEquals(List(4) { nothing }, plans(PhoneAudio(doNotDisturb = true), allowed = false))
        // A caller it lets through rings as usual.
        assertEquals(listOf(both, sound, vibrate, nothing), plans(PhoneAudio(doNotDisturb = true)))
    }

    @Test
    fun noRingVolumeLeavesVibration() {
        assertEquals(
            listOf(vibrate, nothing, vibrate, nothing),
            plans(PhoneAudio(ringVolumeZero = true)),
        )
    }

    @Test
    fun aRequestForSilenceAndASecondCallMakeNoNoise() {
        val asked = planRing(RingMode.Both, PhoneAudio(), true, silentRequested = true, emergencyCallback = false)

        assertEquals(nothing, asked)
        assertEquals(nothing, planRing(RingMode.Both, PhoneAudio(), true, otherCall = true))
    }

    @Test
    fun neitherSilentModeNorARequestSilencesAPossibleEmergencyCallback() {
        listOf(true, null).forEach { emergency ->
            assertEquals(listOf(both, sound, vibrate, both), plans(PhoneAudio(), emergency = emergency))
            RingMode.entries.forEach { mode ->
                val plan = planRing(mode, PhoneAudio(), true, silentRequested = true, emergencyCallback = emergency)
                assertEquals(false, plan.quiet)
            }
        }
    }

    @Test
    fun thePhonesOwnSettingsStillApplyToAnEmergencyCallback() {
        val silent = PhoneAudio(ringer = RingerSwitch.Silent)
        val onVibrate = PhoneAudio(ringer = RingerSwitch.Vibrate)

        assertEquals(List(4) { nothing }, plans(silent, emergency = true))
        assertEquals(List(4) { nothing }, plans(PhoneAudio(doNotDisturb = true), allowed = false, emergency = true))
        assertEquals(List(4) { vibrate }, plans(onVibrate, emergency = true))
    }

    @Test
    fun ringingThroughSilentLetsTheModeDecideOnAMutedPhone() {
        val muted = listOf(
            PhoneAudio(ringer = RingerSwitch.Silent, ringVolumeZero = true),
            PhoneAudio(ringer = RingerSwitch.Vibrate, ringVolumeZero = true),
            PhoneAudio(ringVolumeZero = true),
        )

        muted.forEach { phone ->
            val plans = RingMode.entries.map {
                planRing(it, phone, true, emergencyCallback = false, ringThroughSilent = true)
            }
            val through = listOf(both, sound, vibrate).map { it.copy(throughSilent = true) }
            assertEquals(through + nothing, plans)
        }
    }

    @Test
    fun ringingThroughSilentChangesNothingOnAPhoneThatRings() {
        val plan = planRing(RingMode.Both, PhoneAudio(), true, ringThroughSilent = true)

        assertEquals(both, plan)
    }

    @Test
    fun ringingThroughSilentNeverPassesDoNotDisturbASecondCallOrARequestForSilence() {
        val silent = PhoneAudio(ringer = RingerSwitch.Silent, doNotDisturb = true, via = RingVia.Alarm)

        fun plan(allowed: Boolean = true, otherCall: Boolean = false, asked: Boolean = false) = planRing(
            RingMode.Both,
            silent,
            allowed,
            silentRequested = asked,
            otherCall = otherCall,
            emergencyCallback = false,
            ringThroughSilent = true,
        )

        assertEquals(nothing, plan(allowed = false))
        assertEquals(nothing, plan(otherCall = true))
        assertEquals(nothing, plan(asked = true))
        assertEquals(both.copy(throughSilent = true, via = RingVia.Alarm), plan())
    }

    @Test
    fun underDoNotDisturbTheSwitchIsNotReadFromTheModeThatSaysSilent() {
        // As seen on Android 17 in priority mode: reported silent, the user's switch on ring.
        val seen = ringerSwitch(SILENT, saved = NORMAL, doNotDisturb = true, ringVolumeZero = false)

        assertEquals(RingerSwitch.Normal, seen)
        assertEquals(both, planRing(RingMode.Both, PhoneAudio(seen, doNotDisturb = true), true))
    }

    @Test
    fun underDoNotDisturbAVibrateOrSilentSwitchStillCounts() {
        assertEquals(RingerSwitch.Vibrate, ringerSwitch(SILENT, VIBRATE, true, ringVolumeZero = true))
        assertEquals(RingerSwitch.Silent, ringerSwitch(SILENT, SILENT, true, ringVolumeZero = true))
    }

    @Test
    fun withoutARecordOfTheSwitchTheRingVolumeTells() {
        listOf(null, -1).forEach { unknown ->
            assertEquals(RingerSwitch.Normal, ringerSwitch(SILENT, unknown, true, ringVolumeZero = false))
            assertEquals(RingerSwitch.Vibrate, ringerSwitch(SILENT, unknown, true, ringVolumeZero = true))
        }
    }

    @Test
    fun withoutDoNotDisturbTheReportedModeIsTheSwitch() {
        assertEquals(RingerSwitch.Silent, ringerSwitch(SILENT, NORMAL, false, ringVolumeZero = true))
        assertEquals(RingerSwitch.Vibrate, ringerSwitch(VIBRATE, NORMAL, false, ringVolumeZero = true))
        assertEquals(RingerSwitch.Normal, ringerSwitch(NORMAL, null, false, ringVolumeZero = false))
        assertEquals(RingerSwitch.Normal, ringerSwitch(null, null, false, ringVolumeZero = false))
    }

    @Test
    fun aQuietStartGetsLouder() {
        assertEquals(1f, ringVolume(0, startQuiet = false), 0f)
        assertEquals(0.15f, ringVolume(0, startQuiet = true), 0.001f)
        assertEquals(0.575f, ringVolume(RAMP_MILLIS / 2, startQuiet = true), 0.001f)
        assertEquals(1f, ringVolume(RAMP_MILLIS * 3, startQuiet = true), 0f)
    }
}
