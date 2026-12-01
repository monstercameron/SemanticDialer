package dev.smartdialer.feature.places

import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.location.LocationAccess
import dev.smartdialer.domain.location.LocationPrecision
import dev.smartdialer.domain.recording.Reading
import dev.smartdialer.model.GeoPoint
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BackgroundNeedTest {
    private val placed = Place(PlaceId("home"), "Home", center = GeoPoint(30.0, -97.0))
    private val places = Reading.Value(listOf(placed))
    private val none = LocationAccess(precision = null)
    private val inUse = LocationAccess(LocationPrecision.Precise)
    private val always = LocationAccess(LocationPrecision.Precise, background = true)

    private fun need(
        access: LocationAccess?,
        origin: DataOrigin = DataOrigin.Real,
        saved: Reading<List<Place>> = places,
    ) = backgroundNeed(origin, saved, access)

    @Test
    fun locationIsAskedBeforeAllTheTime() {
        assertEquals(BackgroundNeed.LocationFirst, need(none))
        assertEquals(BackgroundNeed.AllTheTime, need(inUse))
        assertNull(need(always))
    }

    @Test
    fun nothingIsAskedWhereItWouldNotBeUsed() {
        assertNull(need(inUse, origin = DataOrigin.Sample))
        assertNull(need(inUse, saved = Reading.Value(emptyList())))
        assertNull(need(inUse, saved = Reading.Value(listOf(placed.copy(center = null)))))
        assertNull(need(inUse, saved = Reading.Unreadable))
        assertNull(need(null))
    }
}
