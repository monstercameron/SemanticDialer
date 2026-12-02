@file:OptIn(ExperimentalCoroutinesApi::class)

package dev.smartdialer.feature.sound

import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.PortraitRepository
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.data.SoundRepository
import dev.smartdialer.feature.sound.device.CallSignal
import dev.smartdialer.feature.sound.device.PhoneAudio
import dev.smartdialer.feature.sound.device.RingVia
import dev.smartdialer.feature.sound.device.RingerSwitch
import dev.smartdialer.feature.sound.model.id
import dev.smartdialer.feature.sound.pattern.builtInSoundCatalog
import dev.smartdialer.feature.sound.pattern.toWaveform
import dev.smartdialer.feature.sound.ring.AppRinger
import dev.smartdialer.feature.sound.ring.RingProblem
import dev.smartdialer.feature.sound.ring.RingingCall
import dev.smartdialer.feature.sound.ring.START_CHECK_MILLIS
import dev.smartdialer.feature.sound.ring.START_RECHECK_MILLIS
import dev.smartdialer.feature.sound.ring.SYSTEM_RING_CHECK_MILLIS
import dev.smartdialer.feature.sound.ring.UNKNOWN_ALARM_SHARE
import dev.smartdialer.model.CallId
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.PatternId
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonSound
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.PortraitMedia
import dev.smartdialer.model.PortraitType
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
private val videoFile = FileRef("portrait/video")
private const val VIDEO = "file:///portraits/video.mp4"

class AppRingerTest {
    private val rig = Rig()
    private val call = RingingCall(CallId("1"), number = mayaNumber, emergencyCallback = false)
    private val second = RingingCall(CallId("2"), emergencyCallback = false)
    private val problems = mutableListOf<RingProblem>()
    private val files = mutableMapOf<FileRef, String>()
    private var localAlert: Pair<Boolean, Boolean>? = null

    /** The portrait videos that can be heard, by file. */
    private val videos = mutableMapOf<FileRef, String>()

    private fun TestScope.ringer(data: Repositories) = AppRinger(
        data,
        rig.playback,
        rig.contactTones,
        rig.backup,
        this,
        testAppDispatchers(testScheduler),
        toneFile = { files[it] },
        onProblem = { _, problem -> problems += problem },
        videoSound = { videos[it] },
        callSignal = object : CallSignal {
            override fun start(sound: Boolean, vibrate: Boolean) {
                localAlert = sound to vibrate
            }

            override fun stop() {
                localAlert = null
            }
        },
    )

    private suspend fun FakeRepositories.videoPortrait(
        person: PersonId = maya,
        sound: Boolean = true,
        type: PortraitType = PortraitType.Video,
    ) = portraits.save(
        Portrait(
            person,
            type = type,
            media = PortraitMedia(videoFile, videoStart = Duration.ofSeconds(4), useVideoSound = sound),
        ),
    )

    @Test
    fun aVideosSoundRingsInsteadOfEveryOtherRingtone() = runTest {
        videos[videoFile] = VIDEO
        rig.contactTones.tones[mayaNumber] = "content://contact/tone"
        val data = repositories()
        data.maya(PersonSound(tone = pickedTone.id, pattern = PatternId("sos")))
        data.videoPortrait()

        ringer(data.repositories).ring(call)
        runCurrent()

        assertEquals(VIDEO, rig.player.playing)
        assertEquals(4_000L, rig.player.startMillis)
        assertEquals(false, rig.player.asAlarm)
        // The vibration is still the person's own.
        val chosen = data.sounds.catalog().first().patterns.first { it.id == PatternId("sos") }
        assertEquals(chosen.toWaveform(true), rig.vibrator.current)
    }

    @Test
    fun aPortraitSavedForTheNumberRingsWithItsVideo() = runTest {
        videos[videoFile] = VIDEO
        val data = repositories()
        data.videoPortrait(PersonId.ofNumber(mayaNumber))

        ringer(data.repositories).ring(call)
        runCurrent()

        assertEquals(VIDEO, rig.player.playing)
    }

