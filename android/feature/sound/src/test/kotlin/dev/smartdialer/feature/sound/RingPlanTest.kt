package dev.smartdialer.feature.sound

import dev.smartdialer.feature.sound.device.PhoneAudio
import dev.smartdialer.feature.sound.device.RingerSwitch
import dev.smartdialer.feature.sound.ring.RAMP_MILLIS
import dev.smartdialer.feature.sound.ring.RingPlan
import dev.smartdialer.feature.sound.ring.planRing
import dev.smartdialer.feature.sound.ring.ringVolume
import dev.smartdialer.model.RingMode
import org.junit.Assert.assertEquals
import org.junit.Test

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
    fun aQuietStartGetsLouder() {
        assertEquals(1f, ringVolume(0, startQuiet = false), 0f)
        assertEquals(0.15f, ringVolume(0, startQuiet = true), 0.001f)
        assertEquals(0.575f, ringVolume(RAMP_MILLIS / 2, startQuiet = true), 0.001f)
        assertEquals(1f, ringVolume(RAMP_MILLIS * 3, startQuiet = true), 0f)
    }
}
