@file:OptIn(ExperimentalCoroutinesApi::class)

package dev.smartdialer.feature.portraits

import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.PortraitMedia
import dev.smartdialer.model.PortraitType
import dev.smartdialer.model.PresetArt
import dev.smartdialer.ui.data.PortraitCard
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.time.Duration
import dev.smartdialer.ui.data.PortraitType as CardType
import dev.smartdialer.ui.data.PresetArt as CardPreset

/** What a still picture is made from. The drawing itself needs a phone (see CallMediaTest). */
class PortraitStillTest {
    private val person = PersonId("ada")
    private val file = FileRef("portrait/one")
    private val drawn = mutableListOf<Pair<PortraitCard, Int>>()
    private val decoded = mutableListOf<Pair<FileRef, Duration>>()

    private val pictures = object : PortraitPictures {
        override suspend fun still(file: FileRef, widthPx: Int, heightPx: Int, at: Duration): Bitmap? {
            decoded += file to at
            return null
        }

        override suspend fun animation(file: FileRef, widthPx: Int, heightPx: Int): Drawable? = null

        override suspend fun videoFile(file: FileRef): File? = null
    }

    private val artwork: (PortraitCard, Int) -> Bitmap? = { card, side ->
        drawn += card to side
        null
    }

    @Test
    fun typographyAndBackgroundsAreDrawnWithoutAnyFile() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        // A file that is kept but not shown is not read.
        val kept = PortraitMedia(file)
        val typography = Portrait(person, media = kept)
        val preset = Portrait(person, type = PortraitType.Preset, preset = PresetArt.Plum)

        for (portrait in listOf(typography, preset)) {
            portraitStill(portrait, "Ada Okafor", null, 64, dispatcher, artwork)
        }

        assertEquals(listOf(CardType.Typography, CardType.Preset), drawn.map { it.first.type })
        assertEquals(listOf("Ada Okafor", "Ada Okafor"), drawn.map { it.first.name })
        assertEquals(CardPreset.Plum, drawn.last().first.preset)
        assertEquals(listOf(64, 64), drawn.map { it.second })
        assertEquals(emptyList<Any>(), decoded)
    }

    @Test
    fun aFileIsDecodedAtItsMomentAndNeverDrawnAsLetters() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val media = PortraitMedia(file, videoStart = Duration.ofSeconds(3))
        val video = Portrait(person, type = PortraitType.Video, media = media)

        assertNull(portraitStill(video, "Ada", pictures, 64, dispatcher, artwork))
        assertNull(portraitStill(video, "Ada", null, 64, dispatcher, artwork))

        assertEquals(listOf(file to Duration.ofSeconds(3)), decoded)
        assertEquals(emptyList<Any>(), drawn)
    }

    @Test
    fun noSizeAsksForNothing() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)

        assertNull(portraitStill(Portrait(person), "Ada", pictures, 0, dispatcher, artwork))

        assertEquals(emptyList<Any>(), drawn)
    }

    @Test
    fun aContactGetsNoPictureWhereNoneCanBeMade() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val photo = Portrait(person, type = PortraitType.Photo, media = PortraitMedia(file))

        assertNull(contactPictureFile(photo, "Ada", pictures, dispatcher))
    }
}
