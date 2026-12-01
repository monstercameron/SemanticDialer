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
import dev.smartdialer.feature.calls.state.CallTitle
import dev.smartdialer.feature.calls.ui.PortraitScrim
import dev.smartdialer.feature.calls.ui.portraitTheme
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.PortraitType
import dev.smartdialer.model.TypeLayout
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
    fun whileAPortraitLoadsTypographyStandsForTheAvatarRingingAndAfter() {
        val loading = LiveCaller(pictureLoading = true)
        for (ringing in listOf(true, false)) {
            val extras = liveExtras(loading, ringing, covered = false, loadingName = "Ada Okafor")

            assertEquals("Ada Okafor", extras.picture?.name)
            assertEquals(PortraitType.Typography, extras.picture?.portrait?.type)
            assertEquals(TypeLayout.Initials, extras.picture?.portrait?.layout)
            assertNull(extras.picture?.draw)
            // Only the avatar's place is taken: the page does not become a portrait's.
            assertNull(extras.incoming.artwork)
            assertNull(fillingPicture(loading, ringing))
        }
    }

    @Test
    fun noPlaceholderOutlastsTheLoadingOrStandsWhereNoPortraitCanBe() {
        // Looked for, and there is none: the avatar.
        assertNull(liveExtras(LiveCaller(), ringing = true, covered = false, loadingName = "Ada").picture)
        val loading = LiveCaller(pictureLoading = true)
        assertNull(liveExtras(loading, ringing = true, covered = false, loadingName = null).picture)
        // Once there is a portrait it takes the screen.
        val found = liveExtras(caller(), ringing = true, covered = false, loadingName = "Ada")
        assertNull(found.picture)
        assertEquals("Ada", found.incoming.artwork?.name)
    }

    @Test
    fun aPlaceholderIsDrawnFromTheNameOrTheWholeNumber() {
        val number = PhoneNumber("+15550100")
        assertEquals("Ada", CallTitle.Named("Ada", number).placeholderName)
        assertEquals(number.raw, CallTitle.Number(number).placeholderName)
        assertNull(CallTitle.Hidden.placeholderName)
        assertNull(CallTitle.Conference.placeholderName)
        assertEquals(TypeLayout.Poster, placeholderPicture(number.raw).portrait.layout)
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
