package dev.smartdialer.ui.fold

import androidx.compose.ui.unit.IntRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FoldGeometryTest {
    private val window = IntRect(0, 0, 2000, 1800)

    /** A crease without width down the middle, as on a phone held like a book. */
    private val crease = Hinge(IntRect(1000, 0, 1000, 1800), vertical = true)

    /** A hinge 40 pixels high across the middle, as on a phone standing half open. */
    private val across = Hinge(IntRect(0, 880, 2000, 920), vertical = false)

    @Test
    fun anElementToldItsExactSizeFillsOnlyTheLargerSide() {
        // Both limits are the whole width, as after fillMaxWidth: the content gets the part, not 2000.
        assertEquals(Span(988, 988), narrowedTo(Span(2000, 2000), 988))
    }

    @Test
    fun aMinimumIsNeverRaisedSoABarsItemsStayNarrow() {
        assertEquals(Span(0, 988), narrowedTo(Span(0, 2000), 988))
        assertEquals(Span(500, 988), narrowedTo(Span(500, 2000), 988))
        assertEquals(Span(988, 988), narrowedTo(Span(1500, 2000), 988))
    }

    @Test
    fun aLargerPartThanTheLimitChangesNothing() {
        assertEquals(Span(0, 600), narrowedTo(Span(0, 600), 988))
        assertEquals(Span(600, 600), narrowedTo(Span(600, 600), 988))
    }

    @Test
    fun noUpperLimitLeavesTheSpanAlone() {
        val open = Span(0, Int.MAX_VALUE)
        assertEquals(open, narrowedTo(open, 988))
    }

    @Test
    fun aFlatFoldIsNoHinge() {
        assertNull(hingeOf(crease.bounds, vertical = true, separating = false, occluding = false))
    }

    @Test
    fun aSeparatingOrHidingFoldIsAHinge() {
        assertEquals(crease, hingeOf(crease.bounds, vertical = true, separating = true, occluding = false))
        assertEquals(across, hingeOf(across.bounds, vertical = false, separating = false, occluding = true))
    }

    @Test
    fun withoutAHingeNothingIsDivided() {
        assertNull(splitAround(window, null, 30))
    }

    @Test
    fun aVerticalCreaseLeavesTheClearanceOnEachSide() {
        val split = splitAround(window, crease, 30)!!
        assertTrue(split.vertical)
        assertEquals(IntRect(0, 0, 970, 1800), split.start)
        assertEquals(IntRect(1030, 0, 2000, 1800), split.end)
    }

    @Test
    fun rightToLeftStartsOnTheRight() {
        val split = splitAround(window, crease, 30, rightToLeft = true)!!
        assertEquals(IntRect(1030, 0, 2000, 1800), split.start)
        assertEquals(IntRect(0, 0, 970, 1800), split.end)
    }

    @Test
    fun aHorizontalHingeIsLeftFreeOverItsWholeHeight() {
        val split = splitAround(window, across, 30)!!
        assertFalse(split.vertical)
        assertEquals(IntRect(0, 0, 2000, 850), split.start)
        assertEquals(IntRect(0, 950, 2000, 1800), split.end)
        // Reading right to left does not turn the page upside down.
        assertEquals(split, splitAround(window, across, 30, rightToLeft = true))
    }

    @Test
    fun thePartsAreCountedFromTheAreasOwnCorner() {
        val area = IntRect(200, 100, 1900, 1700)
        assertEquals(IntRect(0, 0, 770, 1600), splitAround(area, crease, 30)!!.start)
        assertEquals(IntRect(830, 0, 1700, 1600), splitAround(area, crease, 30)!!.end)
        assertEquals(IntRect(0, 0, 1700, 750), splitAround(area, across, 30)!!.start)
        assertEquals(IntRect(0, 850, 1700, 1600), splitAround(area, across, 30)!!.end)
    }

    @Test
    fun anAreaBesideTheHingeIsNotDivided() {
        // Each of these ends or begins just where the clearance does.
        assertNull(splitAround(IntRect(0, 0, 970, 1800), crease, 30))
        assertNull(splitAround(IntRect(1030, 0, 2000, 1800), crease, 30))
        assertNull(splitAround(IntRect(0, 0, 2000, 850), across, 30))
        assertNull(splitAround(IntRect(0, 950, 2000, 1800), across, 30))
    }

    @Test
    fun aHingeThatDoesNotReachTheAreaIsIgnored() {
        val short = Hinge(IntRect(1000, 0, 1000, 500), vertical = true)
        assertNull(splitAround(IntRect(0, 600, 2000, 1800), short, 30))
    }

    @Test
    fun anEmptyAreaIsNotDivided() {
        assertNull(splitAround(IntRect(1000, 0, 1000, 1800), crease, 30))
    }

    @Test
    fun anAreaThatOnlyReachesIntoTheClearanceKeepsOneSide() {
        val split = splitAround(IntRect(0, 0, 990, 1800), crease, 30)!!
        assertEquals(IntRect(0, 0, 970, 1800), split.start)
        assertEquals(0, split.end.width)
        assertEquals(split.start, split.larger)
        assertFalse(split.fits(1))
    }

    @Test
    fun contentInOnePieceStaysAtTheStartUnlessTheEndIsClearlyLarger() {
        val even = splitAround(IntRect(0, 0, 2040, 1800), crease, 30)!!
        assertEquals(even.start, even.larger)
        // Beside a navigation rail the far side has much more room.
        val besideRail = splitAround(IntRect(250, 0, 2000, 1800), crease, 30)!!
        assertEquals(besideRail.end, besideRail.larger)
    }

    @Test
    fun twoBlocksGoOnTheTwoSides() {
        val split = splitAround(window, across, 30)!!
        assertEquals(split.start to split.end, split.places(minimum = 800))
    }

    @Test
    fun twoBlocksShareTheLargerSideWhenTheOtherIsTooSmall() {
        // A keyboard has left only a little below the hinge.
        val split = splitAround(IntRect(0, 0, 2000, 1050), across, 30)!!
        val (first, second) = split.places(minimum = 200)
        assertEquals(IntRect(0, 0, 2000, 340), first)
        assertEquals(IntRect(0, 340, 2000, 850), second)
    }
}
