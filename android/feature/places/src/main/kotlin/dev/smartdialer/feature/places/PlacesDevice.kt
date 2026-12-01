// What the places pages need from the phone, behind narrow interfaces that the app provides.

package dev.smartdialer.feature.places

import androidx.compose.runtime.staticCompositionLocalOf
import dev.smartdialer.domain.location.CurrentPlace
import dev.smartdialer.domain.location.FixResult
import dev.smartdialer.domain.location.LocationAccess
import dev.smartdialer.domain.location.LocationFix
import dev.smartdialer.domain.location.LocationPrecision
import dev.smartdialer.domain.location.LocationSource
import dev.smartdialer.model.GeoPoint
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import java.time.Duration

/**
 * The phone, as far as the places pages of the user's own data need it. The app makes one and
 * provides it through [LocalPlacesDevice]. Sample pages never use it.
 *
 * @property location Reads the position for "Use my current location".
 * @property currentPlace Says which saved places the user is at. Share one with whatever else asks,
 *   so that what it remembers carries over.
 * @property canSpeakNotice True only after a test on this phone proved that speech reaches the other
 *   person. Until the app has such a test, leave it false.
 */
class PlacesDevice(
    val location: LocationSource,
    val currentPlace: CurrentPlace = CurrentPlace(location),
    val canSpeakNotice: Flow<Boolean> = flowOf(false),
)

/** The app provides this around every page. Without it, real pages say that location cannot be read. */
val LocalPlacesDevice = staticCompositionLocalOf<PlacesDevice?> { null }

/**
 * Whether the recording notice can be spoken into a call. [preview] is only for sample pages, which
 * can pretend either way; it is null for a real phone, where this is not a choice.
 */
internal class NoticeSpeech(val canSpeak: Flow<Boolean>, val preview: ((Boolean) -> Unit)? = null)

/** The position sample pages pretend to be at. It is invented; the real location is never read. */
internal object SimulatedLocation : LocationSource {
    private const val LATITUDE = 30.2672
    private const val LONGITUDE = -97.7431
    private const val ACCURACY_METERS = 15.0

    override fun access() = LocationAccess(LocationPrecision.Precise)

    override suspend fun currentFix(): FixResult = FixResult.Fix(
        LocationFix(GeoPoint(LATITUDE, LONGITUDE), ACCURACY_METERS, Duration.ZERO, LocationPrecision.Precise),
    )
}
