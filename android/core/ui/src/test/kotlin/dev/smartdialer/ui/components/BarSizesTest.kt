package dev.smartdialer.ui.components

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class BarSizesTest {
    @Test
    fun theUsualFontKeepsTheUsualHeightsAndOneLine() {
        assertEquals(BarSizes(1, 64.dp, 64.dp), barSizes(64.dp, 64.dp, 28.dp, 1f, large = false))
        assertEquals(BarSizes(1, 64.dp, 120.dp), barSizes(64.dp, 120.dp, 44.dp, 1f, large = true))
        assertEquals(BarSizes(1, 52.dp, 88.dp), barSizes(52.dp, 88.dp, 32.dp, 1f, large = true))
    }

    @Test
    fun aLargeFontGivesTheTitleTwoLinesAndRoomForThem() {
        assertEquals(BarSizes(2, 64.dp, 84.dp), barSizes(64.dp, 64.dp, 40.dp, 2f, large = false))
        assertEquals(BarSizes(2, 64.dp, 188.dp), barSizes(64.dp, 120.dp, 60.dp, 2f, large = true))
    }
}
