package dev.smartdialer.feature.sound

import dev.smartdialer.feature.sound.pattern.GridShape
import dev.smartdialer.feature.sound.pattern.TapTake
import dev.smartdialer.feature.sound.pattern.Waveform
import dev.smartdialer.feature.sound.pattern.builtInSoundCatalog
import dev.smartdialer.feature.sound.pattern.chosen
import dev.smartdialer.feature.sound.pattern.fallbackPattern
import dev.smartdialer.feature.sound.pattern.nextStrength
import dev.smartdialer.feature.sound.pattern.painted
import dev.smartdialer.feature.sound.pattern.resized
import dev.smartdialer.feature.sound.pattern.strokePaint
import dev.smartdialer.feature.sound.pattern.toWaveform
import dev.smartdialer.model.PatternId
import dev.smartdialer.model.RingSettings
import dev.smartdialer.model.VibrationPattern
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration

class PatternTest {
    private fun pattern(vararg steps: Int, millis: Long = 100) =
        VibrationPattern(PatternId("p"), "P", Duration.ofMillis(millis), steps.toList())

    @Test
    fun neighbouringStepsOfOneStrengthAreJoined() {
        val waveform = pattern(3, 3, 0, 1, 2, 2).toWaveform(strengthControl = true)

        assertEquals(Waveform(listOf(200L, 100L, 100L, 200L), listOf(255, 0, 80, 160)), waveform)
    }

    @Test
    fun withoutStrengthControlEveryStrengthIsOn() {
        val waveform = pattern(1, 2, 3, 0, 0, 1).toWaveform(strengthControl = false)

        assertEquals(Waveform(listOf(300L, 200L, 100L), listOf(255, 0, 255)), waveform)
    }

    @Test
    fun aStillMelodyHasNoWaveform() {
        assertNull(pattern(0, 0).toWaveform(strengthControl = true))
        assertNull(pattern().toWaveform(strengthControl = true))
    }

    @Test
    fun aWaveformLastsAsLongAsTheMelody() {
        builtInSoundCatalog.patterns.forEach { melody ->
            val waveform = checkNotNull(melody.toWaveform(strengthControl = true))
            assertEquals(melody.name, melody.length.toMillis(), waveform.timings.sum())
        }
    }

    @Test
    fun theCatalogHoldsTheDefaults() {
        assertTrue(builtInSoundCatalog.tones.any { it.id == RingSettings().tone })
        assertEquals(RingSettings().pattern, fallbackPattern.id)
        assertEquals(6, builtInSoundCatalog.patterns.size)
        assertTrue(builtInSoundCatalog.patterns.all { it.builtIn })
    }

    @Test
    fun aLostMelodyFallsBack() {
        assertEquals(fallbackPattern, emptyList<VibrationPattern>().chosen(PatternId("gone")))
        assertEquals(PatternId("sos"), emptyList<VibrationPattern>().chosen(PatternId("sos")).id)
    }

    @Test
    fun paintingChangesOneStep() {
        assertEquals(listOf(0, 2, 0), listOf(0, 0, 0).painted(1, 2))
        assertEquals(listOf(0, 3), listOf(0, 0).painted(1, 9))
        assertEquals(listOf(0, 0), listOf(0, 0).painted(5, 2))
        assertEquals(listOf(0, 0), listOf(0, 0).painted(-1, 2))
    }

    @Test
    fun resizingKeepsWhatFits() {
        assertEquals(listOf(1, 2, 0, 0), listOf(1, 2).resized(4))
        assertEquals(listOf(1), listOf(1, 2).resized(1))
    }

    @Test
    fun strengthsCycleAndStrokesErase() {
        assertEquals(listOf(1, 2, 3, 0), (0..3).map(::nextStrength))
        assertEquals(0, strokePaint(level = 2, brush = 2))
        assertEquals(2, strokePaint(level = 1, brush = 2))
    }

    private val grid = GridShape(width = 430f, cellHeight = 50f, gap = 10f, columns = 4, steps = 7, rightToLeft = false)

    @Test
    fun aPointFindsItsStep() {
        // Each cell is 100 wide.
        assertEquals(0, grid.stepAt(5f, 5f))
        assertEquals(1, grid.stepAt(115f, 5f))
        assertEquals(4, grid.stepAt(5f, 65f))
        assertNull("In a gap", grid.stepAt(105f, 5f))
        assertNull("Between rows", grid.stepAt(5f, 55f))
        assertNull("Past the last step", grid.stepAt(425f, 65f))
        assertNull("Outside", grid.stepAt(-1f, 5f))
    }

    @Test
    fun rightToLeftCountsFromTheRight() {
        val mirrored = grid.copy(rightToLeft = true)

        assertEquals(0, mirrored.stepAt(425f, 5f))
        assertEquals(3, mirrored.stepAt(5f, 5f))
    }

    @Test
    fun aTappedRhythmBecomesSteps() {
        val take = TapTake()
        take.press(1_000)
        take.lift(1_200, stepMillis = 100)
        take.press(1_400)
        take.lift(1_500, stepMillis = 100)

        assertEquals(listOf(2, 2, 0, 0, 2, 0), take.finish(1_600, length = 6, stepMillis = 100, strength = 2))
        assertEquals(false, take.recording)
    }

    @Test
    fun aQuickTapStillCounts() {
        val take = TapTake()
        take.press(0)
        take.lift(1, stepMillis = 100)

        assertEquals(listOf(3, 0), take.finish(200, length = 2, stepMillis = 100, strength = 3))
    }

    @Test
    fun aFingerStillDownCountsToTheEnd() {
        val take = TapTake()
        take.press(0)

        assertEquals(listOf(1, 1, 1), take.finish(300, length = 3, stepMillis = 100, strength = 1))
    }

    @Test
    fun aCancelledTakeIsForgotten() {
        val take = TapTake()
        take.press(0)
        take.cancel()
        take.lift(50, stepMillis = 100)

        assertEquals(listOf(0, 0), take.finish(200, length = 2, stepMillis = 100, strength = 3))
    }
}
