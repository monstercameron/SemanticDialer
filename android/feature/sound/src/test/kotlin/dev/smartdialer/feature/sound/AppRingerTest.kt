@file:OptIn(ExperimentalCoroutinesApi::class)

package dev.smartdialer.feature.sound

import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.data.SoundRepository
import dev.smartdialer.feature.sound.device.PhoneAudio
import dev.smartdialer.feature.sound.device.RingerSwitch
import dev.smartdialer.feature.sound.model.id
import dev.smartdialer.feature.sound.pattern.builtInSoundCatalog
import dev.smartdialer.feature.sound.pattern.toWaveform
import dev.smartdialer.feature.sound.ring.AppRinger
import dev.smartdialer.feature.sound.ring.RingProblem
import dev.smartdialer.feature.sound.ring.RingingCall
import dev.smartdialer.model.CallId
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.PatternId
import dev.smartdialer.model.PersonSound
import dev.smartdialer.model.RingMode
import dev.smartdialer.model.SoundCatalog
import dev.smartdialer.model.Tone
import dev.smartdialer.model.ToneId
import dev.smartdialer.testing.data.FakeRepositories
import dev.smartdialer.testing.data.FakeSoundRepository
import dev.smartdialer.testing.platform.testAppDispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Duration

private val songFile = FileRef("audio-1")
private val song = Tone(ToneId("song"), "Song", songFile, startAt = Duration.ofSeconds(30))
private val chime = builtInUri("chime")

class AppRingerTest {
    private val rig = Rig()
    private val call = RingingCall(CallId("1"), number = mayaNumber, emergencyCallback = false)
    private val second = RingingCall(CallId("2"), emergencyCallback = false)
    private val problems = mutableListOf<RingProblem>()
    private val files = mutableMapOf<FileRef, String>()

    private fun TestScope.ringer(data: Repositories) = AppRinger(
        data,
        rig.playback,
        rig.contactTones,
        rig.backup,
        this,
        testAppDispatchers(testScheduler),
        toneFile = { files[it] },
        onProblem = { _, problem -> problems += problem },
    )

    private fun Repositories.with(sounds: SoundRepository) = Repositories(
        DataOrigin.Real, contacts, callLog, notes, transcripts, recordings,
        messages, personPrefs, rules, places, portraits, sounds, settings,
    )

    /** Repositories whose catalog also holds [tone]. */
    private fun Repositories.withTone(tone: Tone) = withTones(listOf(tone))

    private fun Repositories.withTones(tones: List<Tone>): Repositories {
        val before = sounds
        return with(
            object : SoundRepository by before {
                override fun catalog(): Flow<SoundCatalog> = before.catalog().map { it.copy(tones = it.tones + tones) }
            },
        )
    }

    private suspend fun FakeRepositories.maya(sound: PersonSound) = personPrefs.update(maya) { it.copy(sound = sound) }

    @Test
    fun aBuiltInToneRingsWithItsOwnSoundOverAndOver() = runTest {
        ringer(repositories().repositories).ring(call)
        runCurrent()

        assertEquals(chime, rig.player.playing)
        assertEquals(true, rig.player.looping)
        assertNotNull(rig.vibrator.current)
        assertEquals(true, rig.vibrator.repeating)
    }

    @Test
    fun everyBuiltInToneRingsWithItsOwnSound() = runTest {
        val data = repositories()
        val ringer = ringer(data.repositories.withTones(builtInSoundCatalog.tones))

        builtInSoundCatalog.tones.forEach { tone ->
            data.maya(PersonSound(tone = tone.id))
            ringer.ring(call)
            runCurrent()

            assertEquals(builtInUri(tone.id.value), rig.player.playing)
            ringer.stop()
        }
    }

    @Test
    fun aBuiltInToneThatCannotBeMadeBecomesTheDefault() = runTest {
        rig.builtIn.fails = true
        val ringer = ringer(repositories().repositories)

        ringer.ring(call)
        runCurrent()

        assertEquals(DEFAULT_TONE, rig.player.playing)
        ringer.stop()
    }

