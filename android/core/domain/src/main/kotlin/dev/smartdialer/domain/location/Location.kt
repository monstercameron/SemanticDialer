package dev.smartdialer.domain.location

import dev.smartdialer.model.GeoPoint
import dev.smartdialer.model.RegionCode
import java.time.Duration

/** How exact the location the user allows is. */
enum class LocationPrecision { Precise, Approximate }

/** What the user has allowed. */
data class LocationAccess(
    /** Null when location is not allowed at all. */
    val precision: LocationPrecision?,
    /** Allowed all the time, which is needed to read it with no screen of the app showing. */
    val background: Boolean = false,
)

/** One reading of where the phone is. It is used and dropped: never saved, never logged. */
data class LocationFix(
    val point: GeoPoint,
    /** The radius the phone gives, at 68% confidence, or null when it gives none. */
    val accuracyMeters: Double?,
    /** How old the reading was when it was handed over. */
    val age: Duration,
    val precision: LocationPrecision,
) {
    /** Leaves the coordinates out, so that they cannot reach a log by accident. */
    override fun toString(): String = "LocationFix(accuracyMeters=$accuracyMeters, age=$age, precision=$precision)"
}

/** Why it is not known which saved places the user is at. */
enum class LocationProblem {
    /** Nothing has been asked yet. */
    NotYetAsked,
    PermissionDenied,

    /** Location is switched off on the phone. */
    LocationOff,

    /** No source of location that the app may use is switched on. */
    NoProvider,

    /** The phone gave no position in time. In the background this also happens without permission for it. */
    NoFix,

    /** The position was too old. */
    Stale,

    /** The position came without a usable accuracy. */
    NoAccuracy,
    Failed,

    /** The saved places could not be read. */
    PlacesUnreadable,
}

/** The answer to asking for the position. */
sealed interface FixResult {
    data class Fix(val fix: LocationFix) : FixResult

    data class Failed(val problem: LocationProblem) : FixResult
}

/** The phone's own location. Nothing in it throws because something is missing. */
interface LocationSource {
    /** What is allowed now. The user can change it at any time. */
    fun access(): LocationAccess

    /** One current position, within a time limit. */
    suspend fun currentFix(): FixResult
}

/** Where a [RegionGuess] came from. */
enum class GuessSource {
    /** The country of the mobile network the phone is registered with, or hears nearby. */
    MobileNetwork,
}

/**
 * An automatic guess, found without the internet, of the country the phone is in. It is never a fact
 * and never a state: show it as a guess. The state or country of a saved place is the one the user
 * picked. For recording rules a guess can only add to what is judged.
 */
data class RegionGuess(val country: RegionCode, val source: GuessSource)

/** Guesses the country from what the phone already knows. */
fun interface CountryGuesser {
    /** Null when there is nothing to guess from. */
    fun guess(): RegionGuess?

    companion object {
        val None = CountryGuesser { null }
    }
}
