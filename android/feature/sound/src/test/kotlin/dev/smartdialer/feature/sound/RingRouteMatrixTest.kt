@file:OptIn(ExperimentalCoroutinesApi::class)

package dev.smartdialer.feature.sound

import dev.smartdialer.feature.sound.device.PhoneAudio
import dev.smartdialer.feature.sound.device.RingVia
import dev.smartdialer.feature.sound.device.RingerSwitch
import dev.smartdialer.feature.sound.device.SystemRingChannel
import dev.smartdialer.feature.sound.device.systemRingTag
import dev.smartdialer.feature.sound.ring.AppRinger
import dev.smartdialer.feature.sound.ring.RingProblem
import dev.smartdialer.feature.sound.ring.RingingCall
import dev.smartdialer.feature.sound.ring.SYSTEM_RING_CHECK_MILLIS
import dev.smartdialer.model.CallId
import dev.smartdialer.model.PersonSound
import dev.smartdialer.model.RingMode
import dev.smartdialer.testing.data.FakeRepositories
import dev.smartdialer.testing.platform.testAppDispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Which of the app's own player, the app's alarm and Android's own ringing announces a call, for
 * every caller, ringer switch, choice of the person and Do Not Disturb setting; and that none is
 * louder than the ring volume, and no call is announced twice. The phone's volumes are not touched
 * by anything here: no device in [Rig] can set one.
 */
class RingRouteMatrixTest {
    private val alarmShare = 0.4f

    private data class Case(
        val via: RingVia,
        val allowed: Boolean,
        val switch: RingerSwitch,
        val mode: RingMode,
        val ringVolumeZero: Boolean,
    ) {
        val doNotDisturb get() = via != RingVia.Ringtone
        val label get() = "$via allowed=$allowed $switch $mode ringVolumeZero=$ringVolumeZero"

        /** What the phone and the person's choice allow, whoever carries it. */
        val sounds: Boolean
            get() = mode.let { it == RingMode.Both || it == RingMode.Ring } && switch == RingerSwitch.Normal &&
                !ringVolumeZero

        val vibrates: Boolean
            get() = when (switch) {
                RingerSwitch.Normal -> mode == RingMode.Both || mode == RingMode.Vibrate
                RingerSwitch.Vibrate -> true
                RingerSwitch.Silent -> false
            }

        val announced: Boolean
            get() = allowed && via != RingVia.Nothing && mode != RingMode.Silent && (sounds || vibrates)
    }

    private fun cases() = sequence {
        for (via in RingVia.entries) {
            for (allowed in listOf(true, false)) {
                for (switch in RingerSwitch.entries) {
                    for (mode in RingMode.entries) {
                        for (zero in listOf(true, false)) yield(Case(via, allowed, switch, mode, zero))
                    }
                }
            }
        }
    }

    private suspend fun TestScope.ringOnce(case: Case, rig: Rig): Pair<AppRinger, MutableList<RingProblem>> {
        val data = repositories()
        data.maya(PersonSound(mode = case.mode))
        rig.phone.audio = PhoneAudio(case.switch, case.doNotDisturb, case.ringVolumeZero, case.via)
        rig.phone.alarmShare = alarmShare
        val problems = mutableListOf<RingProblem>()
        val ringer = AppRinger(
            data.repositories,
            rig.playback,
            rig.contactTones,
            rig.backup,
            this,
            testAppDispatchers(testScheduler),
            onProblem = { _, problem -> problems += problem },
        )
        ringer.ring(
            RingingCall(
                CallId("live:7"),
                number = mayaNumber,
                suppressedByDoNotDisturb = !case.allowed,
                emergencyCallback = false,
            ),
        )
        advanceTimeBy(SYSTEM_RING_CHECK_MILLIS + 1_000)
        return ringer to problems
    }