    @Test
    fun theRingtoneStaysWhereTheVideosSoundIsNotWanted() = runTest {
        videos[videoFile] = VIDEO
        val data = repositories()
        val ringer = ringer(data.repositories)

        for ((sound, type) in listOf(false to PortraitType.Video, true to PortraitType.Typography)) {
            data.videoPortrait(sound = sound, type = type)
            ringer.ring(call)
            runCurrent()

            assertEquals(chime, rig.player.playing)
            ringer.stop()
        }
    }

    @Test
    fun aVideoThatCannotBeHeardLeavesTheChosenRingtone() = runTest {
        val data = repositories()
        data.maya(PersonSound(tone = pickedTone.id))
        data.videoPortrait()

        ringer(data.repositories).ring(call)
        runCurrent()

        assertEquals(pickedTone.uri, rig.player.playing)
    }

    @Test
    fun aVideoThatCannotPlayBecomesTheSystemRingtone() = runTest {
        videos[videoFile] = VIDEO
        rig.player.broken += VIDEO
        val data = repositories()
        data.videoPortrait()

        ringer(data.repositories).ring(call)
        runCurrent()

        assertEquals(true, rig.backup.ringing)
        assertNull(rig.player.playing)
    }

    @Test
    fun portraitsThatCannotBeReadLeaveTheChosenRingtone() = runTest {
        videos[videoFile] = VIDEO
        val data = repositories().repositories
        val broken = object : PortraitRepository by data.portraits {
            override fun saved(): Flow<Map<PersonId, Portrait>> = flow { error("unreadable") }
        }
        val unreadable = Repositories(
            DataOrigin.Real, data.contacts, data.callLog, data.notes, data.transcripts, data.recordings,
            data.messages, data.personPrefs, data.rules, data.places, broken, data.sounds, data.settings,
        )

        ringer(unreadable).ring(call)
        runCurrent()

        assertEquals(chime, rig.player.playing)
    }

    @Test
    fun aVideosSoundFollowsTheSameQuietRules() = runTest {
        videos[videoFile] = VIDEO
        val data = repositories()
        data.videoPortrait()
        val ringer = ringer(data.repositories)
        val quiet = listOf(
            PhoneAudio(ringer = RingerSwitch.Silent),
            PhoneAudio(ringer = RingerSwitch.Vibrate),
            PhoneAudio(doNotDisturb = true, via = RingVia.Nothing),
        )

        quiet.forEach { phone ->
            rig.phone.audio = phone
            ringer.ring(call.copy(suppressedByDoNotDisturb = false))
            runCurrent()

            assertEquals(emptyList<String>(), rig.player.started)
            ringer.stop()
        }
        // Do Not Disturb keeps the caller out.
        rig.phone.audio = priority(RingVia.Ringtone)
        ringer.ring(call.copy(suppressedByDoNotDisturb = true))
        runCurrent()
        assertEquals(emptyList<String>(), rig.player.started)
        ringer.stop()

        data.maya(PersonSound(mode = RingMode.Silent))
        rig.phone.audio = PhoneAudio()
        ringer.ring(call)
        runCurrent()
        assertEquals(emptyList<String>(), rig.player.started)
        ringer.stop()

        // A callback after an emergency rings in place of Silent, as with any ringtone.
        ringer.ring(call.copy(emergencyCallback = true))
        runCurrent()
        assertEquals(VIDEO, rig.player.playing)
        ringer.stop()
    }

