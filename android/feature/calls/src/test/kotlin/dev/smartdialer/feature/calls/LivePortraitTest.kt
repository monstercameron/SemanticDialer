package dev.smartdialer.feature.calls

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import dev.smartdialer.designsystem.ColorSource
import dev.smartdialer.designsystem.ColorStyle
import dev.smartdialer.designsystem.SeedColor
import dev.smartdialer.designsystem.ThemeMode
import dev.smartdialer.designsystem.ThemeSettings
import dev.smartdialer.designsystem.builtScheme
import dev.smartdialer.feature.calls.state.CallTitle
import dev.smartdialer.feature.calls.ui.CallTheme
import dev.smartdialer.feature.calls.ui.PortraitScrim
import dev.smartdialer.feature.calls.ui.matchedTheme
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
        assertNull(matched.tint)
        assertEquals(ThemeMode.Dark, matched.settings.mode)
        assertEquals(ColorSource.Seed, matched.settings.source)
        assertEquals(SeedColor.Violet, matched.settings.seed)
        assertEquals(SeedColor.Violet, matched.settings.secondSeed)

        val dark = CallTheme(own.copy(mode = ThemeMode.Dark))
        assertEquals(dark, portraitTheme(own, portrait.copy(matchColors = false, seedColor = SeedColor.Rose.argb)))
        // A grey, here almost black, has no color to lend.
        assertEquals(dark, portraitTheme(own, portrait.copy(seedColor = 0xFF010203)))
    }

    @Test
    fun theColorOfAPictureOrBackgroundTintsTheCallWhereAsked() {
        val own = ThemeSettings(mode = ThemeMode.System, style = ColorStyle.Vibrant)
        // Such as the color of a photo, or of the built-in Slate background.
        for (color in listOf(0xFF336699, 0xFF4A5D70)) {
            val picture = portrait.copy(seedColor = color)
            val tinted = portraitTheme(own, picture)
            assertEquals(color, tinted.tint)
            assertEquals(ThemeMode.Dark, tinted.settings.mode)
            assertEquals(ColorStyle.Vibrant, tinted.settings.style)

            assertNull(portraitTheme(own, picture.copy(matchColors = false)).tint)
        }
        // A preview keeps the user's light or dark where no artwork fills the page.
        assertEquals(CallTheme(own), matchedTheme(own, null))
        assertEquals(ThemeMode.System, matchedTheme(own, portrait.copy(seedColor = 0xFF336699)).settings.mode)
    }

    @Test
    fun likelySpamGetsNoPlaceholderWhileItsPortraitLoads() {
        val loading = LiveCaller(signals = CallerSignals(likelySpam = true), pictureLoading = true)

        assertNull(liveExtras(loading, ringing = true, covered = false, loadingName = "+15550100").picture)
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
            val ground = overWhite(scheme.surfaceContainer, PortraitScrim.backdrop(letters, scheme))
            for (text in listOf(scheme.onSurface, scheme.onSurfaceVariant, scheme.primary)) {
                assertTrue("$letters ${contrast(text, ground)}", contrast(text, ground) >= 4.5f)
            }
        }
    }

    // The colors a portrait page can have: every offered color and every color a picture can give.
    @Test
    fun textBehindACallStaysReadableInEveryColorAPortraitCanGive() {
        val offered = SeedColor.entries.map { seed ->
            ThemeSettings(source = ColorSource.Seed, seed = seed, secondSeed = seed) to null
        }
        val pictured = (0 until 360 step 5).flatMap { hue ->
            listOf(0.35f, 1f).flatMap { saturation ->
                listOf(0.35f, 1f).map { value ->
                    ThemeSettings() to (Color.hsv(hue.toFloat(), saturation, value).toArgb().toLong() and 0xFFFFFFFF)
                }
            }
        }
        val low = mutableListOf<String>()
        for (style in ColorStyle.entries) {
            for ((settings, tint) in offered + pictured) {
                val colors = builtScheme(settings.copy(style = style), dark = true, tint = tint)
                for (letters in listOf(true, false)) {
                    val veil = PortraitScrim.backdrop(letters, colors)
                    val name = "$style ${settings.seed} ${tint?.toString(16)} $letters"
                    // The picture is never veiled much more than letters are.
                    assertTrue("$name is veiled $veil", veil <= 0.92f)
                    val ground = overWhite(colors.surfaceContainer, veil)
                    for (text in listOf(colors.onSurface, colors.onSurfaceVariant, colors.primary)) {
                        val ratio = contrast(text, ground)
                        if (ratio < 4.5f) low += "$name: $ratio"
                    }
                }
            }
        }
        assertTrue("${low.size} too low:\n" + low.take(30).joinToString("\n"), low.isEmpty())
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
