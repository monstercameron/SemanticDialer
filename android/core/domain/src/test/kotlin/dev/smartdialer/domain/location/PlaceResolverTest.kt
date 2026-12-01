package dev.smartdialer.domain.location

import dev.smartdialer.model.GeoPoint
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.PlaceSettings
import dev.smartdialer.model.PlaceTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Duration

/** Meters north of the equator at longitude zero, as degrees. */
private fun north(meters: Double) = GeoPoint(meters / 111_195.08, 0.0)

class PlaceResolverTest {
    private val resolver = PlaceResolver()

    private fun place(id: String, at: Double? = 0.0, radius: Int = 200, never: Boolean = false) =
        Place(PlaceId(id), "$id name", center = at?.let(::north), radiusMeters = radius, neverRecord = never)

    private val home = place("home")

    private fun fix(
        at: Double,
        accuracy: Double? = 10.0,
        age: Duration = Duration.ZERO,
        precision: LocationPrecision = LocationPrecision.Precise,
    ) = FixResult.Fix(LocationFix(north(at), accuracy, age, precision))

    private fun resolve(reading: FixResult, vararg places: Place, memory: PlaceMemory = PlaceMemory()) =
        resolver.resolve(places.toList(), reading, memory)

    private val heldHome = PlaceMemory(setOf(home.id))

    @Test
    fun measuresDistance() {
        assertEquals(0.0, distanceMeters(north(0.0), north(0.0)), 0.0)
        assertEquals(1_000.0, distanceMeters(north(0.0), north(1_000.0)), 0.5)
        // One degree of longitude at 60 degrees north is half of one at the equator.
        assertEquals(55_597.0, distanceMeters(GeoPoint(60.0, 10.0), GeoPoint(60.0, 11.0)), 10.0)
        // Across the date line is the short way.
        assertEquals(222.4, distanceMeters(GeoPoint(0.0, 179.999), GeoPoint(0.0, -179.999)), 0.5)
        assertEquals(20_015_114.0, distanceMeters(GeoPoint(0.0, 0.0), GeoPoint(0.0, 180.0)), 10.0)
    }

    @Test
    fun insideNeedsTheWholeWidenedAccuracyWithinTheRadius() {
        assertEquals(PlaceResolution.Certain(listOf(home), home), resolve(fix(170.0), home).resolution)
        assertEquals(PlaceResolution.Uncertain(emptyList(), listOf(home)), resolve(fix(190.0), home).resolution)
        assertEquals(PlaceResolution.Uncertain(emptyList(), listOf(home)), resolve(fix(215.0), home).resolution)
        assertEquals(PlaceResolution.Certain(emptyList()), resolve(fix(230.0), home).resolution)
    }

    @Test
    fun poorAccuracyIsUncertainNearAndAwayFarOff() {
        assertEquals(PlaceResolution.Uncertain(emptyList(), listOf(home)), resolve(fix(0.0, 150.0), home).resolution)
        assertEquals(PlaceResolution.Certain(emptyList()), resolve(fix(5_000.0, 150.0), home).resolution)
    }

    @Test
    fun approximateLocationCannotFindASmallPlace() {
        fun approximate(at: Double) = fix(at, 100.0, precision = LocationPrecision.Approximate)
        assertEquals(PlaceResolution.Uncertain(emptyList(), listOf(home)), resolve(approximate(0.0), home).resolution)
        assertEquals(
            PlaceResolution.Uncertain(emptyList(), listOf(home)),
            resolve(approximate(4_100.0), home).resolution,
        )
        assertEquals(PlaceResolution.Certain(emptyList()), resolve(approximate(4_300.0), home).resolution)
        val town = place("town", radius = 6_000)
        assertEquals(PlaceResolution.Certain(listOf(town), town), resolve(approximate(0.0), town).resolution)
    }

    @Test
    fun anUnusablePositionIsUnavailable() {
        val rows = listOf(
            fix(0.0, age = Duration.ofMinutes(3)) to LocationProblem.Stale,
            fix(0.0, age = Duration.ofSeconds(-1)) to LocationProblem.Stale,
            fix(0.0, null) to LocationProblem.NoAccuracy,
            fix(0.0, 0.0) to LocationProblem.NoAccuracy,
            fix(0.0, -1.0) to LocationProblem.NoAccuracy,
            fix(0.0, Double.NaN) to LocationProblem.NoAccuracy,
            fix(0.0, Double.POSITIVE_INFINITY) to LocationProblem.NoAccuracy,
            FixResult.Failed(LocationProblem.PermissionDenied) to LocationProblem.PermissionDenied,
        )
        for ((reading, problem) in rows) {
            val resolved = resolve(reading, home, memory = heldHome)
            assertEquals(PlaceResolution.Unavailable(problem, listOf(home)), resolved.resolution)
            assertNull(resolved.resolution.tagged)
            assertEquals(heldHome, resolved.memory)
        }
        val limit = fix(0.0, age = Duration.ofMinutes(2))
        assertEquals(PlaceResolution.Certain(listOf(home), home), resolve(limit, home).resolution)
    }

