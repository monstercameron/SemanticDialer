package dev.smartdialer.ui.format

import dev.smartdialer.ui.format.DurationField.Hours
import dev.smartdialer.ui.format.DurationField.Minutes
import dev.smartdialer.ui.format.DurationField.Seconds
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.util.Locale

class DurationFormatTest {
    private val format = DurationFormat(Locale.US) { parts, full ->
        (if (full) "full " else "short ") + parts.joinToString { "${it.amount} ${it.field}" }
    }

    private fun seconds(value: Long) = Duration.ofSeconds(value)

    @Test
    fun leavesOutPartsThatAreZero() {
        assertEquals(listOf(DurationPart(Seconds, 38)), durationParts(seconds(38)))
        assertEquals(listOf(DurationPart(Minutes, 4), DurationPart(Seconds, 12)), durationParts(seconds(252)))
        assertEquals(listOf(DurationPart(Hours, 1), DurationPart(Seconds, 5)), durationParts(seconds(3605)))
        assertEquals(listOf(DurationPart(Hours, 26)), durationParts(Duration.ofHours(26)))
    }

    @Test
    fun underASecondAndNegativeAreZeroSeconds() {
        val zero = listOf(DurationPart(Seconds, 0))
        assertEquals(zero, durationParts(Duration.ZERO))
        assertEquals(zero, durationParts(Duration.ofMillis(999)))
        assertEquals(zero, durationParts(seconds(-5)))
    }

    @Test
    fun writesATimerThatStaysLeftToRight() {
        assertEquals(isolateLtr("0:00"), format.clock(Duration.ZERO))
        assertEquals(isolateLtr("0:38"), format.clock(Duration.ofMillis(38_900)))
        assertEquals(isolateLtr("4:12"), format.clock(seconds(252)))
        assertEquals(isolateLtr("59:59"), format.clock(seconds(3599)))
        assertEquals(isolateLtr("1:02:05"), format.clock(seconds(3725)))
        assertEquals(isolateLtr("0:00"), format.clock(seconds(-1)))
    }

    @Test
    fun asksForShortOrFullWords() {
        assertEquals("short 4 Minutes, 12 Seconds", format.short(seconds(252)))
        assertEquals("full 4 Minutes, 12 Seconds", format.spoken(seconds(252)))
    }
}