    private fun priority(via: RingVia) = PhoneAudio(doNotDisturb = true, via = via)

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
    fun aBuiltInToneThatCannotPlayBecomesTheSystemRingtone() = runTest {
        rig.player.broken += chime
        val ringer = ringer(repositories().repositories)

        ringer.ring(call)
        runCurrent()

        assertEquals(true, rig.backup.ringing)
        assertNull(rig.player.playing)
        ringer.stop()
        assertEquals(false, rig.backup.ringing)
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
    fun ringThroughSilentIsOffUnlessAPersonOptsIn() = runTest {
        val data = repositories()
        data.maya(PersonSound(mode = RingMode.Both))
        val ringer = ringer(data.repositories)

        rig.phone.audio = PhoneAudio(ringer = RingerSwitch.Silent, ringVolumeZero = true)
        ringer.ring(call)
        runCurrent()
        assertNull(rig.player.playing)
        assertNull(rig.vibrator.current)

        rig.phone.audio = PhoneAudio(ringer = RingerSwitch.Vibrate, ringVolumeZero = true)
        ringer.ring(call)
        runCurrent()
        assertNull(rig.player.playing)
        assertNotNull(rig.vibrator.current)
        assertEquals(false, rig.vibrator.asAlarm)
        ringer.stop()
    }

    @Test
    fun someoneOptedInRingsOnASilentPhoneAndOnVibrate() = runTest {
        val data = repositories()
        data.maya(PersonSound(ringThroughSilent = true))
        val ringer = ringer(data.repositories)

        listOf(RingerSwitch.Silent, RingerSwitch.Vibrate).forEach { switch ->
            rig.phone.audio = PhoneAudio(ringer = switch, ringVolumeZero = true)
            ringer.ring(call)
            runCurrent()

            assertEquals(chime, rig.player.playing)
            assertEquals(true, rig.player.asAlarm)
            assertNotNull(rig.vibrator.current)
            assertEquals(true, rig.vibrator.asAlarm)

            ringer.stop(call.id)
            assertNull(rig.player.playing)
            assertNull(rig.vibrator.current)
        }
    }

    @Test
    fun someoneOptedInRingsAsUsualOnAPhoneThatRings() = runTest {
        val data = repositories()
        data.maya(PersonSound(ringThroughSilent = true))
        val ringer = ringer(data.repositories)

        ringer.ring(call)
        runCurrent()

        assertNotNull(rig.player.playing)
        assertEquals(false, rig.player.asAlarm)
        assertEquals(false, rig.vibrator.asAlarm)
        ringer.stop()
    }

    @Test
    fun doNotDisturbStopsSomeoneOptedIn() = runTest {
        val data = repositories()
        data.maya(PersonSound(ringThroughSilent = true))
        val ringer = ringer(data.repositories)
        rig.phone.audio = PhoneAudio(ringer = RingerSwitch.Silent, doNotDisturb = true, via = RingVia.Alarm)

        // Not let through, whether the ringer asks or Android has already said so.
        ringer.ring(call)
        runCurrent()
        ringer.stop()
        ringer.ring(call.copy(suppressedByDoNotDisturb = true))
        runCurrent()
        ringer.stop()
        rig.phone.allows = null
        ringer.ring(call)
        advanceUntilIdle()

        assertEquals(emptyList<String>(), rig.player.started)
        assertEquals(0, rig.vibrator.starts)
        ringer.stop()

        // A caller Do Not Disturb lets through still rings through the silent switch.
        rig.phone.allows = true
        ringer.ring(call)
        runCurrent()

        assertEquals(chime, rig.player.playing)
        assertEquals(true, rig.player.asAlarm)
        ringer.stop()
    }

    @Test
    fun aCallerLetThroughRingsAsAnAlarmNoLouderThanTheRingVolume() = runTest {
        rig.phone.audio = priority(RingVia.Alarm)
        rig.phone.alarmShare = 0.4f
        val ringer = ringer(repositories().repositories)

        ringer.ring(call.copy(suppressedByDoNotDisturb = false))
        runCurrent()

        assertEquals(true, rig.player.asAlarm)
        assertEquals(true, rig.vibrator.asAlarm)
        assertEquals(0.15f * 0.4f, rig.player.volume, 0.001f)
        advanceTimeBy(10_000)
        assertEquals(0.4f, rig.player.volume, 0.001f)
        assertNull(rig.systemRing.ringing)
        ringer.stop()
        assertNull(rig.player.playing)
        assertNull(rig.vibrator.current)
    }

    @Test
    fun volumesThatCannotBeComparedMakeTheAlarmQuiet() = runTest {
        rig.phone.audio = priority(RingVia.Alarm)
        rig.phone.alarmShare = null
        val ringer = ringer(repositories().repositories)

        ringer.ring(call.copy(suppressedByDoNotDisturb = false))
        advanceTimeBy(10_000)

        assertEquals(UNKNOWN_ALARM_SHARE, rig.player.volume, 0.001f)
        ringer.stop()
    }

    @Test
    fun theSystemRingtoneStandingInUnderDoNotDisturbIsHeldDownToo() = runTest {
        rig.phone.audio = priority(RingVia.Alarm)
        rig.phone.alarmShare = 0.4f
        rig.player.broken += chime
        val ringer = ringer(repositories().repositories)

        ringer.ring(call.copy(suppressedByDoNotDisturb = false))
        runCurrent()

        assertEquals(true, rig.backup.ringing)
        assertEquals(true, rig.backup.asAlarm)
        assertEquals(0.4f, rig.backup.volume, 0.001f)
        ringer.stop()
    }

    @Test
    fun ringingThroughSilentUnderDoNotDisturbKeepsTheAlarmVolume() = runTest {
        val data = repositories()
        data.maya(PersonSound(ringThroughSilent = true))
        rig.phone.audio = priority(RingVia.Alarm).copy(ringer = RingerSwitch.Silent)
        rig.phone.alarmShare = 0.4f
        val ringer = ringer(data.repositories)

        ringer.ring(call.copy(suppressedByDoNotDisturb = false))
        advanceTimeBy(10_000)

        assertEquals(true, rig.player.asAlarm)
        assertEquals(1f, rig.player.volume, 0.001f)
        ringer.stop()
    }

    @Test
    fun whereNoAlarmGetsThroughAndroidIsAskedToRingAsThePersonChose() = runTest {
        val data = repositories()
        data.maya(PersonSound(mode = RingMode.Ring))
        rig.phone.audio = priority(RingVia.System)
        val ringer = ringer(data.repositories)

        ringer.ring(call.copy(suppressedByDoNotDisturb = false))
        advanceTimeBy(60_000)

        assertEquals(FakeSystemRing.Asked(mayaNumber, sound = true, vibrate = false), rig.systemRing.ringing)
        assertEquals(emptyList<String>(), rig.player.started)
        assertEquals(0, rig.vibrator.starts)
        assertEquals(false, rig.backup.ringing)
        assertEquals(emptyList<RingProblem>(), problems)
        ringer.stop(call.id)
        assertNull(rig.systemRing.ringing)
    }

    @Test
    fun silenceEndsAndroidsRinging() = runTest {
        rig.phone.audio = priority(RingVia.System)
        val ringer = ringer(repositories().repositories)
        ringer.ring(call.copy(suppressedByDoNotDisturb = false))
        runCurrent()

        ringer.silence()

        assertNull(rig.systemRing.ringing)
    }

    @Test
    fun aRefusedNotificationStartsTheLocalSoundAndVibrationAndWarns() = runTest {
        rig.phone.audio = priority(RingVia.System)
        rig.systemRing.available = false
        val ringer = ringer(repositories().repositories)

        ringer.ring(call.copy(suppressedByDoNotDisturb = false))
        runCurrent()

        assertEquals(true to true, localAlert)
        assertEquals(listOf(RingProblem.RingingNotificationUnavailable), problems)
        ringer.stop(call.id)
        assertNull(localAlert)
    }

    @Test
    fun aNotificationAndroidSilentlyDropsAlsoUsesTheFallback() = runTest {
        rig.phone.audio = priority(RingVia.System)
        rig.systemRing.takes = false
        val ringer = ringer(repositories().repositories)
        ringer.ring(call.copy(suppressedByDoNotDisturb = false))
        runCurrent()
        assertNull(localAlert)

        advanceTimeBy(SYSTEM_RING_CHECK_MILLIS + 1)
        assertNull(rig.systemRing.ringing)
        assertEquals(true to true, localAlert)
        assertEquals(listOf(RingProblem.RingingNotificationUnavailable), problems)

        ringer.silence()
        assertNull(localAlert)
    }

    @Test
    fun aBlockedCallerAsksNothingOfAndroid() = runTest {
        rig.phone.audio = priority(RingVia.System)
        rig.systemRing.available = false
        val ringer = ringer(repositories().repositories)

        ringer.ring(call.copy(suppressedByDoNotDisturb = true))
        runCurrent()
        rig.phone.audio = priority(RingVia.Nothing)
        ringer.ring(call.copy(suppressedByDoNotDisturb = false))
        runCurrent()

        assertNull(rig.systemRing.ringing)
        assertEquals(emptyList<String>(), rig.player.started)
        assertEquals(0, rig.vibrator.starts)
        assertNull(localAlert)
        assertEquals(emptyList<RingProblem>(), problems)
    }

    @Test
    fun theSystemRingtoneAlsoPlaysThroughSilentWhenTheChosenSoundCannot() = runTest {
        val data = repositories()
        data.maya(PersonSound(tone = pickedTone.id, ringThroughSilent = true))
        rig.player.broken += pickedTone.uri
        rig.phone.audio = PhoneAudio(ringer = RingerSwitch.Silent)
        val ringer = ringer(data.repositories)

        ringer.ring(call)
        runCurrent()

        assertEquals(true, rig.backup.ringing)
        assertEquals(true, rig.backup.asAlarm)
        ringer.stop()
    }

    @Test
    fun withNoSoundAtAllSomeoneOptedInStillVibratesThroughSilent() = runTest {
        val data = repositories()
        data.maya(PersonSound(mode = RingMode.Ring, ringThroughSilent = true))
        rig.player.broken += chime
        rig.backup.available = false
        rig.phone.audio = PhoneAudio(ringer = RingerSwitch.Silent)
        val ringer = ringer(data.repositories)

        ringer.ring(call)
        runCurrent()

        assertEquals(true, rig.vibrator.asAlarm)
        assertEquals(listOf(RingProblem.SoundFailed), problems)
        ringer.stop()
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
    fun aFileThatCannotStartBecomesTheSystemRingtone() = runTest {
        val data = repositories()
        data.maya(PersonSound(tone = pickedTone.id))
        rig.player.broken += pickedTone.uri
        val ringer = ringer(data.repositories)

        ringer.ring(call)
        runCurrent()

        assertEquals(true, rig.backup.ringing)
        ringer.stop()
    }

    @Test
    fun aFileThatFailsLaterBecomesTheSystemRingtone() = runTest {
        val data = repositories()
        data.maya(PersonSound(tone = pickedTone.id))
        val ringer = ringer(data.repositories)

        ringer.ring(call)
        runCurrent()
        rig.player.end(failed = true)

        assertEquals(true, rig.backup.ringing)
        assertNull(rig.player.playing)
        ringer.stop()
    }

    @Test
    fun whenNothingPlaysThePhoneVibratesEvenForRingOnly() = runTest {
        val data = repositories()
        data.maya(PersonSound(mode = RingMode.Ring))
        rig.player.broken += chime
        rig.backup.available = false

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
    fun aRingOnlyPersonHearsTheirSoundAndFeelsNoVibration() = runTest {
        val data = repositories()
        data.maya(PersonSound(mode = RingMode.Ring, tone = pickedTone.id))
        val ringer = ringer(data.repositories)

        ringer.ring(call)
        advanceTimeBy(60_000)

        assertEquals(pickedTone.uri, rig.player.playing)
        assertEquals(0, rig.vibrator.starts)
        assertEquals(false, rig.backup.ringing)
        assertEquals(emptyList<RingProblem>(), problems)
        ringer.stop()
    }

    @Test
    fun everyCallInARowRingsWithTheChosenSound() = runTest {
        val data = repositories()
        data.maya(PersonSound(tone = pickedTone.id))
        val ringer = ringer(data.repositories)

        repeat(4) { index ->
            val next = call.copy(id = CallId("series-$index"))
            ringer.ring(next)
            advanceTimeBy(7_000)

            assertEquals(pickedTone.uri, rig.player.playing)
            ringer.stop(next.id)
            advanceTimeBy(7_000)
            assertNull(rig.player.playing)
        }
        assertEquals(List(4) { pickedTone.uri }, rig.player.started)
        assertEquals(false, rig.backup.ringing)
    }

    @Test
    fun silenceEndsTheSystemRingtone() = runTest {
        rig.player.broken += chime
        val ringer = ringer(repositories().repositories)
        ringer.ring(call)
        runCurrent()

        ringer.silence()
        advanceUntilIdle()

        assertEquals(false, rig.backup.ringing)
        assertNull(rig.vibrator.current)
        assertEquals(emptyList<RingProblem>(), problems)
    }

    @Test
    fun aSoundThatStartsButIsNeverHeardBecomesTheSystemRingtone() = runTest {
        val data = repositories()
        data.maya(PersonSound(mode = RingMode.Ring, tone = pickedTone.id))
        rig.player.stalls += pickedTone.uri
        val ringer = ringer(data.repositories)

        ringer.ring(call)
        advanceTimeBy(START_CHECK_MILLIS)
        assertEquals(false, rig.backup.ringing)
        advanceTimeBy(START_RECHECK_MILLIS + 1)

        assertEquals(true, rig.backup.ringing)
        assertNull(rig.player.playing)
        // Ring only stays ring only while there is a sound to be had.
        advanceTimeBy(60_000)
        assertEquals(0, rig.vibrator.starts)
        assertEquals(emptyList<RingProblem>(), problems)
        ringer.stop()
    }

    @Test
    fun whenTheSystemRingtoneIsNotHeardEitherThePhoneVibrates() = runTest {
        val data = repositories()
        data.maya(PersonSound(mode = RingMode.Ring))
        rig.player.stalls += chime
        rig.backup.mute = true
        val ringer = ringer(data.repositories)

        ringer.ring(call)
        advanceTimeBy(2 * (START_CHECK_MILLIS + START_RECHECK_MILLIS) + 1)

        assertEquals(false, rig.backup.ringing)
        assertNotNull(rig.vibrator.current)
        assertEquals(listOf(RingProblem.SoundFailed), problems)
        ringer.stop()
        assertNull(rig.vibrator.current)
    }

    @Test
    fun aCallAnsweredWhileTheSoundIsStillStartingStaysQuiet() = runTest {
        rig.player.stalls += chime
        val ringer = ringer(repositories().repositories)
        ringer.ring(call)
        advanceTimeBy(500)

        ringer.stop(call.id)
        advanceUntilIdle()

        assertNull(rig.player.playing)
        assertNull(rig.vibrator.current)
        assertEquals(false, rig.backup.ringing)
        assertEquals(emptyList<RingProblem>(), problems)
    }

    @Test
    fun withoutAVibratorAFailedSoundStillReachesTheSystem() = runTest {
        rig.player.broken += chime
        rig.vibrator.present = false
        val ringer = ringer(repositories().repositories)

        ringer.ring(call)
        advanceTimeBy(60_000)

        assertEquals(true, rig.backup.ringing)
        assertEquals(emptyList<RingProblem>(), problems)
        ringer.stop()
    }

    @Test
    fun whenNothingAtAllCanAlertItIsReported() = runTest {
        rig.player.broken += chime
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
    fun aContactsRingtoneThatCannotPlayBecomesTheSystemRingtone() = runTest {
        rig.contactTones.tones[mayaNumber] = phoneTone.uri
        rig.player.broken += phoneTone.uri
        val ringer = ringer(repositories().repositories)

        ringer.ring(call)
        runCurrent()

        assertEquals(true, rig.backup.ringing)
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
        // The tone's file is gone, so it has no address.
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
