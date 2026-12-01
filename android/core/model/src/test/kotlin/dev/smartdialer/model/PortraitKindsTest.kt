package dev.smartdialer.model

import org.junit.Assert.assertEquals
import org.junit.Test

/** What each kind of portrait says about itself. */
class PortraitKindsTest {
    private val person = PersonId("ada")
    private val media = PortraitMedia(FileRef("portrait/one"))

    private fun moving(type: PortraitType) = Portrait(person, type = type, media = media).mayMove

    @Test
    fun onlyAKindWithMovementCanBeStopped() {
        assertEquals(false, moving(PortraitType.Photo))
        assertEquals(true, moving(PortraitType.Gif))
        assertEquals(true, moving(PortraitType.Video))
        assertEquals(false, Portrait(person).mayMove)
        assertEquals(true, Portrait(person, layout = TypeLayout.Flow).mayMove)
        assertEquals(false, Portrait(person, type = PortraitType.Preset).mayMove)
        assertEquals(true, Portrait(person, type = PortraitType.Preset, preset = PresetArt.Aurora).mayMove)
    }

    @Test
    fun onlyAKindWithAFileCanPlayIt() {
        for (type in PortraitType.entries) {
            if (type.playback != Playback.Still) assertEquals(true, type.usesFile)
        }
    }

    @Test
    fun onlyAShownVideoThatWasAskedToBeHeardIsARingtone() {
        val heard = media.copy(useVideoSound = true)
        assertEquals(heard, Portrait(person, type = PortraitType.Video, media = heard).soundVideo)
        assertEquals(null, Portrait(person, type = PortraitType.Video, media = media).soundVideo)
        // A video that is kept but no longer shown is not heard either.
        for (type in PortraitType.entries.filter { it != PortraitType.Video }) {
            assertEquals(null, Portrait(person, type = type, media = heard).soundVideo)
        }
    }

    @Test
    fun theBackgroundsThatMoveAreThoseTheScreensAnimate() {
        assertEquals(listOf(PresetArt.Aurora), PresetArt.entries.filter { it.moves })
    }
}
