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
    fun theBackgroundsThatMoveAreThoseTheScreensAnimate() {
        assertEquals(listOf(PresetArt.Aurora), PresetArt.entries.filter { it.moves })
    }
}