    @Test
    fun overlappingPlacesAllCountAndTheSmallestTags() {
        val campus = place("campus", radius = 1_000)
        val desk = place("desk", radius = 100)
        val both = resolve(fix(0.0), campus, desk)
        assertEquals(PlaceResolution.Certain(listOf(campus, desk), desk), both.resolution)
        // Certain of the large one, unsure of the small one: the large one tags.
        val edge = resolve(fix(95.0), campus, desk)
        assertEquals(PlaceResolution.Uncertain(listOf(campus), listOf(desk), campus), edge.resolution)
    }

    @Test
    fun equalPlacesAreTaggedByDistance() {
        val a = place("a", at = 60.0)
        val b = place("b", at = 10.0)
        assertEquals(b, resolve(fix(0.0), a, b).resolution.tagged)
    }

    @Test
    fun aPlaceIsHeldUntilClearlyLeft() {
        val entered = resolve(fix(0.0), home)
        assertEquals(heldHome, entered.memory)
        // Just past the edge: still tagged, but no longer certain.
        val edge = resolve(fix(240.0), home, memory = entered.memory)
        assertEquals(PlaceResolution.Uncertain(emptyList(), listOf(home), home), edge.resolution)
        assertEquals(heldHome, edge.memory)
        // Past the margin with the position, but not with its accuracy: possible, no tag.
        val margin = resolve(fix(265.0), home, memory = edge.memory)
        assertEquals(PlaceResolution.Uncertain(emptyList(), listOf(home)), margin.resolution)
        assertEquals(heldHome, margin.memory)
        val left = resolve(fix(280.0), home, memory = margin.memory)
        assertEquals(PlaceResolution.Certain(emptyList()), left.resolution)
        assertEquals(PlaceMemory(), left.memory)
    }

    @Test
    fun theMarginDoesNotCountForAPlaceNotEntered() {
        val resolved = resolve(fix(240.0), home)
        assertEquals(PlaceResolution.Certain(emptyList()), resolved.resolution)
        // Being only possible does not start holding it either.
        assertEquals(PlaceMemory(), resolve(fix(200.0), home).memory)
    }

    @Test
    fun movingToAnotherPlaceKeepsTheOldOnePossibleAtFirst() {
        val cafe = place("cafe", at = 250.0, radius = 40)
        val resolved = resolve(fix(250.0), home, cafe, memory = heldHome)
        assertEquals(PlaceResolution.Uncertain(listOf(cafe), listOf(home), cafe), resolved.resolution)
    }

    @Test
    fun withoutAnyLocatedPlaceNoPositionIsNeeded() {
        val failed = FixResult.Failed(LocationProblem.PermissionDenied)
        assertEquals(PlaceResolution.Certain(emptyList()), resolve(failed).resolution)
        assertEquals(PlaceResolution.Certain(emptyList()), resolve(failed, place("x", at = null)).resolution)
    }

    @Test
    fun aNeverRecordPlaceWithoutALocationIsNeverRuledOut() {
        val secret = place("secret", at = null, never = true)
        val alone = resolve(fix(0.0), secret)
        assertEquals(PlaceResolution.Uncertain(emptyList(), listOf(secret)), alone.resolution)
        val athome = resolve(fix(0.0), home, secret)
        assertEquals(PlaceResolution.Uncertain(listOf(home), listOf(secret), home), athome.resolution)
    }

    @Test
    fun theTagIsTheNameAndOnlyWhenTaggingIsOn() {
        val certain = PlaceResolution.Certain(listOf(home), home)
        assertEquals(PlaceTag(home.id, "home name"), placeTag(certain, PlaceSettings()))
        assertNull(placeTag(certain, PlaceSettings(tagging = false)))
        assertNull(placeTag(PlaceResolution.Unavailable(LocationProblem.NoFix, listOf(home)), PlaceSettings()))
        assertNull(placeTag(PlaceResolution.Certain(emptyList()), PlaceSettings()))
    }

    @Test
    fun aPositionDoesNotPrintItsCoordinates() {
        val text = LocationFix(GeoPoint(12.5, 45.25), 3.0, Duration.ZERO, LocationPrecision.Precise).toString()
        assertFalse(text.contains("12.5") || text.contains("45.25"))
    }
}
