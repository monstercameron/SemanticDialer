@file:OptIn(ExperimentalCoroutinesApi::class)

package dev.smartdialer.feature.sound

import dev.smartdialer.feature.sound.device.PhoneAudio
import dev.smartdialer.feature.sound.device.RingerSwitch
import dev.smartdialer.feature.sound.model.PreviewController
import dev.smartdialer.feature.sound.model.PreviewNotice
import dev.smartdialer.feature.sound.model.PreviewRequest
import dev.smartdialer.feature.sound.model.PreviewState
import dev.smartdialer.feature.sound.model.ToneRequest
import dev.smartdialer.feature.sound.pattern.fallbackPattern
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PreviewControllerTest {
    private val rig = Rig()
    private val melody = PreviewRequest("m", pattern = fallbackPattern)
    private val tone = PreviewRequest("t", tone = ToneRequest("content://a"))

    private fun TestScope.controller() = PreviewController(rig.playback, backgroundScope)

    @Test
    fun aMelodyVibratesAndShowsItsSteps() = runTest {
        val preview = controller()

        preview.toggle(melody)
        runCurrent()
        assertEquals("m", preview.state.value.key)
        assertEquals(0, preview.state.value.step)
        assertEquals(true, rig.vibrator.repeating)

        advanceTimeBy(fallbackPattern.step.toMillis() + 1)
        assertEquals(1, preview.state.value.step)

        preview.toggle(melody)
        assertEquals(PreviewState(), preview.state.value)
        assertNull(rig.vibrator.current)
    }

    @Test
    fun oneThingPlaysAtATime() = runTest {
        val preview = controller()

        preview.toggle(melody)
        preview.toggle(tone)
        runCurrent()

        assertEquals("t", preview.state.value.key)
        assertNull(rig.vibrator.current)
        assertEquals(-1, preview.state.value.step)
    }

    @Test
    fun aSilentPhoneOnlyShowsTheSteps() = runTest {
        rig.phone.audio = PhoneAudio(ringer = RingerSwitch.Silent)
        val preview = controller()

        preview.toggle(melody)
        runCurrent()

        assertEquals("m", preview.state.value.key)
        assertEquals(PreviewNotice.PhoneSilent, preview.state.value.notice)
        assertNull(rig.vibrator.current)
        preview.stop()
    }

    @Test
    fun doNotDisturbBlocksSound() = runTest {
        rig.phone.audio = PhoneAudio(doNotDisturb = true)
        val preview = controller()

        preview.toggle(tone)

        assertNull(preview.state.value.key)
        assertEquals(PreviewNotice.DoNotDisturb, preview.state.value.noticeFor("t"))
        assertNull(rig.player.playing)
    }

    @Test
    fun onVibrateNoSoundPlaysButMelodiesVibrate() = runTest {
        rig.phone.audio = PhoneAudio(ringer = RingerSwitch.Vibrate)
        val preview = controller()

        preview.toggle(tone)
        assertEquals(PreviewNotice.VibrateOnly, preview.state.value.notice)
        assertNull(rig.player.playing)

        preview.toggle(melody)
        runCurrent()
        assertNotNull(rig.vibrator.current)
        preview.stop()
    }

    @Test
    fun aToneWithoutAudioSaysSo() = runTest {
        val preview = controller()

        preview.toggle(PreviewRequest("t", tone = ToneRequest(null)))

        assertNull(preview.state.value.key)
        assertEquals(PreviewNotice.NoToneAudio, preview.state.value.noticeFor("t"))
    }

    @Test
    fun aToneStopsWhenItEndsOrFails() = runTest {
        val preview = controller()

        preview.toggle(tone)
        rig.player.end()
        assertEquals(PreviewState(noticeKey = "t"), preview.state.value)

        preview.toggle(tone)
        rig.player.end(failed = true)
        assertNull(preview.state.value.key)
        assertEquals(PreviewNotice.ToneFailed, preview.state.value.noticeFor("t"))

        rig.player.broken += "content://a"
        preview.toggle(tone)
        assertEquals(PreviewNotice.ToneFailed, preview.state.value.noticeFor("t"))
    }

    @Test
    fun aMissingVibratorAndAnEmptyMelodyAreExplained() = runTest {
        rig.vibrator.present = false
        val preview = controller()
        preview.toggle(melody)
        assertEquals(PreviewNotice.NoVibrator, preview.state.value.notice)

        preview.stop()
        preview.toggle(PreviewRequest("e", pattern = fallbackPattern.copy(steps = listOf(0, 0))))
        assertNull(preview.state.value.key)
        assertEquals(PreviewNotice.Empty, preview.state.value.noticeFor("e"))
    }

    @Test
    fun replacingRestartsOnlyWhatIsPlaying() = runTest {
        val preview = controller()
        preview.replace(melody)
        assertEquals(0, rig.vibrator.starts)

        preview.toggle(melody)
        preview.replace(melody.copy(pattern = fallbackPattern.copy(steps = listOf(1, 0))))

        assertEquals(2, rig.vibrator.starts)
        preview.stop()
    }

    @Test
    fun aQuietStartRises() = runTest {
        val preview = controller()

        preview.toggle(tone.copy(startQuiet = true))
        val first = rig.player.volume
        advanceTimeBy(10_000)
        runCurrent()

        assertEquals(0.15f, first, 0.001f)
        assertEquals(1f, rig.player.volume, 0.001f)
        preview.stop()
    }
}
