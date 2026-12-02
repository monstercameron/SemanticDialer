package dev.smartdialer.engine.speech.stt

import dev.smartdialer.domain.speech.TranscriptEvent
import dev.smartdialer.model.LineId
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration

class HeardTest {
    private val chunk = Span(16_000, 320_000)

    private fun recognized(vararg tokens: Pair<String, Float>, text: String? = null) = Recognized(
        text ?: tokens.joinToString("") { it.first }.trim(),
        tokens.map { it.first },
        tokens.map { it.second }.toFloatArray(),
    )

    @Test
    fun aPauseStartsANewLine() {
        val heard = recognized(" Hel" to 0.5f, "lo" to 0.7f, " there." to 1.0f, " Bye" to 4.0f, " now" to 4.3f)

        assertEquals(
            listOf(TimedText(24_000, "Hello there.", 32_001), TimedText(80_000, "Bye now", 84_801)),
            splitLines(heard, chunk),
        )
    }

    /** As Parakeet times them: "now" at 3.92 s, its full stop at 9.68 s, the next word at 10.08 s. */
    @Test
    fun aFullStopGivenAfterThePauseDoesNotHideIt() {
        val heard = recognized(" now" to 3.92f, "." to 9.68f, " The" to 10.08f, " end" to 10.4f, "." to 10.5f)

        assertEquals(
            listOf(TimedText(78_720, "now.", 78_721), TimedText(177_280, "The end.", 182_401)),
            splitLines(heard, chunk),
        )
    }

    @Test
    fun aWordIsNeverCutInTwo() {
        val heard = recognized("▁Slo" to 0f, "wly" to 2f)

        assertEquals(listOf(TimedText(16_000, "Slowly", 48_001)), splitLines(heard, chunk))
    }

    @Test
    fun textThatTheTokensDoNotAddUpToStaysWhole() {
        val heard = recognized(" a" to 1f, " b" to 5f, text = "Something else")

        assertEquals(listOf(TimedText(32_000, "Something else")), splitLines(heard, chunk))
        assertEquals(listOf(TimedText(16_000, "No times")), splitLines(Recognized(" No  times "), chunk))
    }

    @Test
    fun silenceMakesNoLineAndTimesStayInThePiece() {
        assertEquals(emptyList<TimedText>(), splitLines(Recognized("  "), chunk))
        val late = recognized(" end" to 100f)
        assertEquals(listOf(TimedText(319_999, "end")), splitLines(late, chunk))
    }

    @Test
    fun timesCountWhatWasSkipped() {
        val timeline = LiveTimeline()
        timeline.fed(16_000)
        assertEquals(16_000, timeline.skip(32_000))
        timeline.fed(16_000)
        assertEquals(64_000, timeline.skip(8_000))

        assertEquals(15_999, timeline.arrived(15_999))
        assertEquals(48_000, timeline.arrived(16_000))
        assertEquals(72_000, timeline.arrived(32_000))
    }

    @Test
    fun aFinalLiveLineKeepsTheFullSpanAcrossSkippedSound() {
        val timeline = LiveTimeline()
        timeline.fed(16_000)
        timeline.skip(16_000)
        timeline.fed(16_000)
        val live = LiveLines("live-test", Speaker.Them, timeline)

        val heard = Heard(1, 0.5f, "Hello", isFinal = true, durationSeconds = 1f)
        val line = (live.events(listOf(heard)).single() as TranscriptEvent.Final).line

        assertEquals(Duration.ofMillis(500), line.at)
        assertEquals(Duration.ofSeconds(2), line.length)
    }

    @Test
    fun exactTimesComeBackExactly() {
        for (samples in listOf(0L, 1L, 12_345L, 57_600_001L)) assertEquals(samples, samplesAt(timeOf(samples)))
    }

    private val lines = LiveLines("live", Speaker.Them, LiveTimeline())

    private fun line(key: Long, seconds: Long, text: String) =
        TranscriptLine(LineId("live-$key"), Duration.ofSeconds(seconds), Speaker.Them, text)

    @Test
    fun aLineKeepsItsIdAndStartAndIsFinishedOnce() {
        assertEquals(
            listOf(TranscriptEvent.Partial(line(4, 1, "Hel"))),
            lines.events(listOf(Heard(4, 1f, "", false), Heard(4, 1f, "Hel", false), Heard(4, 1f, "Hel", false))),
        )
        assertEquals(
            listOf(TranscriptEvent.Final(line(4, 1, "Hello"))),
            lines.events(listOf(Heard(4, 1.5f, " Hello ", true), Heard(4, 1.5f, "Hello", true))),
        )
        assertEquals(emptyList<TranscriptEvent>(), lines.finish())
    }

    @Test
    fun unfinishedLinesAreFinishedAtTheEnd() {
        lines.events(listOf(Heard(1, 0f, "One", false), Heard(2, 2f, "Two", false)))

        assertEquals(
            listOf(TranscriptEvent.Final(line(1, 0, "One")), TranscriptEvent.Final(line(2, 2, "Two"))),
            lines.finish(),
        )
        assertEquals(emptyList<TranscriptEvent>(), lines.events(listOf(Heard(1, 0f, "One more", true))))
    }

    @Test
    fun onlyWordsThatWereShownAreTakenBack() {
        assertEquals(emptyList<TranscriptEvent>(), lines.events(listOf(Heard(1, 0f, "", true))))
        lines.events(listOf(Heard(2, 0f, "Um", false)))

        assertEquals(listOf(TranscriptEvent.Final(line(2, 0, ""))), lines.events(listOf(Heard(2, 0f, "", true))))
    }
}
