// What a resolution is used for: the tag on a call, and the input of the recording rules.

package dev.smartdialer.domain.location

import dev.smartdialer.domain.recording.ConsentInput
import dev.smartdialer.domain.recording.Reading
import dev.smartdialer.domain.recording.RecordingRegions
import dev.smartdialer.domain.recording.Whereabouts
import dev.smartdialer.model.ConsentAction
import dev.smartdialer.model.GeoPoint
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.PlaceSettings
import dev.smartdialer.model.PlaceTag
import dev.smartdialer.model.RecordingRuleSettings
import java.util.Locale

/** The tag for a call made now: the place's name and id, never a position. Null when tagging is off. */
fun placeTag(resolution: PlaceResolution, settings: PlaceSettings): PlaceTag? =
    resolution.tagged?.takeIf { settings.tagging }?.let { PlaceTag(it.id, it.name) }

/**
 * The tag for a call made now: where the phone is, or, when that cannot be told, the place the user
 * says they are at. Null when tagging is off or neither names a place. [places] are the saved ones.
 */
fun callTag(resolution: PlaceResolution, settings: PlaceSettings, places: List<Place>): PlaceTag? =
    placeTag(resolution, settings) ?: places.firstOrNull { it.id == settings.chosenPlace }
        ?.takeIf { settings.tagging && resolution is PlaceResolution.Unavailable }
        ?.let { PlaceTag(it.id, it.name) }

/** Formats a GPS position to ~1m precision ("lat, lon") for display on calls and notes. */
fun formatGpsCoordinates(point: GeoPoint): String =
    String.format(Locale.US, "%.5f, %.5f", point.latitude, point.longitude)

/** Builds a [PlaceTag] directly from a live GPS coordinate fix. */
fun gpsPlaceTag(point: GeoPoint): PlaceTag {
    val coords = formatGpsCoordinates(point)
    return PlaceTag(
        place = PlaceId("gps:${coords.replace(" ", "")}"),
        name = coords,
    )
}

/**
 * The tag for a call made now: combines a matched saved place with the live GPS coordinates when
 * both are available, or falls back to the raw GPS coordinates anywhere else.
 */
fun gpsCallTag(
    resolution: PlaceResolution,
    fix: LocationFix?,
    settings: PlaceSettings,
    places: List<Place>,
): PlaceTag? {
    if (!settings.tagging) return null
    val named = callTag(resolution, settings, places)
    return when {
        named != null && fix != null -> PlaceTag(named.place, "${named.name} · ${formatGpsCoordinates(fix.point)}")
        named != null -> named
        fix != null -> gpsPlaceTag(fix.point)
        else -> null
    }
}

/**
 * Stands in the recording rules for "somewhere whose state or country is not known". It is not a
 * saved place: never save it or tag a call with it.
 */
val UNKNOWN_WHEREABOUTS = Place(PlaceId("location:unknown"), "Location not known")

/**
 * This input with the user's whereabouts taken from [resolution] and, if there is one, [guess].
 *
 * Only a position that puts the user for certain inside saved places, each with a state or country,
 * is taken as it is. Anything else adds an unknown region to every place that cannot be ruled out,
 * and holds the user to the strictest of their recording choices. The second part is needed because
 * an unknown whereabouts also stops the area code of a number being read, which could otherwise swap
 * a stricter choice for a looser one. So not knowing never loosens the outcome.
 *
 * A guessed country that none of the certain places is in is added in the same cautious way.
 * Whereabouts that were already unreadable stay so.
 */
fun ConsentInput.located(resolution: PlaceResolution, guess: RegionGuess? = null): ConsentInput {
    if (whereabouts is Reading.Unreadable) return this
    val places = when (resolution) {
        is PlaceResolution.Certain -> resolution.places

        is PlaceResolution.Uncertain -> resolution.inside + resolution.possible

        is PlaceResolution.Unavailable -> {
            if (resolution.problem == LocationProblem.PlacesUnreadable) return copy(whereabouts = Reading.Unreadable)
            resolution.saved
        }
    }
    val known = resolution is PlaceResolution.Certain && places.isNotEmpty() && places.all { it.region != null }
    val guessFits = guess == null ||
        places.any { RecordingRegions.countryOf(it.region) == RecordingRegions.countryOf(guess.country) }
    if (known && guessFits) return copy(whereabouts = Reading.Value(Whereabouts(places)))

    val judged = if (known) places else places + UNKNOWN_WHEREABOUTS
    return copy(
        whereabouts = Reading.Value(Whereabouts(judged, guess?.country)),
        settings = when (val saved = settings) {
            is Reading.Value -> Reading.Value(saved.value.strictest())
            Reading.Unreadable -> saved
        },
    )
}

/** The choices with the strictest of them used wherever a notice is the least that is needed. */
private fun RecordingRuleSettings.strictest(): RecordingRuleSettings {
    val off = ConsentAction.Off in listOf(oneParty, everyone, unknown)
    val action = if (off) ConsentAction.Off else ConsentAction.Announce
    return copy(everyone = action, unknown = action)
}
