package dev.smartdialer.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class SegmentPlaceTest {
    @Test
    fun onlyTheEndsOfAGroupAreRound() {
        assertEquals(SegmentPlace(ListOuterCorner, ListInnerCorner, ListGap), segmentPlace(0, 3))
        assertEquals(SegmentPlace(ListInnerCorner, ListInnerCorner, ListGap), segmentPlace(1, 3))
        assertEquals(SegmentPlace(ListInnerCorner, ListOuterCorner, ListGroupSpacing), segmentPlace(2, 3))
    }

    @Test
    fun anItemOnItsOwnIsRoundAllRound() {
        assertEquals(SegmentPlace(ListOuterCorner, ListOuterCorner, ListGroupSpacing), segmentPlace(0, 1))
    }
}
