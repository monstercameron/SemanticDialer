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

    private fun plans(phone: PhoneAudio, allowed: Boolean = true) =
        RingMode.entries.map { planRing(it, phone, allowed) }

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
        assertEquals(nothing, planRing(RingMode.Both, PhoneAudio(), true, silentRequested = true))
        assertEquals(nothing, planRing(RingMode.Both, PhoneAudio(), true, otherCall = true))
    }

    @Test
    fun aQuietStartGetsLouder() {
        assertEquals(1f, ringVolume(0, startQuiet = false), 0f)
        assertEquals(0.15f, ringVolume(0, startQuiet = true), 0.001f)
        assertEquals(0.575f, ringVolume(RAMP_MILLIS / 2, startQuiet = true), 0.001f)
        assertEquals(1f, ringVolume(RAMP_MILLIS * 3, startQuiet = true), 0f)
    }
}
