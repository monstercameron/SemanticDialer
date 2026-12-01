package dev.smartdialer.feature.places

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import dev.smartdialer.domain.location.LocationProblem
import dev.smartdialer.model.GeoPoint
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.PlaceKind
import dev.smartdialer.model.RegionCode

internal const val MIN_RADIUS = 100
internal const val MAX_RADIUS = 1000
internal const val RADIUS_STEP = 50

/** A place as it is being edited. */
@Immutable
internal data class PlaceDraft(
    val name: String = "",
    val kind: PlaceKind = PlaceKind.Other,
    val region: RegionCode? = null,
    val tag: String = "",
    val radiusMeters: Int = 200,
    val neverRecord: Boolean = false,
    val center: GeoPoint? = null,
) {
    /** The place to save under [id]. */
    fun toPlace(id: PlaceId) = Place(id, name.trim(), kind, region, center, radiusMeters, neverRecord, tag.trim())

    companion object {
        fun of(place: Place) = PlaceDraft(
            name = place.name,
            kind = place.kind,
            region = place.region,
            tag = place.tag,
            radiusMeters = place.radiusMeters,
            neverRecord = place.neverRecord,
            center = place.center,
        )
    }
}

/** How "Use my current location" went. */
internal sealed interface LocationStatus {
    data object Idle : LocationStatus

    data object Reading : LocationStatus

    /** The draft now has the position, which the phone gave as within [accuracyMeters]. */
    data class Taken(val accuracyMeters: Int) : LocationStatus

    data class Failed(val problem: LocationProblem) : LocationStatus

    /** Only approximate location is allowed, which is too coarse for the middle of a place. */
    data object NeedsPrecise : LocationStatus

    /** The position is only good to [accuracyMeters], which is too coarse to save. */
    data class TooRough(val accuracyMeters: Int) : LocationStatus
}

// Keeping a draft through process death, in the page's saved state.

private const val EDITED = "draft.edited"
private const val NAME = "draft.name"
private const val KIND = "draft.kind"
private const val REGION = "draft.region"
private const val TAG = "draft.tag"
private const val RADIUS = "draft.radius"
private const val NEVER_RECORD = "draft.neverRecord"
private const val LATITUDE = "draft.latitude"
private const val LONGITUDE = "draft.longitude"

/** Saves [draft], or forgets the saved one when it is null. */
internal fun SavedStateHandle.writeDraft(draft: PlaceDraft?) {
    this[EDITED] = draft != null
    this[NAME] = draft?.name
    this[KIND] = draft?.kind?.name
    this[REGION] = draft?.region?.value
    this[TAG] = draft?.tag
    this[RADIUS] = draft?.radiusMeters
    this[NEVER_RECORD] = draft?.neverRecord
    this[LATITUDE] = draft?.center?.latitude
    this[LONGITUDE] = draft?.center?.longitude
}

/** The saved draft, or null when nothing was being edited. */
internal fun SavedStateHandle.readDraft(): PlaceDraft? {
    if (get<Boolean>(EDITED) != true) return null
    val latitude = get<Double>(LATITUDE)
    val longitude = get<Double>(LONGITUDE)
    val blank = PlaceDraft()
    return PlaceDraft(
        name = get<String>(NAME).orEmpty(),
        kind = PlaceKind.entries.firstOrNull { it.name == get<String>(KIND) } ?: blank.kind,
        region = get<String>(REGION)?.let(::RegionCode),
        tag = get<String>(TAG).orEmpty(),
        radiusMeters = get<Int>(RADIUS) ?: blank.radiusMeters,
        neverRecord = get<Boolean>(NEVER_RECORD) == true,
        center = if (latitude != null && longitude != null) GeoPoint(latitude, longitude) else null,
    )
}
