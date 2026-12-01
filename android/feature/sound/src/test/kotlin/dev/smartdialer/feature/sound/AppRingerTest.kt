@file:OptIn(ExperimentalCoroutinesApi::class)

package dev.smartdialer.feature.sound

import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.data.SoundRepository
import dev.smartdialer.feature.sound.device.PhoneAudio
import dev.smartdialer.feature.sound.device.RingerSwitch
import dev.smartdialer.feature.sound.model.id
import dev.smartdialer.feature.sound.pattern.toWaveform
import dev.smartdialer.feature.sound.ring.AppRinger
import dev.smartdialer.feature.sound.ring.RingingCall
import dev.smartdialer.model.CallId
import dev.smartdialer.model.PatternId
import dev.smartdialer.model.PersonSound
import dev.smartdialer.model.RingMode
import dev.smartdialer.model.SoundCatalog
import dev.smartdialer.testing.data.FakeRepositories
import dev.smartdialer.testing.data.FakeSoundRepository
import dev.smartdialer.testing.platform.testAppDispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AppRingerTest {
    private val rig = Rig()
    private val call = RingingCall(CallId("1"), number = mayaNumber)
    private val second = RingingCall(CallId("2"))

    private fun TestScope.ringer(data: Repositories) =
        AppRinger(data, rig.playback, this, testAppDispatchers(testScheduler))

    private suspend fun FakeRepositories.maya(sound: PersonSound) = personPrefs.update(maya) { it.copy(sound = sound) }

    @Test
    fun aBuiltInToneRingsAsTheDefaultOverAndOver() = runTest {
        ringer(repositories().repositories).ring(call)
        runCurrent()

        assertEquals(DEFAULT_TONE, rig.player.playing)
        assertEquals(true, rig.player.looping)
        assertNotNull(rig.vibrator.current)
        assertEquals(true, rig.vibrator.repeating)
    }

    @Test
    fun theCallerIsFoundByNumberAndRingsWithTheirChoices() = runTest {
        val data = repositories()
        data.maya(PersonSound(tone = pickedTone.id, pattern = PatternId("sos")))

        ringer(data.repositories).ring(call)
        runCurrent()

        assertEquals(pickedTone.uri, rig.player.playing)
        val chosen = data.sounds.catalog().first().patterns.first { it.id == PatternId("sos") }
        assertEquals(chosen.toWaveform(true), rig.vibrator.current)
    }

    @Test
    fun aSilentPersonMakesNoNoiseAndLeavesTheRingerFree() = runTest {
        val data = repositories()
        data.maya(PersonSound(mode = RingMode.Silent))
        val ringer = ringer(data.repositories)

        ringer.ring(call)
        runCurrent()
        assertNull(rig.player.playing)
        assertNull(rig.vibrator.current)

        ringer.ring(second)
        runCurrent()
        assertNotNull(rig.player.playing)
        ringer.stop()
    }

    @Test
    fun theSilentSwitchIsRespected() = runTest {
        rig.phone.audio = PhoneAudio(ringer = RingerSwitch.Silent)

        ringer(repositories().repositories).ring(call)
        runCurrent()

        assertNull(rig.player.playing)
        assertNull(rig.vibrator.current)
    }

    @Test
    fun doNotDisturbIsAskedAboutTheNumber() = runTest {
        rig.phone.audio = PhoneAudio(doNotDisturb = true)
        val ringer = ringer(repositories().repositories)

        ringer.ring(call)
        runCurrent()
        assertEquals(mayaNumber, rig.phone.asked)
        assertNull(rig.player.playing)

        rig.phone.allows = true
        ringer.stop()
        ringer.ring(call)
        runCurrent()
        assertNotNull(rig.player.playing)
        ringer.stop()
    }

    @Test
    fun aDoNotDisturbAnswerThatNeverComesMeansSilence() = runTest {
        rig.phone.audio = PhoneAudio(doNotDisturb = true)
        rig.phone.allows = null

        ringer(repositories().repositories).ring(call)
        advanceUntilIdle()

        assertNull(rig.player.playing)
        assertNull(rig.vibrator.current)
    }

    @Test
    fun theSuppressedFlagIsBelieved() = runTest {
        val ringer = ringer(repositories().repositories)

        ringer.ring(call.copy(suppressedByDoNotDisturb = true))
        runCurrent()

        assertNull(rig.player.playing)
        assertNull(rig.phone.asked)
    }

    @Test
    fun aFileThatCannotStartBecomesTheDefault() = runTest {
        val data = repositories()
        data.maya(PersonSound(tone = pickedTone.id))
        rig.player.broken += pickedTone.uri

        ringer(data.repositories).ring(call)
        runCurrent()

        assertEquals(DEFAULT_TONE, rig.player.playing)
    }

    @Test
    fun aFileThatFailsLaterBecomesTheDefault() = runTest {
        val data = repositories()
        data.maya(PersonSound(tone = pickedTone.id))
        val ringer = ringer(data.repositories)

        ringer.ring(call)
        runCurrent()
        rig.player.end(failed = true)

        assertEquals(DEFAULT_TONE, rig.player.playing)
        ringer.stop()
    }

    @Test
    fun whenNothingPlaysThePhoneVibratesEvenForRingOnly() = runTest {
        val data = repositories()
        data.maya(PersonSound(mode = RingMode.Ring))
        rig.player.broken += DEFAULT_TONE

        ringer(data.repositories).ring(call)
        runCurrent()

        assertNull(rig.player.playing)
        val everyones = FakeSoundRepository.builtInSounds.patterns.single()
        assertEquals(everyones.toWaveform(strengthControl = true), rig.vibrator.current)
    }

    @Test
    fun dataThatFailsStillRings() = runTest {
        val data = repositories().repositories
        val failing = object : SoundRepository by data.sounds {
            override fun catalog(): Flow<SoundCatalog> = flow { error("No database") }
        }
        val broken = Repositories(
            DataOrigin.Real, data.contacts, data.callLog, data.notes, data.transcripts, data.recordings,
            data.messages, data.personPrefs, data.rules, data.places, data.portraits, failing, data.settings,
        )

        ringer(broken).ring(call)
        runCurrent()

        assertEquals(DEFAULT_TONE, rig.player.playing)
        assertNotNull(rig.vibrator.current)
    }

    @Test
    fun theRingtoneGetsLouder() = runTest {
        val ringer = ringer(repositories().repositories)

        ringer.ring(call)
        runCurrent()
        val first = rig.player.volume
        advanceTimeBy(10_000)

        assertEquals(0.15f, first, 0.001f)
        assertEquals(1f, rig.player.volume, 0.001f)
        ringer.stop()
    }

    @Test
    fun silenceEndsTheNoiseForThisCall() = runTest {
        val ringer = ringer(repositories().repositories)
        ringer.ring(call)
        runCurrent()

        ringer.silence()
        ringer.ring(call)
        ringer.ring(second)
        runCurrent()

        assertNull(rig.player.playing)
        assertNull(rig.vibrator.current)
    }

    @Test
    fun silenceBeforeTheChoicesAreReadKeepsItQuiet() = runTest {
        val ringer = ringer(repositories().repositories)

        ringer.ring(call)
        ringer.silence()
        advanceUntilIdle()

        assertNull(rig.player.playing)
    }

    @Test
    fun aSecondCallDoesNotInterruptAndStoppingItChangesNothing() = runTest {
        val ringer = ringer(repositories().repositories)
        ringer.ring(call)
        runCurrent()

        ringer.ring(second)
        ringer.stop(second.id)
        runCurrent()

        assertEquals(1, rig.player.started.size)
        assertNotNull(rig.player.playing)

        ringer.stop(call.id)
        assertNull(rig.player.playing)
        assertNull(rig.vibrator.current)
    }
}
