package dev.smartdialer

import androidx.compose.ui.unit.IntRect
import dev.smartdialer.ui.fold.Hinge
import dev.smartdialer.ui.fold.splitAround
import dev.smartdialer.ui.nav.Page
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PaneBoundsTest {
    private val area = IntRect(0, 0, 1800, 1600)
    private val book = Hinge(IntRect(990, 0, 1010, 1600), vertical = true)
    private val tabletop = Hinge(IntRect(0, 790, 1800, 810), vertical = false)

    private fun bounds(
        panes: Int,
        hinge: Hinge? = null,
        rightToLeft: Boolean = false,
        ownsHinge: Boolean = false,
        smallest: Int = 400,
    ) = paneBounds(
        width = area.width,
        height = area.height,
        panes = panes,
        listWidth = 700,
        gap = 60,
        rightToLeft = rightToLeft,
        split = splitAround(area, hinge, 30, rightToLeft),
        smallest = smallest,
        ownsHinge = ownsHinge,
    )

    @Test
    fun withoutAHingeOnePaneFillsTheArea() {
        assertEquals(listOf(area), bounds(1))
    }

    @Test
    fun withoutAHingeTheListStandsAtTheStart() {
        assertEquals(listOf(IntRect(0, 0, 700, 1600), IntRect(760, 0, 1800, 1600)), bounds(2))
        assertEquals(
            listOf(IntRect(1100, 0, 1800, 1600), IntRect(0, 0, 1040, 1600)),
            bounds(2, rightToLeft = true),
        )
    }

    @Test
    fun heldLikeABookTheTwoPanesEndAtTheHinge() {
        assertEquals(listOf(IntRect(0, 0, 960, 1600), IntRect(1040, 0, 1800, 1600)), bounds(2, book))
        assertEquals(
            listOf(IntRect(1040, 0, 1800, 1600), IntRect(0, 0, 960, 1600)),
            bounds(2, book, rightToLeft = true),
        )
    }

    @Test
    fun standingHalfOpenTheListIsAboveTheDetail() {
        assertEquals(listOf(IntRect(0, 0, 1800, 760), IntRect(0, 840, 1800, 1600)), bounds(2, tabletop))
    }

    @Test
    fun onePageStaysOnOneSideOfTheHinge() {
        assertEquals(listOf(IntRect(0, 0, 960, 1600)), bounds(1, book))
        assertEquals(listOf(IntRect(0, 0, 1800, 760)), bounds(1, tabletop))
    }

    @Test
    fun aPageThatArrangesItselfKeepsTheWholeArea() {
        assertEquals(listOf(area), bounds(1, book, ownsHinge = true))
        assertEquals(listOf(area), bounds(1, tabletop, ownsHinge = true))
    }

    @Test
    fun whenASideIsTooSmallBothPanesShareTheLargerOne() {
        val shared = bounds(2, book, smallest = 800)
        assertEquals(listOf(IntRect(0, 0, 450, 1600), IntRect(510, 0, 960, 1600)), shared)
    }

    @Test
    fun onlyCallPagesArrangeThemselves() {
        assertTrue(Page.entries.filter { it.arrangesAroundHinge }.all { it.area == Page.InCall.area })
    }
}
