package dev.smartdialer.model

/** A point on the Earth, in degrees. */
data class GeoPoint(val latitude: Double, val longitude: Double) {
    init {
        require(latitude in -90.0..90.0) { "Latitude must be between -90 and 90." }
        require(longitude in -180.0..180.0) { "Longitude must be between -180 and 180." }
    }
}

/** What sort of place it is, which picks its icon. */
enum class PlaceKind { Home, Work, Gym, School, Hospital, Flight, Travel, Other }

/** A place the user saved, used to tag calls and to apply recording rules. */
data class Place(
    val id: PlaceId,
    val name: String,
    val kind: PlaceKind = PlaceKind.Other,
    /** The state or country it is in, or null when not known. */
    val region: RegionCode? = null,
    /** Its middle, or null for a place with no location yet. */
    val center: GeoPoint? = null,
    val radiusMeters: Int = 200,
    /** Calls made here are never recorded. */
    val neverRecord: Boolean = false,
    /** A tag added to calls made here. Empty for none. */
    val tag: String = "",
) {
    init {
        require(radiusMeters > 0) { "A place needs a positive radius." }
    }
}

/** Choices about place tags. */
data class PlaceSettings(
    val tagging: Boolean = true,
    /** The place the user says they are at, used while the phone's location is not read. */
    val chosenPlace: PlaceId? = null,
)
