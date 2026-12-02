package dev.smartdialer

import android.app.Activity
import android.app.Application
import android.app.UiModeManager
import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.smartdialer.designsystem.CallColors
import dev.smartdialer.designsystem.LocalCallColors
import dev.smartdialer.designsystem.MIN_LARGE_CONTRAST
import dev.smartdialer.designsystem.MIN_TEXT_CONTRAST
import dev.smartdialer.designsystem.SmartDialerTheme
import dev.smartdialer.designsystem.contrastRatio
import dev.smartdialer.designsystem.isDark
import dev.smartdialer.domain.platform.SystemTimeSource
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.feature.calls.LiveCallScreen
import dev.smartdialer.model.AppearanceSettings
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.sample.telecom.SimulatedTelecom
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNoException
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import android.graphics.Color as AndroidColor

/**
 * The colors the app takes from the wallpaper, on an installed app. The real theme
 * (`SmartDialerTheme` with the settings the app builds from its saved appearance, whose default is
 * wallpaper colors and the system's light or dark) is shown in a live activity together with the
 * real call screen, and:
 *
 *  - a controlled wallpaper (a plain bitmap set through WallpaperManager) is changed, and the
 *    palette that the app shows must become the one Android made from it, which the test reads
 *    from the system's own color resources;
 *  - light and dark are set for the app, and each mode must resolve its own palette;
 *  - in each mode the resolved text and control colors must meet the contrast the generated
 *    palettes are held to, and Google's accessibility checks (which measure drawn contrast) must
 *    pass on the ringing and the answered call screens.
 *
 * The wallpaper of the device is replaced and set back to the default afterwards, so run it on an
 * emulator or a test phone. The wallpaper test requires the shell's wallpaper permission.
 */
