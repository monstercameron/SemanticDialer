package dev.smartdialer.domain.location

import dev.smartdialer.model.GeoPoint
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

private const val EARTH_RADIUS_METERS = 6_371_008.8

/**
 * The distance over the ground between two points, taking the Earth as a sphere. It is within about
 * half a percent, which is far less than the uncertainty of a phone's position at the size of a place.
 */
fun distanceMeters(from: GeoPoint, to: GeoPoint): Double {
    fun haversine(radians: Double) = sin(radians / 2).let { it * it }
    val fromLatitude = Math.toRadians(from.latitude)
    val toLatitude = Math.toRadians(to.latitude)
    val h = haversine(toLatitude - fromLatitude) +
        cos(fromLatitude) * cos(toLatitude) * haversine(Math.toRadians(to.longitude - from.longitude))
    return 2 * EARTH_RADIUS_METERS * asin(min(1.0, sqrt(h)))
}
