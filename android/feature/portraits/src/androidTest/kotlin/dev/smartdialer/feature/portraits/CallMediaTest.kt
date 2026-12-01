package dev.smartdialer.feature.portraits

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.Drawable
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.PortraitMedia
import dev.smartdialer.model.PortraitType
import dev.smartdialer.model.PresetArt
import dev.smartdialer.model.TypeLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Duration

/** The still picture for notifications, and the video player with a file it cannot play. */
@RunWith(AndroidJUnit4::class)
class CallMediaTest {
    @get:Rule
    val compose = createComposeRule()

    private val portrait = Portrait(
        PersonId("ada"),
        type = PortraitType.Photo,
        media = PortraitMedia(FileRef("portrait/one")),
    )

    private class Pictures(private val picture: Bitmap?) : PortraitPictures {
        override suspend fun still(file: FileRef, widthPx: Int, heightPx: Int, at: Duration): Bitmap? = picture

        override suspend fun animation(file: FileRef, widthPx: Int, heightPx: Int): Drawable? = null

        override suspend fun videoFile(file: FileRef): File? = null
    }

    private fun still(shown: Portrait, picture: Bitmap?) =
        runBlocking { portraitStill(shown, "Ada Example", Pictures(picture), 64, Dispatchers.Default) }

    @Test
    fun theNotificationPictureIsASquareOfThePictureEvenFromGraphicsMemory() {
        val wide = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }

        for (source in listOf(wide, wide.copy(Bitmap.Config.HARDWARE, false))) {
            val square = checkNotNull(still(portrait, source))

            assertEquals(64, square.width)
            assertEquals(64, square.height)
            assertEquals(Color.RED, square.getPixel(32, 32))
        }
    }

    @Test
    fun aMissingFileGivesNoPicture() {
        assertNull(still(portrait, null))
    }

    @Test
    fun everyTypographyLayoutAndBackgroundIsDrawnAsAnOpaqueSquare() {
        val typography = TypeLayout.entries.map { Portrait(portrait.person, layout = it) }
        val backgrounds = PresetArt.entries.map {
            Portrait(portrait.person, type = PortraitType.Preset, preset = it)
        }

        for (shown in typography + backgrounds) {
            val square = checkNotNull(still(shown, null))

            assertEquals(64, square.width)
            assertEquals(64, square.height)
            assertEquals(255, Color.alpha(square.getPixel(1, 1)))
        }
    }

    @Test
    fun theContactPictureIsAFullSizeImageFile() {
        val bytes = checkNotNull(
            runBlocking { contactPictureFile(Portrait(portrait.person), "Ada Example", null, Dispatchers.Default) },
        )

        val read = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)

        assertEquals(720, read.width)
        assertEquals(720, read.height)
    }

    @Test
    fun aDamagedVideoIsReportedSoThatTheStillPictureStays() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val damaged = File(context.cacheDir, "damaged-portrait.mp4").apply { writeText("not a video") }
        var failed = false
        try {
            compose.setContent {
                AndroidView(
                    factory = { LoopingVideoView(it) },
                    modifier = Modifier.size(100.dp),
                    onRelease = { it.release() },
                    update = { view ->
                        view.onFailure = { failed = true }
                        view.show(damaged, 0)
                        view.setPlaying(true)
                    },
                )
            }
            compose.waitUntil(TIMEOUT_MILLIS) { failed }
        } finally {
            damaged.delete()
        }
    }

    private companion object {
        const val TIMEOUT_MILLIS = 10_000L
    }
}
