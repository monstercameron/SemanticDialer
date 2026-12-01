package dev.smartdialer

import android.app.WallpaperManager
import android.graphics.Bitmap
import android.graphics.Color
import android.os.ParcelFileDescriptor
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.smartdialer.designsystem.MIN_TEXT_CONTRAST
import dev.smartdialer.designsystem.SmartDialerTheme
import dev.smartdialer.designsystem.ThemeMode
import dev.smartdialer.designsystem.ThemeSettings
import dev.smartdialer.designsystem.contrastRatio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNoException
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import androidx.compose.ui.graphics.Color as ComposeColor

/**
 * C-013. Android sets two solid wallpapers, and the production theme must repaint the
 * existing Compose surface with readable system colors. Some images replace the activity
 * when the overlay changes. On those images the test checks the new palette on a fresh
 * composition and reports the in-place assertion as skipped. Run on a test device where
 * the original system wallpaper is static and readable, or the default.
 */
@RunWith(AndroidJUnit4::class)
class InPlaceWallpaperDeviceTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context = PhoneDevice.context
    private val wallpaper = WallpaperManager.getInstance(context)

    @Volatile
    private var colors: Pair<ComposeColor, ComposeColor>? = null

    @Test
    fun theRenderedPaletteChangesWhileTheSameActivityStaysAlive() {
        PhoneDevice.requireDialer()
        assumeTrue("The device does not allow changing wallpaper.", wallpaper.isWallpaperSupported)
        val automation = PhoneDevice.instrumentation.uiAutomation
        automation.adoptShellPermissionIdentity()
        try {
            assumeTrue("A live wallpaper cannot be restored here.", wallpaper.wallpaperInfo == null)
            val home = wallpaper.getWallpaperId(WallpaperManager.FLAG_SYSTEM)
            val lock = wallpaper.getWallpaperId(WallpaperManager.FLAG_LOCK)
            val original = File.createTempFile("wallpaper-before", ".image", context.cacheDir)
            try {
                if (home > 0) {
                    val readable = try {
                        wallpaper.getWallpaperFile(WallpaperManager.FLAG_SYSTEM)
                    } catch (denied: SecurityException) {
                        assumeNoException("Android denied reading the original wallpaper.", denied)
                        null
                    }
                    assumeTrue("The existing wallpaper cannot be read and restored.", readable != null)
                    ParcelFileDescriptor.AutoCloseInputStream(checkNotNull(readable)).use { input ->
                        original.outputStream().use { input.copyTo(it) }
                    }
                    assumeTrue("The wallpaper file is empty.", original.length() > 0)
                }
                exercise(home, lock, original)
            } finally {
                assertTrue(original.delete())
            }
        } finally {
            automation.dropShellPermissionIdentity()
        }
    }

    private fun exercise(home: Int, lock: Int, original: File) {
        var changed = false
        try {
            var expected = systemPrimary()
            setWallpaper(Color.rgb(192, 25, 38))
            changed = true
            expected = awaitSystemChange(expected)
            ActivityScenario.launch(ComponentActivity::class.java).use { activity ->
                var initial: ComponentActivity? = null
                activity.onActivity {
                    initial = it
                    render(it)
                }
                assertRendered(expected)

                setWallpaper(Color.rgb(25, 71, 190))
                expected = awaitSystemChange(expected)
                var recreated = false
                var renderedBy = initial
                PhoneDevice.waitUntil("the activity to draw the changed palette") {
                    activity.onActivity {
                        if (it !== renderedBy) {
                            recreated = true
                            render(it)
                            renderedBy = it
                        }
                    }
                    colors?.first?.toArgb() == expected
                }
                assertRendered(expected)
                // Recheck after rendering so that a delayed relaunch cannot pass the assertion.
                activity.onActivity { recreated = recreated || it !== initial }
                assumeTrue("Android recreated the activity when applying its overlay.", !recreated)
            }
        } finally {
            if (changed) {
                if (home > 0) {
                    original.inputStream().use {
                        wallpaper.setStream(it, null, true, WallpaperManager.FLAG_SYSTEM)
                    }
                } else {
                    wallpaper.clear(WallpaperManager.FLAG_SYSTEM)
                }
                // Setting a system wallpaper may split the formerly shared lock wallpaper off.
                if (lock <= 0 && wallpaper.getWallpaperId(WallpaperManager.FLAG_LOCK) > 0) {
                    wallpaper.clear(WallpaperManager.FLAG_LOCK)
                }
            }
        }
    }

    private fun render(activity: ComponentActivity) {
        colors = null
        activity.setContent {
            SmartDialerTheme(ThemeSettings(mode = ThemeMode.Light)) {
                val scheme = MaterialTheme.colorScheme
                SideEffect { colors = scheme.primary to scheme.onPrimary }
                Surface(Modifier.fillMaxSize().testTag(SURFACE), color = scheme.primary) {
                    Box(Modifier.fillMaxSize())
                }
            }
        }
    }

    private fun assertRendered(primary: Int) {
        PhoneDevice.waitUntil("the rendered theme to use the new platform palette") {
            colors?.first?.toArgb() == primary
        }
        val (fill, text) = checkNotNull(colors)
        assertTrue(contrastRatio(fill, text) >= MIN_TEXT_CONTRAST)
        val pixels = compose.onNodeWithTag(SURFACE).captureToImage().toPixelMap()
        assertEquals(primary, pixels[pixels.width / 2, pixels.height / 2].toArgb())
    }

    private fun systemPrimary(): Int = context.packageManager.getResourcesForApplication(context.packageName)
        .getColor(android.R.color.system_accent1_600, null)

    private fun awaitSystemChange(before: Int): Int {
        val changed = runCatching {
            PhoneDevice.waitUntil("Android to update its dynamic colors", seconds = 45) { systemPrimary() != before }
        }
        assumeTrue("This device did not update its dynamic colors.", changed.isSuccess)
        return systemPrimary()
    }

    private fun setWallpaper(color: Int) {
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        try {
            wallpaper.setBitmap(bitmap, null, false, WallpaperManager.FLAG_SYSTEM)
        } catch (denied: SecurityException) {
            assumeNoException("Android denied setting the fixture wallpaper.", denied)
        } finally {
            bitmap.recycle()
        }
    }

    private companion object {
        const val SURFACE = "wallpaper-palette-surface"
    }
}
