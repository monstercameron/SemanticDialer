package dev.smartdialer.places

import dev.smartdialer.domain.location.CurrentPlace
import dev.smartdialer.domain.location.FixResult
import dev.smartdialer.domain.location.LocationAccess
import dev.smartdialer.domain.location.LocationFix
import dev.smartdialer.domain.location.LocationPrecision
import dev.smartdialer.domain.location.LocationSource
import dev.smartdialer.domain.recording.Reading
import dev.smartdialer.model.GeoPoint
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.PlaceSettings
import dev.smartdialer.recording.findCallTag
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Duration

class GpsCallTagTest {
    private val point = GeoPoint(26.12244, -80.13731)
    private val fakeSource = object : LocationSource {
        override fun access() = LocationAccess(LocationPrecision.Precise, background = true)
        override suspend fun currentFix(): FixResult = FixResult.Fix(
            LocationFix(point, accuracyMeters = 10.0, age = Duration.ZERO, precision = LocationPrecision.Precise),
        )
    }

    @Test
    fun attachesRawGpsCoordinatesWhenNoSavedPlacesExist() = runTest {
        val tag = findCallTag(CurrentPlace(fakeSource), Reading.Value(emptyList()), PlaceSettings(tagging = true))
        assertEquals("26.12244, -80.13731", tag?.name)
    }

    @Test
    fun attachesNamedPlacePlusGpsCoordinatesWhenInsideSavedPlace() = runTest {
        val home = Place(PlaceId("home"), "Home", center = point, radiusMeters = 100)
        val tag = findCallTag(CurrentPlace(fakeSource), Reading.Value(listOf(home)), PlaceSettings(tagging = true))
        assertEquals("Home · 26.12244, -80.13731", tag?.name)
    }

    @Test
    fun respectsTaggingOffSetting() = runTest {
        val tag = findCallTag(CurrentPlace(fakeSource), Reading.Value(emptyList()), PlaceSettings(tagging = false))
        assertNull(tag)
    }
}
