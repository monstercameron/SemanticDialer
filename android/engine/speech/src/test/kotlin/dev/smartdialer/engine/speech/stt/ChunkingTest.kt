package dev.smartdialer.engine.speech.stt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

private fun seconds(from: Double, to: Double) = Span((from * SPEECH_RATE).toLong(), (to * SPEECH_RATE).toLong())

class ChunkingTest {
    private fun plan(speech: List<Span>, length: Double, quietest: (Long, Long) -> Long = { _, to -> to }) =
        planChunks(speech, (length * SPEECH_RATE).toLong(), quietest = quietest)

    @Test
    fun noSpeechMakesNoPieces() {
        assertEquals(emptyList<Span>(), plan(emptyList(), 100.0))
    }

    @Test
    fun aShortRecordingIsOnePieceWithALittleSilenceAround() {
        assertEquals(listOf(seconds(0.8, 5.2)), plan(listOf(seconds(1.0, 2.0), seconds(3.0, 5.0)), 10.0))
        // The padding stays inside the recording.
        assertEquals(listOf(seconds(0.0, 3.0)), plan(listOf(seconds(0.1, 3.0)), 3.0))
    }

    @Test
    fun speechIsGatheredToFifteenSecondsAndCutAtSilences() {
        // Four seconds of speech, one of silence, over and over.
        val speech = (0 until 12).map { seconds(it * 5.0 + 1, it * 5.0 + 5) }
        val chunks = plan(speech, 61.0)

        assertEquals(listOf(seconds(0.8, 20.2), seconds(20.8, 40.2), seconds(40.8, 60.2)), chunks)
    }

    @Test
    fun aPieceClosesEarlyWhenTheNextSpeechDoesNotFit() {
        val chunks = plan(listOf(seconds(0.0, 8.0), seconds(9.0, 24.0)), 30.0)

        assertEquals(listOf(seconds(0.0, 8.2), seconds(8.8, 24.2)), chunks)
    }

    @Test
    fun longSilenceIsLeftOut() {
        val chunks = plan(listOf(seconds(0.0, 2.0), seconds(300.0, 302.0)), 600.0)

        assertEquals(listOf(seconds(0.0, 2.2), seconds(299.8, 302.2)), chunks)
    }

    @Test
    fun neighborsShareAShortSilenceDownTheMiddle() {
        val chunks = plan(listOf(seconds(0.0, 16.0), seconds(16.1, 30.0)), 30.0)

        assertEquals(listOf(seconds(0.0, 16.05), seconds(16.05, 30.0)), chunks)
    }

    @Test
    fun speechWithoutSilenceIsCutWhereItIsQuietest() {
        val windows = mutableListOf<Span>()
        val chunks = plan(listOf(seconds(0.0, 40.0)), 40.0) { from, to ->
            windows += Span(from, to)
            from + SPEECH_RATE
        }

        assertEquals(seconds(14.6, 19.6), windows.first())
        assertEquals(listOf(seconds(0.0, 15.6), seconds(15.6, 31.2), seconds(31.2, 40.0)), chunks)
    }

    @Test
    fun overlappingAndOutOfRangeSpeechIsTidied() {
        val speech = listOf(seconds(5.0, 7.0), seconds(1.0, 6.0), seconds(9.0, 99.0), seconds(50.0, 60.0))

        assertEquals(listOf(seconds(0.8, 10.0)), plan(speech, 10.0))
    }

    @Test
    fun anySpeechIsCoveredByOrderedPiecesNoLongerThanTwentySeconds() {
        val random = Random(1)
        repeat(300) {
            var at = 0L
            val speech = List(random.nextInt(1, 40)) {
                val from = at + random.nextInt(1, 10 * SPEECH_RATE)
                at = from + random.nextInt(1, 30 * SPEECH_RATE)
                Span(from, at)
            }
            val length = at + random.nextInt(0, SPEECH_RATE)
            val chunks = planChunks(speech, length) { from, to -> random.nextLong(from, to + 1) }

            for (chunk in chunks) {
                assertTrue(chunk.length in 1..20L * SPEECH_RATE)
                assertTrue(chunk.start >= 0 && chunk.end <= length)
            }
            chunks.zipWithNext { one, next -> assertTrue(one.end <= next.start) }
            for (span in speech) {
                val covered = chunks.sumOf { maxOf(0, minOf(it.end, span.end) - maxOf(it.start, span.start)) }
                assertEquals(span.length, covered)
            }
        }
    }

    @Test
    fun theQuietestPointIsInTheSilence() {
        val samples = FloatArray(5 * SPEECH_RATE) { if (it in 40_000 until 44_000) 0f else 0.5f }

        val at = quietestPoint(samples)

        assertTrue("$at", at in 40_000 until 44_000)
        assertEquals(50, quietestPoint(FloatArray(100)))
    }
}