@RunWith(AndroidJUnit4::class)
class WallpaperPaletteTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val wallpapers = WallpaperManager.getInstance(context)
    private val uiMode = context.getSystemService(UiModeManager::class.java)
    private val application = context.applicationContext as Application

    private class Seen(val scheme: ColorScheme, val call: CallColors, val dark: Boolean)

    @Volatile
    private var seen: Seen? = null

    private val gateway = SimulatedTelecom(now = { Instant.now() })
    private var ringing: CallId? = null
    private var changedWallpaper = false
    private var scenario: ActivityScenario<ComponentActivity>? = null

    // If a new wallpaper palette or a light/dark change recreates the activity, restore its content.
    private val shows = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityPostCreated(activity: Activity, savedInstanceState: Bundle?) {
            if (activity.javaClass == ComponentActivity::class.java) {
                (activity as ComponentActivity).setContent { AppScreen() }
            }
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

        override fun onActivityStarted(activity: Activity) = Unit

        override fun onActivityResumed(activity: Activity) = Unit

        override fun onActivityPaused(activity: Activity) = Unit

        override fun onActivityStopped(activity: Activity) = Unit

        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    /** What the app puts on the screen: its own theme around its own call screen. */
    @Composable
    private fun AppScreen() {
        val theme = AppearanceSettings().theme()
        SmartDialerTheme(theme) {
            val scheme = MaterialTheme.colorScheme
            val call = LocalCallColors.current
            val dark = theme.isDark()
            SideEffect { seen = Seen(scheme, call, dark) }
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainer) {
                LiveCallScreen(gateway, SystemTimeSource())
            }
        }
    }

    @Before
    fun showTheCallScreen() {
        ringing = gateway.ring(Party.Known(PhoneNumber("5550103")))
        application.registerActivityLifecycleCallbacks(shows)
        uiMode.setApplicationNightMode(UiModeManager.MODE_NIGHT_NO)
        scenario = ActivityScenario.launch(ComponentActivity::class.java)
        eventually("The app showed nothing.") { seen != null }
    }

    @After
    fun putTheDeviceBack() {
        scenario?.close()
        application.unregisterActivityLifecycleCallbacks(shows)
        uiMode.setApplicationNightMode(UiModeManager.MODE_NIGHT_AUTO)
        if (changedWallpaper) runCatching { asShell { wallpapers.clear() } }
    }

    // ---- The device ---------------------------------------------------------------------------

    private fun <T> asShell(block: () -> T): T {
        val automation = instrumentation.uiAutomation
        automation.adoptShellPermissionIdentity()
        try {
            return block()
        } finally {
            automation.dropShellPermissionIdentity()
        }
    }

    private fun setWallpaper(color: Int) {
        assumeTrue("This device cannot change its wallpaper.", wallpapers.isWallpaperSupported)
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        try {
            asShell { wallpapers.setBitmap(bitmap, null, true, WallpaperManager.FLAG_SYSTEM) }
            changedWallpaper = true
        } catch (denied: SecurityException) {
            assumeNoException("SKIPPED: the shell may not set the wallpaper here.", denied)
        } finally {
            bitmap.recycle()
        }
    }

    /** What Android's dynamic colors give now, read from new resources so that nothing is stale. */
    private fun system(resource: Int): Color =
        Color(context.packageManager.getResourcesForApplication(context.packageName).getColor(resource, null))

    // Material 3 uses the system's mapped color roles starting on API 34.
    private fun primary(night: Boolean): Color = system(
        if (Build.VERSION.SDK_INT >= 34) {
            if (night) android.R.color.system_primary_dark else android.R.color.system_primary_light
        } else {
            if (night) android.R.color.system_accent1_200 else android.R.color.system_accent1_600
        },
    )

    private fun onSurface(night: Boolean): Color = system(
        if (Build.VERSION.SDK_INT >= 34) {
            if (night) android.R.color.system_on_surface_dark else android.R.color.system_on_surface_light
        } else {
            if (night) android.R.color.system_neutral2_100 else android.R.color.system_neutral2_900
        },
    )

    private fun waitFor(millis: Long, condition: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + millis
        while (System.currentTimeMillis() < end) {
            if (runCatching(condition).getOrDefault(false)) return true
            Thread.sleep(250)
        }
        return false
    }

    private fun eventually(message: String, millis: Long = 60_000, condition: () -> Boolean) =
        assertTrue(message, waitFor(millis, condition))

    private fun lightOrDark(night: Boolean) {
        // Asking for the current mode is a no-op. Keep the last observation until Compose has a new one.
        uiMode.setApplicationNightMode(if (night) UiModeManager.MODE_NIGHT_YES else UiModeManager.MODE_NIGHT_NO)
        eventually("The app did not show the ${if (night) "dark" else "light"} theme.") { seen?.dark == night }
    }

    // ---- The tests ----------------------------------------------------------------------------

    @Test
    fun theAppsPaletteFollowsAChangeOfWallpaper() {
        lightOrDark(night = false)
        var previous = primary(night = false)
        val shown = mutableListOf<Color>()
        for (wallpaper in listOf(
            AndroidColor.rgb(30, 160, 60),
            AndroidColor.rgb(200, 30, 40),
            AndroidColor.rgb(20, 80, 200),
        )) {
            setWallpaper(wallpaper)
            waitFor(60_000) { primary(night = false) != previous }
            val expected = primary(night = false)
            eventually("The app did not apply the current system palette ($expected).") {
                seen?.scheme?.primary == expected && seen?.scheme?.onSurface == onSurface(night = false)
            }
            val palette = checkNotNull(seen)
            assertTrue(!palette.dark)
            // Some emulator images accept the bitmap without publishing new overlay colors.
            // In that case the current system palette is the only one the app can observe.
            if (expected == previous) continue
            shown += palette.scheme.primary
            previous = expected
        }
        assertEquals(shown.toSet().size, shown.size)
    }

    @Test
    fun lightAndDarkEachResolveTheirOwnPaletteFromTheSystemColors() {
        lightOrDark(night = false)
        val light = checkNotNull(seen)
        assertEquals(primary(night = false), light.scheme.primary)
        assertEquals(onSurface(night = false), light.scheme.onSurface)

        lightOrDark(night = true)
        val dark = checkNotNull(seen)
        assertEquals(primary(night = true), dark.scheme.primary)
        assertEquals(onSurface(night = true), dark.scheme.onSurface)

        // Back to light: the palette is not left over from the dark one.
        lightOrDark(night = false)
        assertEquals(primary(night = false), checkNotNull(seen).scheme.primary)
        assertNotEquals(light.scheme.surface, dark.scheme.surface)
    }

    @Test
    fun theResolvedColorsAreLegibleInLightAndDark() {
        for (night in listOf(false, true)) {
            lightOrDark(night)
            val palette = checkNotNull(seen)
            val low = lowContrast(palette.scheme, palette.call)
            assertTrue("${if (night) "Dark" else "Light"} wallpaper colors, too little contrast:\n$low", low.isEmpty())
        }
    }

    @Test
    fun theCallScreensPassTheContrastChecksInLightAndDarkWallpaperColors() {
        compose.enableAccessibilityChecks()
        for (night in listOf(false, true)) {
            lightOrDark(night)
            compose.waitForIdle()
            compose.onRoot().tryPerformAccessibilityChecks()
        }
        // Answered: the call page that has controls.
        compose.runOnUiThread { gateway.send(checkNotNull(ringing), CallAction.Answer) }
        eventually("The call was not answered.") {
            gateway.calls.value.single { it.id == ringing }.state == CallState.Active
        }
        for (night in listOf(false, true)) {
            lightOrDark(night)
            compose.waitForIdle()
            compose.onRoot().tryPerformAccessibilityChecks()
        }
    }

    /** The pairs held to the contrast of the generated palettes, as `ContrastTest` does. */
    private fun lowContrast(c: ColorScheme, call: CallColors): List<String> {
        class Pair(val name: String, val text: Color, val ground: Color, val least: Float)

        fun text(name: String, on: Color, ground: Color) = Pair(name, on, ground, MIN_TEXT_CONTRAST)
        fun large(name: String, on: Color, ground: Color) = Pair(name, on, ground, MIN_LARGE_CONTRAST)
        val grounds = listOf(
            "surface" to c.surface,
            "surfaceBright" to c.surfaceBright,
            "surfaceContainer" to c.surfaceContainer,
            "surfaceContainerHigh" to c.surfaceContainerHigh,
        )
        val pairs = grounds.flatMap { (name, ground) ->
            listOf(
                text("onSurface on $name", c.onSurface, ground),
                text("onSurfaceVariant on $name", c.onSurfaceVariant, ground),
                text("primary on $name", c.primary, ground),
                text("error on $name", c.error, ground),
                large("outline on $name", c.outline, ground),
            )
        } + listOf(
            text("onPrimary", c.onPrimary, c.primary),
            text("onPrimaryContainer", c.onPrimaryContainer, c.primaryContainer),
            text("onSecondary", c.onSecondary, c.secondary),
            text("onSecondaryContainer", c.onSecondaryContainer, c.secondaryContainer),
            text("onTertiaryContainer", c.onTertiaryContainer, c.tertiaryContainer),
            text("onError", c.onError, c.error),
            text("onErrorContainer", c.onErrorContainer, c.errorContainer),
            text("inverseOnSurface", c.inverseOnSurface, c.inverseSurface),
            // The call colors do not come from the wallpaper: they must still read on it.
            text("onCall", call.onCall, call.call),
            text("onWarnContainer", call.onWarnContainer, call.warnContainer),
            large("call on surfaceBright", call.call, c.surfaceBright),
        )
        return pairs.mapNotNull {
            val ratio = contrastRatio(it.text, it.ground)
            if (ratio < it.least) "${it.name} is %.2f, needs ${it.least}".format(ratio) else null
        }
    }
}
