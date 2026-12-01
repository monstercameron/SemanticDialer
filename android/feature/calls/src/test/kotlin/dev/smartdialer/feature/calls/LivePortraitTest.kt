package dev.smartdialer.feature.calls

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import dev.smartdialer.designsystem.ColorSource
import dev.smartdialer.designsystem.SeedColor
import dev.smartdialer.designsystem.ThemeMode
import dev.smartdialer.designsystem.ThemeSettings
import dev.smartdialer.feature.calls.ui.PortraitScrim
import dev.smartdialer.feature.calls.ui.portraitTheme
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.Portrait
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which portrait the real call screens show, in which colors, and whether text stays readable. */
class LivePortraitTest {
    private val portrait = Portrait(PersonId("ada"))

    private fun caller(shown: Portrait = portrait) = LiveCaller(picture = CallerPicture(shown, "Ada"))

    @Test
    fun aRingingCallerWithAPortraitFillsTheScreenWhateverTheBannerChoice() {
        for (fullScreen in listOf(true, false)) {
            val extras = liveExtras(caller(portrait.copy(fullScreen = fullScreen)), ringing = true, covered = false)
            assertEquals("Ada", extras.incoming.artwork?.name)
            assertNull(extras.picture)
        }
    }

    @Test
    fun aPortraitStaysBehindTheCallOnlyWhereAsked() {
        val kept = caller()
        assertSame(kept.picture, fillingPicture(kept, ringing = false))
        assertSame(kept.picture, liveExtras(kept, ringing = false, covered = false).picture)
        assertNull(liveExtras(kept, ringing = false, covered = false).incoming.artwork)

        val gone = caller(portrait.copy(keepDuringCall = false))
        assertNull(fillingPicture(gone, ringing = false))
        assertNull(liveExtras(gone, ringing = false, covered = false).picture)
        assertSame(gone.picture, fillingPicture(gone, ringing = true))
    }

    @Test
    fun withoutAPortraitTheOrdinaryScreenIsShown() {
        for (caller in listOf(null, LiveCaller())) {
            val extras = liveExtras(caller, ringing = true, covered = false)
            assertNull(extras.picture)
            assertNull(extras.incoming.artwork)
        }
    }

    @Test
    fun callColorsFollowThePortraitWhereAskedAndAreAlwaysDark() {
        val own = ThemeSettings(mode = ThemeMode.Light, source = ColorSource.Wallpaper)
        val matched = portraitTheme(own, portrait.copy(seedColor = SeedColor.Violet.argb))
        assertEquals(ThemeMode.Dark, matched.mode)
        assertEquals(ColorSource.Seed, matched.source)
        assertEquals(SeedColor.Violet, matched.seed)
        assertEquals(SeedColor.Violet, matched.secondSeed)

        val dark = own.copy(mode = ThemeMode.Dark)
        assertEquals(dark, portraitTheme(own, portrait.copy(matchColors = false, seedColor = SeedColor.Rose.argb)))
        assertEquals(dark, portraitTheme(own, portrait.copy(seedColor = 0xFF010203)))
    }

    private fun contrast(text: Color, ground: Color): Float {
        val (low, high) = listOf(text.luminance(), ground.luminance()).sorted()
        return (high + 0.05f) / (low + 0.05f)
    }

    /** What lies under text: the veil over the brightest picture there can be. */
    private fun overWhite(veil: Color, share: Float) = veil.copy(alpha = share).compositeOver(Color.White)

    private val scheme: ColorScheme = darkColorScheme()

    @Test
    fun textBehindACallStaysReadableOverAWhitePicture() {
        for (letters in listOf(true, false)) {
            val ground = overWhite(scheme.surfaceContainer, PortraitScrim.backdrop(letters))
            for (text in listOf(scheme.onSurface, scheme.onSurfaceVariant, scheme.primary)) {
                assertTrue("$letters ${contrast(text, ground)}", contrast(text, ground) >= 4.5f)
            }
        }
    }

    @Test
    fun theRingingPillsStayReadableOverAWhitePicture() {
        val small = overWhite(scheme.scrim, PortraitScrim.PILL)
        assertTrue(contrast(scheme.onSurface, small) >= 4.5f)
        // Large text needs less.
        assertTrue(contrast(scheme.onSurface, overWhite(scheme.scrim, PortraitScrim.NAME_PILL)) >= 3f)
    }

    @Test
    fun theRingingVeilCoversTheWholeHeightInOrderAndIsDarkWhereTheControlsAre() {
        val stops = PortraitScrim.ringing
        assertEquals(0f, stops.first().first)
        assertEquals(1f, stops.last().first)
        assertEquals(stops.map { it.first }.sorted(), stops.map { it.first })
        assertTrue(stops.filter { it.first >= 0.7f }.all { it.second >= 0.6f })
    }
}
