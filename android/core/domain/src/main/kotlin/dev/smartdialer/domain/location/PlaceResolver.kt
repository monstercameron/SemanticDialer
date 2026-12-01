package dev.smartdialer.domain.location

import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import java.time.Duration

/** The numbers behind the decision. These are choices, not facts, and none was tried on a phone. */
data class ResolutionPolicy(
    /** An older position is not used. */
    val maxFixAge: Duration = Duration.ofMinutes(2),
    /** The reported accuracy is widened this many times. It is only a 68% radius. */
    val accuracyFactor: Double = 2.0,
    /** How far past its edge a place the user was in is still held on to. */
    val exitMarginMeters: Double = 50.0,
    /**
     * Approximate location is taken to be no better than this, whatever it reports. Android describes
     * it as accurate to within about 3 square kilometers.
     */
    val approximateAccuracyMeters: Double = 2_000.0,
) {
    init {
        require(!maxFixAge.isNegative && !maxFixAge.isZero) { "A position needs some time to be usable." }
        require(accuracyFactor >= 1.0) { "The accuracy may not be narrowed." }
        require(exitMarginMeters >= 0 && approximateAccuracyMeters > 0) { "Distances cannot be negative." }
    }
}

/** Which saved places the user is at, as far as can be told. */
sealed interface PlaceResolution {
    /** The place whose name tags a call, or null for none. */
    val tagged: Place?

    /** The user is at all of [places] and at no other saved place. Empty: away from all of them. */
    data class Certain(val places: List<Place>, override val tagged: Place? = null) : PlaceResolution

    /** The user is at [inside], and may or may not be at [possible], which is never empty. */
    data class Uncertain(val inside: List<Place>, val possible: List<Place>, override val tagged: Place? = null) :
        PlaceResolution

    /** Nothing is known now, so the user may be at any of the [saved] places or somewhere else. */
    data class Unavailable(val problem: LocationProblem, val saved: List<Place> = emptyList()) : PlaceResolution {
        override val tagged: Place? get() = null
    }
}

/** What is carried from one resolution to the next: the places the user was found inside and not seen to leave. */
data class PlaceMemory(val held: Set<PlaceId> = emptySet())

data class Resolved(val resolution: PlaceResolution, val memory: PlaceMemory)

/**
 * Compares a position with the saved places. Pure: the same inputs give the same answer.
 *
 * With `d` the distance to a place's middle, `r` its radius and `a` the widened accuracy:
 * - inside, when `d + a <= r`;
 * - possible, when not inside but `d - a <= r`;
 * - otherwise away.
 *
 * Hysteresis: a place the user was inside is held until `d - a` passes `r` plus the exit margin.
 * While held and not inside it is only possible, so holding never makes a place certain. It still
 * tags calls while the position itself is within the margin.
 *
 * A place without a location cannot be detected. If it is a never-record place it can then never be
 * ruled out, so it is always possible; give such a place a location.
 */
class PlaceResolver(private val policy: ResolutionPolicy = ResolutionPolicy()) {
    fun resolve(places: List<Place>, reading: FixResult, memory: PlaceMemory = PlaceMemory()): Resolved {
        val undetectable = places.filter { it.center == null && it.neverRecord }
        // With nothing to compare with, no position is needed.
        if (places.none { it.center != null }) {
            val resolution = if (undetectable.isEmpty()) {
                PlaceResolution.Certain(emptyList())
            } else {
                PlaceResolution.Uncertain(emptyList(), undetectable)
            }
            return Resolved(resolution, PlaceMemory())
        }
        fun unavailable(problem: LocationProblem) = Resolved(PlaceResolution.Unavailable(problem, places), memory)

        val fix = when (reading) {
            is FixResult.Failed -> return unavailable(reading.problem)
            is FixResult.Fix -> reading.fix
        }
        if (fix.age.isNegative || fix.age > policy.maxFixAge) return unavailable(LocationProblem.Stale)
        val reported = fix.accuracyMeters?.takeIf { it.isFinite() && it > 0 }
            ?: return unavailable(LocationProblem.NoAccuracy)
        val floor = if (fix.precision == LocationPrecision.Approximate) policy.approximateAccuracyMeters else 0.0
        val accuracy = maxOf(reported, floor) * policy.accuracyFactor

        class Seen(val place: Place, val distance: Double, val inside: Boolean, val held: Boolean)

        val near = places.mapNotNull { place ->
            val center = place.center ?: return@mapNotNull null
            val distance = distanceMeters(fix.point, center)
            val wasHeld = place.id in memory.held
            val reach = place.radiusMeters + if (wasHeld) policy.exitMarginMeters else 0.0
            if (distance - accuracy > reach) return@mapNotNull null
            val inside = distance + accuracy <= place.radiusMeters
            Seen(place, distance, inside, held = inside || wasHeld)
        }
        val inside = near.filter { it.inside }.map { it.place }
        val possible = near.filterNot { it.inside }.map { it.place } + undetectable
        // The smallest place says the most; after that the nearest.
        val tagged = near
            .filter { it.inside || (it.held && it.distance <= it.place.radiusMeters + policy.exitMarginMeters) }
            .minWithOrNull(compareBy<Seen>({ it.place.radiusMeters }, { it.distance }, { it.place.id.value }))
            ?.place
        val resolution = if (possible.isEmpty()) {
            PlaceResolution.Certain(inside, tagged)
        } else {
            PlaceResolution.Uncertain(inside, possible, tagged)
        }
        return Resolved(resolution, PlaceMemory(near.filter { it.held }.map { it.place.id }.toSet()))
    }
}
