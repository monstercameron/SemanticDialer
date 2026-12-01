package dev.smartdialer.feature.sound

import dev.smartdialer.feature.sound.pattern.builtInSoundCatalog
import dev.smartdialer.feature.sound.tones.GeneratedTones
import dev.smartdialer.feature.sound.tones.Note
import dev.smartdialer.feature.sound.tones.PEAK
import dev.smartdialer.feature.sound.tones.Partial
import dev.smartdialer.feature.sound.tones.SAMPLE_RATE
import dev.smartdialer.feature.sound.tones.Tune
import dev.smartdialer.feature.sound.tones.Voice
import dev.smartdialer.feature.sound.tones.render
import dev.smartdialer.feature.sound.tones.tuneIds
import dev.smartdialer.feature.sound.tones.tuneOf
import dev.smartdialer.feature.sound.tones.wavOf
import dev.smartdialer.model.ToneId
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.URI
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

private const val FULL_SCALE = 32_767.0

/** The silence every tone ends with, so that one repetition does not run into the next. */
private const val REST = SAMPLE_RATE / 10

private val rendered: Map<ToneId, ShortArray> by lazy { tuneIds.associateWith { checkNotNull(tuneOf(it)).render() } }

/** How loud the loudest 400 ms are, in dB under full scale. */
private fun loudness(samples: ShortArray): Double {
    val window = SAMPLE_RATE * 2 / 5
    val loudest = (0..samples.size - window step window / 4).maxOf { start ->
        (start until start + window).sumOf { (samples[it] / FULL_SCALE).let { level -> level * level } } / window
    }
    return 20 * log10(sqrt(loudest))
}

class GeneratedTonesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun TestScope.tones(into: File) = GeneratedTones(into, StandardTestDispatcher(testScheduler))

    @Test
    fun everyBuiltInToneHasATune() {
        assertEquals(builtInSoundCatalog.tones.map { it.id }, tuneIds)
        assertNull(tuneOf(ToneId("phone:content://phone/1")))
    }

    @Test
    fun eachToneIsAShortLoop() = rendered.forEach { (id, samples) ->
        val seconds = samples.size.toDouble() / SAMPLE_RATE

        assertTrue("${id.value}: $seconds s", seconds in 2.0..7.0)
        assertEquals(checkNotNull(tuneOf(id)).samples, samples.size)
    }

    @Test
    fun eachToneIsAsLoudAsMeantWithoutClipping() = rendered.forEach { (id, samples) ->
        assertEquals(id.value, PEAK, samples.maxOf { abs(it.toInt()) })
        val loudness = loudness(samples)
        assertTrue("${id.value}: $loudness dB", loudness in -22.0..-8.0)
    }

    @Test
    fun eachToneRepeatsWithoutAClick() = rendered.forEach { (id, samples) ->
        // Silence on both sides of the seam, and a start that rises from it.
        assertEquals(id.value, 0, samples.first().toInt())
        assertTrue(id.value, samples.takeLast(REST).all { it.toInt() == 0 })
        assertTrue(id.value, samples.take(SAMPLE_RATE / 4000).all { abs(it.toInt()) < PEAK / 10 })
        // No step anywhere is as large as a broken wave would make it.
        val steepest = (1 until samples.size).maxOf { abs(samples[it] - samples[it - 1]) }
        assertTrue("${id.value}: $steepest", steepest < PEAK / 2)
    }

    @Test
    fun aNoteStartsAndEndsAtNothing() {
        val voice = Voice(listOf(Partial(ratio = 1.0, level = 1.0, decay = 10.0)), attack = 0.01, release = 0.01)
        val samples = Tune(1.0, listOf(Note(0.25, 69, 0.5, voice))).render()
        val first = SAMPLE_RATE / 4
        val end = first + SAMPLE_RATE / 2

        assertTrue(samples.take(first + 1).all { it.toInt() == 0 })
        assertTrue(samples.drop(end - 1).all { it.toInt() == 0 })
        assertTrue(abs(samples[first + 1].toInt()) < 10)
        assertTrue(abs(samples[end - 2].toInt()) < 10)
    }

    @Test
    fun aNoteThatDoesNotFitIsRefused() {
        val voice = Voice(listOf(Partial(1.0, 1.0, 1.0)), attack = 0.01, release = 0.01)

        assertThrows(IllegalArgumentException::class.java) { Tune(1.0, listOf(Note(0.9, 69, 0.2, voice))).render() }
    }

    @Test
    fun theSameTuneAlwaysGivesTheSameSamples() = rendered.forEach { (id, samples) ->
        assertArrayEquals(id.value, samples, checkNotNull(tuneOf(id)).render())
    }

    @Test
    fun theTonesDiffer() {
        assertEquals(rendered.size, rendered.values.map { it.contentHashCode() }.distinct().size)
    }

    @Test
    fun aWavSaysWhatItHolds() {
        val wav = wavOf(shortArrayOf(0, 1000, -1000))
        val read = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)

        assertEquals("RIFF", String(wav, 0, 4))
        assertEquals(wav.size - 8, read.getInt(4))
        assertEquals("WAVEfmt ", String(wav, 8, 8))
        assertEquals(1, read.getShort(20).toInt())
        assertEquals(1, read.getShort(22).toInt())
        assertEquals(SAMPLE_RATE, read.getInt(24))
        assertEquals(16, read.getShort(34).toInt())
        assertEquals("data", String(wav, 36, 4))
        assertEquals(6, read.getInt(40))
        assertEquals(-1000, read.getShort(48).toInt())
        assertEquals(50, wav.size)
    }

    @Test
    fun aFileIsMadeOnFirstUseAndKept() = runTest {
        val into = File(folder.root, "built-in")
        val tones = tones(into)

        val address = checkNotNull(tones.uri(ToneId("chime")))
        val file = File(URI(address))
        assertArrayEquals(wavOf(rendered.getValue(ToneId("chime"))), file.readBytes())
        file.setLastModified(1_000)

        assertEquals(address, tones.uri(ToneId("chime")))
        assertEquals(1_000, file.lastModified())
        assertEquals(listOf(file.name), into.list()?.toList())
    }

    @Test
    fun aBrokenFileIsMadeAgain() = runTest {
        val tones = tones(folder.root)
        val file = File(URI(checkNotNull(tones.uri(ToneId("beacon")))))
        file.writeText("cut short")

        tones.uri(ToneId("beacon"))

        assertArrayEquals(wavOf(rendered.getValue(ToneId("beacon"))), file.readBytes())
    }

    @Test
    fun anOtherSoundHasNoFile() = runTest {
        assertNull(tones(folder.root).uri(ToneId("song")))
        assertEquals(0, folder.root.list()?.size)
    }

    @Test
    fun aFolderThatCannotBeWrittenGivesNoAddress() = runTest {
        assertNull(tones(folder.newFile("not a folder")).uri(ToneId("chime")))
    }

    /** One file of each tone to listen to, in TONE_REVIEW_DIR or else the build folder. */
    @Test
    fun savesTheTonesForListening() {
        val into = File(System.getenv("TONE_REVIEW_DIR") ?: "build/tones")
        into.mkdirs()

        rendered.forEach { (id, samples) ->
            val file = File(into, "${id.value}.wav")
            file.writeBytes(wavOf(samples))
            println("%s: %.2f s, %.1f dB".format(id.value, samples.size.toDouble() / SAMPLE_RATE, loudness(samples)))
        }
    }
}
