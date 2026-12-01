package dev.smartdialer.domain.location

import dev.smartdialer.domain.recording.Reading
import dev.smartdialer.model.GeoPoint
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.RegionCode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration

class CurrentPlaceTest {
    private class FakeSource(var answer: () -> FixResult) : LocationSource {
        var asked = 0

        override fun access() = LocationAccess(LocationPrecision.Precise)

        override suspend fun currentFix(): FixResult {
            asked++
            return answer()
        }
    }

    private val home = Place(PlaceId("home"), "Home", center = GeoPoint(0.0, 0.0))
    private val saved = Reading.Value(listOf(home))

    private fun at(latitude: Double) = FixResult.Fix(
        LocationFix(GeoPoint(latitude, 0.0), 10.0, Duration.ZERO, LocationPrecision.Precise),
    )

    @Test
    fun remembersThePlaceBetweenQuestions() = runTest {
        val source = FakeSource { at(0.0) }
        val current = CurrentPlace(source)
        assertEquals(PlaceResolution.Certain(listOf(home), home), current.find(saved).resolution)
        // About 233 m north: past the edge, within the margin.
        source.answer = { at(0.0021) }
        assertEquals(PlaceResolution.Uncertain(emptyList(), listOf(home), home), current.find(saved).resolution)
    }

    @Test
    fun asksForNoPositionWithoutAPlaceToCompare() = runTest {
        val source = FakeSource { error("not asked") }
        val finding = CurrentPlace(source).find(Reading.Value(emptyList()))
        assertEquals(PlaceResolution.Certain(emptyList()), finding.resolution)
        assertEquals(0, source.asked)
    }

    @Test
    fun failuresAreResults() = runTest {
        val broken = CurrentPlace(FakeSource { error("broken") }, { error("broken") })
        assertEquals(
            PlaceFinding(PlaceResolution.Unavailable(LocationProblem.Failed, listOf(home))),
            broken.find(saved),
        )
        val source = FakeSource { at(0.0) }
        val unreadable = CurrentPlace(source).find(Reading.Unreadable)
        assertEquals(PlaceResolution.Unavailable(LocationProblem.PlacesUnreadable), unreadable.resolution)
        assertEquals(0, source.asked)
    }

    @Test
    fun theGuessIsKeptApartAndPendingKnowsNothing() = runTest {
        val guess = RegionGuess(RegionCode("DE"), GuessSource.MobileNetwork)
        val current = CurrentPlace(FakeSource { at(0.0) }, { guess })
        assertEquals(guess, current.find(saved).guess)
        assertEquals(
            PlaceResolution.Unavailable(LocationProblem.NotYetAsked, listOf(home)),
            current.pending(saved).resolution,
        )
    }
}
