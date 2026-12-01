package dev.smartdialer.engine.speech.stt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Hears speech wherever the sound is louder than 0.05, and ends a stretch after [quietWindows]
 * quiet windows, as the voice activity detector does with its own measure.
 */
internal class LoudnessDetector(private val quietWindows: Int = 4) : SpeechDetector {
    private val done = mutableListOf<SpeechSegment>()
    private val heard = mutableListOf<Float>()
    private var position = 0L
    private var start = -1L
    private var quiet = 0
    var resets = 0
    var released = false

    override val speaking: Boolean get() = start >= 0

    override fun accept(window: FloatArray) {
        val loud = window.any { abs(it) > 0.05f }
        if (loud) {
            if (start < 0) start = position
            quiet = 0
        }
        if (start >= 0) {
            heard += window.toList()
            if (!loud && ++quiet >= quietWindows) end()
        }
        position += window.size
    }

    private fun end() {
        done += SpeechSegment(start, heard.toFloatArray())
        heard.clear()
        start = -1
        quiet = 0
    }

    override fun ended(): List<SpeechSegment> = done.toList().also { done.clear() }

    override fun flush() {
        if (start >= 0) end()
    }

    override fun reset() {
        resets++
        heard.clear()
        done.clear()
        position = 0
        start = -1
        quiet = 0
    }

    override fun release() {
        released = true
    }
}

class SegmentCutterTest {
    private val detector = LoudnessDetector()

    /** [loud] samples of sound, then [quiet] samples of silence. */
    private fun sound(loud: Int, quiet: Int) = FloatArray(loud + quiet) { if (it < loud) 0.3f else 0f }

    private fun SegmentCutter.feed(samples: FloatArray, piece: Int): List<SpeechSegment> =
        samples.toList().chunked(piece).flatMap { accept(it.toFloatArray()) }

    @Test
    fun speechIsCutOutWhereverThePiecesBreak() {
        val all = sound(4_000, 4_000) + sound(2_000, 4_000)
        for (piece in listOf(1, 100, 320, 512, 700, 5_000, all.size)) {
            val found = SegmentCutter(LoudnessDetector()).feed(all, piece)
            // The detector counts in whole windows of 512: a stretch begins in the window where sound did.
            assertEquals("pieces of $piece", listOf(0L, 7_680L), found.map { it.start })
            assertEquals("pieces of $piece", listOf(6_144, 4_608), found.map { it.samples.size })
        }
    }

    @Test
    fun speechWithoutAPauseIsCutAtTheLongestAndNothingIsLost() {
        val cutter = SegmentCutter(detector, longest = 4_096)
        val found = cutter.accept(FloatArray(20_000) { 0.3f }) + cutter.finish()
        // One stretch begins where the one before it ended, so that all the sound is in them.
        assertEquals(listOf(0L, 4_096L, 8_192L, 12_288L, 16_384L), found.map { it.start })
        assertTrue(found.all { it.samples.size == 4_096 })
        assertEquals(5, detector.resets)
    }

    @Test
    fun finishingEndsTheStretchUnderWayAndLaterSoundCountsOnFromTheEnd() {
        val cutter = SegmentCutter(detector)
        assertEquals(emptyList<SpeechSegment>(), cutter.accept(sound(3_000, 0)))
        val first = cutter.finish()
        assertEquals(listOf(0L), first.map { it.start })
        // 3,000 samples were given, so the next stretch is found where it is, not at zero.
        val later = cutter.accept(sound(1_000, 3_000)) + cutter.finish()
        assertEquals(listOf(3_000L), later.map { it.start })
    }

    @Test
    fun silenceGivesNothingAndTheDetectorIsReleased() {
        val cutter = SegmentCutter(detector)
        assertEquals(emptyList<SpeechSegment>(), cutter.accept(FloatArray(10_000)) + cutter.finish())
        cutter.release()
        assertTrue(detector.released)
    }
}
