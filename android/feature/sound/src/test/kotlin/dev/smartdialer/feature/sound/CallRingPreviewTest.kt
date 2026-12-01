@file:OptIn(ExperimentalCoroutinesApi::class)

package dev.smartdialer.feature.sound

import dev.smartdialer.feature.sound.device.PhoneAudio
import dev.smartdialer.feature.sound.device.RingerSwitch
import dev.smartdialer.feature.sound.ring.AppRinger
import dev.smartdialer.feature.sound.ring.CallRingPreview
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.PortraitMedia
import dev.smartdialer.model.PortraitType
import dev.smartdialer.testing.data.FakeRepositories
import dev.smartdialer.testing.platform.testAppDispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Duration

private val videoFile = FileRef("portrait/video")
private const val VIDEO = "file:///portraits/video.mp4"
private const val CONTACT_TONE = "content://contact/tone"

/** Hearing what a person's calls ring with, on request. */
class CallRingPreviewTest {
    private val rig = Rig()

    private fun TestScope.preview(data: FakeRepositories): CallRingPreview {
        val ringer = AppRinger(
            data.repositories,
            rig.playback,
            rig.contactTones,
            rig.backup,
            backgroundScope,
            testAppDispatchers(testScheduler),
            videoSound = { VIDEO },
        )
        return CallRingPreview(ringer, rig.playback, backgroundScope)
    }

    private suspend fun FakeRepositories.videoPortrait() = portraits.save(
        Portrait(
            maya,
            type = PortraitType.Video,
            media = PortraitMedia(videoFile, videoStart = Duration.ofSeconds(4), useVideoSound = true),
        ),
    )

    @Test
    fun nothingIsHeardUntilItIsAskedForAndASecondRequestStopsIt() = runTest {
        rig.contactTones.tones[mayaNumber] = CONTACT_TONE
        val preview = preview(repositories())
        runCurrent()
        assertNull(rig.player.playing)
        assertNull(rig.vibrator.current)

        preview.toggle(maya, mayaNumber)
        runCurrent()

        assertEquals(CONTACT_TONE, rig.player.playing)
        assertEquals(true, rig.player.looping)
        assertEquals(true, preview.state.value.playing)
        assertNotNull(rig.vibrator.current)

        preview.toggle(maya, mayaNumber)
        runCurrent()

        assertNull(rig.player.playing)
        assertNull(rig.vibrator.current)
        assertEquals(false, preview.state.value.playing)
    }

    @Test
    fun aPortraitVideosSoundPlaysFromItsMoment() = runTest {
        val data = repositories()
        data.videoPortrait()
        val preview = preview(data)

        preview.toggle(maya, mayaNumber)
        runCurrent()

        assertEquals(VIDEO, rig.player.playing)
        assertEquals(4_000L, rig.player.startMillis)

        preview.stop()
        assertNull(rig.player.playing)
    }

    @Test
    fun aSilentPhoneHearsNothingAndIsToldWhy() = runTest {
        rig.phone.audio = PhoneAudio(ringer = RingerSwitch.Silent)
        val preview = preview(repositories())

        preview.toggle(maya, mayaNumber)
        runCurrent()

        assertNull(rig.player.playing)
        assertEquals(R.string.sound_preview_silent, preview.state.value.notice)
    }

    @Test
    fun stoppingBeforeTheChoicesAreReadPlaysNothing() = runTest {
        rig.contactTones.hangs = true
        val preview = preview(repositories())

        preview.toggle(maya, mayaNumber)
        preview.stop()
        testScheduler.advanceUntilIdle()
        runCurrent()

        assertEquals(emptyList<String>(), rig.player.started)
    }
}