    @Test
    fun aBuiltInToneThatCannotPlayBecomesTheDefault() = runTest {
        rig.player.broken += chime
        val ringer = ringer(repositories().repositories)

        ringer.ring(call)
        runCurrent()

        assertEquals(DEFAULT_TONE, rig.player.playing)
        ringer.stop()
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
        rig.player.broken += listOf(chime, DEFAULT_TONE)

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

        ringer(data.with(failing)).ring(call)
        runCurrent()

        assertEquals(chime, rig.player.playing)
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
    fun anEmergencyCallbackRingsThroughSilentModeAndARequestForSilence() = runTest {
        val data = repositories()
        data.maya(PersonSound(mode = RingMode.Silent))
        val ringer = ringer(data.repositories)

        listOf(true, null).forEach { emergency ->
            ringer.ring(call.copy(emergencyCallback = emergency, silentRingingRequested = true))
            runCurrent()

            assertEquals(chime, rig.player.playing)
            assertNotNull(rig.vibrator.current)
            ringer.stop()
        }
    }

    @Test
    fun aCallNotSaidToBeOrdinaryRingsThroughSilentMode() = runTest {
        val data = repositories()
        data.maya(PersonSound(mode = RingMode.Silent))
        val ringer = ringer(data.repositories)

        ringer.ring(RingingCall(CallId("1"), number = mayaNumber))
        runCurrent()

        assertNotNull(rig.player.playing)
        ringer.stop()
    }

    @Test
    fun aRequestToRingSilentlyIsHonoured() = runTest {
        ringer(repositories().repositories).ring(call.copy(silentRingingRequested = true))
        runCurrent()

        assertNull(rig.player.playing)
        assertNull(rig.vibrator.current)
        assertEquals(false, rig.backup.ringing)
    }

    @Test
    fun refusedAudioFocusVibratesHandsTheSoundToTheSystemAndSaysSo() = runTest {
        val data = repositories()
        data.maya(PersonSound(mode = RingMode.Ring))
        rig.player.refused = true
        val ringer = ringer(data.repositories)

        ringer.ring(call)
        runCurrent()

        assertEquals(true, rig.backup.ringing)
        assertNull(rig.player.playing)
        assertNotNull(rig.vibrator.current)
        assertEquals(listOf(RingProblem.SoundRefused), problems)

        ringer.stop(call.id)
        assertEquals(false, rig.backup.ringing)
        assertNull(rig.vibrator.current)
    }

    @Test
    fun withNoSystemRingtoneARefusedSoundGoesOnWithVibration() = runTest {
        rig.player.refused = true
        rig.backup.available = false
        val ringer = ringer(repositories().repositories)

        ringer.ring(call)
        runCurrent()

        assertEquals(chime, rig.player.playing)
        assertNotNull(rig.vibrator.current)
        assertEquals(1, rig.vibrator.starts)
        assertEquals(listOf(RingProblem.SoundRefused), problems)
        ringer.stop()
    }

    @Test
    fun silenceEndsTheSystemRingtone() = runTest {
        rig.player.refused = true
        val ringer = ringer(repositories().repositories)
        ringer.ring(call)
        runCurrent()

        ringer.silence()

        assertEquals(false, rig.backup.ringing)
        assertNull(rig.vibrator.current)
    }

    @Test
    fun withoutAVibratorAFailedSoundStillReachesTheSystem() = runTest {
        rig.player.broken += listOf(chime, DEFAULT_TONE)
        rig.vibrator.present = false
        val ringer = ringer(repositories().repositories)

        ringer.ring(call)
        runCurrent()

        assertEquals(true, rig.backup.ringing)
        assertEquals(listOf(RingProblem.SoundFailed), problems)
        ringer.stop()
    }

    @Test
    fun whenNothingAtAllCanAlertItIsReported() = runTest {
        rig.player.broken += listOf(chime, DEFAULT_TONE)
        rig.vibrator.present = false
        rig.backup.available = false

        ringer(repositories().repositories).ring(call)
        runCurrent()

        assertEquals(listOf(RingProblem.SoundFailed, RingProblem.NoAlert), problems)
    }

    @Test
    fun phoneSettingsThatCannotBeReadStillRing() = runTest {
        rig.phone.fails = true

        val ringer = ringer(repositories().repositories)
        ringer.ring(call)
        runCurrent()

        assertEquals(chime, rig.player.playing)
        ringer.stop()
    }

    @Test
    fun theContactsRingtoneRingsWhenTheAppHasNoChoiceForThem() = runTest {
        rig.contactTones.tones[mayaNumber] = phoneTone.uri
        val ringer = ringer(repositories().repositories)

        ringer.ring(call)
        runCurrent()

        assertEquals(phoneTone.uri, rig.player.playing)
        ringer.stop()
    }

    @Test
    fun theAppsChoiceForAPersonComesBeforeTheContactsRingtone() = runTest {
        val data = repositories()
        data.maya(PersonSound(tone = pickedTone.id))
        rig.contactTones.tones[mayaNumber] = phoneTone.uri
        val ringer = ringer(data.repositories)

        ringer.ring(call)
        runCurrent()

        assertEquals(pickedTone.uri, rig.player.playing)
        ringer.stop()
    }

    @Test
    fun aContactsRingtoneThatCannotPlayBecomesTheDefault() = runTest {
        rig.contactTones.tones[mayaNumber] = phoneTone.uri
        rig.player.broken += phoneTone.uri
        val ringer = ringer(repositories().repositories)

        ringer.ring(call)
        runCurrent()

        assertEquals(DEFAULT_TONE, rig.player.playing)
        ringer.stop()
    }

    @Test
    fun contactsThatFailStillRing() = runTest {
        rig.contactTones.fails = true
        val ringer = ringer(repositories().repositories)

        ringer.ring(call)
        runCurrent()

        assertEquals(chime, rig.player.playing)
        ringer.stop()
    }

    @Test
    fun contactsThatNeverAnswerStillRing() = runTest {
        rig.contactTones.hangs = true
        val ringer = ringer(repositories().repositories)

        ringer.ring(call)
        advanceTimeBy(1_100)

        assertEquals(chime, rig.player.playing)
        ringer.stop()
    }

    @Test
    fun aToneStartsAtItsStartTime() = runTest {
        files[songFile] = pickedTone.uri
        val data = repositories()
        data.maya(PersonSound(tone = song.id))
        val ringer = ringer(data.repositories.withTone(song))

        ringer.ring(call)
        runCurrent()

        assertEquals(pickedTone.uri, rig.player.playing)
        assertEquals(30_000L, rig.player.startMillis)
        ringer.stop()
    }

    @Test
    fun theDefaultStandingInForAToneStartsAtItsBeginning() = runTest {
        files[songFile] = pickedTone.uri
        rig.player.broken += pickedTone.uri
        val data = repositories()
        data.maya(PersonSound(tone = song.id))
        val ringer = ringer(data.repositories.withTone(song))

        ringer.ring(call)
        runCurrent()

        assertEquals(DEFAULT_TONE, rig.player.playing)
        assertEquals(0L, rig.player.startMillis)
        ringer.stop()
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