    @Test
    fun everyAllowedCallIsAnnouncedByExactlyOneRouteAndNoBlockedCallByAny() = runTest {
        var seen = 0
        for (case in cases()) {
            val rig = Rig()
            val (ringer, problems) = ringOnce(case, rig)
            val player = rig.player.started.isNotEmpty()
            val alarmVibration = rig.vibrator.starts > 0
            val android = rig.systemRing.ringing
            val label = case.label

            if (!case.announced) {
                // A blocked caller, a muted phone or a person's Silent: nothing at all, anywhere.
                assertTrue(label, !player && !alarmVibration && android == null && rig.backup.ringing.not())
            } else {
                when (case.via) {
                    RingVia.System -> {
                        // Android rings, once, as asked; the app plays and vibrates nothing of its own.
                        assertEquals(label, FakeSystemRing.Asked(mayaNumber, case.sounds, case.vibrates), android)
                        assertEquals(label, CallId("live:7"), rig.systemRing.call)
                        assertTrue(label, !player && !alarmVibration && !rig.backup.ringing)
                    }

                    RingVia.Alarm -> {
                        assertNull(label, android)
                        assertEquals(label, case.sounds, player)
                        assertEquals(label, case.vibrates, alarmVibration)
                        if (case.vibrates) assertEquals(label, true, rig.vibrator.asAlarm)
                        if (case.sounds) {
                            assertEquals(label, true, rig.player.asAlarm)
                            // Never past the ring volume.
                            assertTrue(label, rig.player.volume <= alarmShare + 0.001f)
                        }
                    }

                    RingVia.Ringtone -> {
                        assertNull(label, android)
                        assertEquals(label, case.sounds, player)
                        assertEquals(label, case.vibrates, alarmVibration)
                        if (case.sounds) assertEquals(label, false, rig.player.asAlarm)
                        assertTrue(label, rig.player.volume <= 1f)
                    }

                    RingVia.Nothing -> error("Not announced")
                }
                assertEquals(label, emptyList<RingProblem>(), problems)
            }
            // Ending the call ends every route.
            ringer.stop(CallId("live:7"))
            assertNull(label, rig.systemRing.ringing)
            assertNull(label, rig.player.playing)
            assertNull(label, rig.vibrator.current)
            seen++
        }
        assertEquals(RingVia.entries.size * 2 * 3 * RingMode.entries.size * 2, seen)
    }

    @Test
    fun androidRingsThroughTheRingVolumeNotTheNotificationVolume() {
        // The notification must keep the ringtone usage, which Android allows only for the call style.
        // The channels are made with it, once, and never with a sound that would follow another volume.
        assertEquals(SystemRingChannel.Both, SystemRingChannel.of(sound = true, vibrate = true))
        assertEquals(SystemRingChannel.Sound, SystemRingChannel.of(sound = true, vibrate = false))
        assertEquals(SystemRingChannel.Vibrate, SystemRingChannel.of(sound = false, vibrate = true))
        assertNull(SystemRingChannel.of(sound = false, vibrate = false))
        assertEquals(3, SystemRingChannel.entries.map { it.id }.toSet().size)
    }

    @Test
    fun eachCallHasANotificationOfItsOwn() {
        assertNotEquals(systemRingTag(CallId("live:1")), systemRingTag(CallId("live:2")))
        assertEquals(systemRingTag(CallId("live:1")), systemRingTag(CallId("live:1")))
    }

    @Test
    fun aNotificationAndroidDropsIsReportedOnceButOneItTakesIsNot() = runTest {
        val data = repositories()
        val rig = Rig()
        rig.phone.audio = PhoneAudio(doNotDisturb = true, via = RingVia.System)
        val problems = mutableListOf<RingProblem>()
        fun ringer() = AppRinger(
            data.repositories,
            rig.playback,
            rig.contactTones,
            rig.backup,
            this,
            testAppDispatchers(testScheduler),
            onProblem = { _, problem -> problems += problem },
        )
        val call = RingingCall(
            CallId("live:1"),
            mayaNumber,
            suppressedByDoNotDisturb = false,
            emergencyCallback = false,
        )

        val taken = ringer()
        taken.ring(call)
        advanceTimeBy(SYSTEM_RING_CHECK_MILLIS + 1_000)
        assertNotNull(rig.systemRing.ringing)
        assertEquals(emptyList<RingProblem>(), problems)
        taken.stop()

        rig.systemRing.takes = false
        val dropped = ringer()
        dropped.ring(call.copy(id = CallId("live:2")))
        advanceTimeBy(SYSTEM_RING_CHECK_MILLIS - 100)
        // Not before Android has had its time.
        assertEquals(emptyList<RingProblem>(), problems)
        advanceTimeBy(1_000)
        assertEquals(listOf(RingProblem.NoAlert), problems)
        dropped.stop()
    }

    private suspend fun FakeRepositories.maya(sound: PersonSound) = personPrefs.update(maya) { it.copy(sound = sound) }
}
