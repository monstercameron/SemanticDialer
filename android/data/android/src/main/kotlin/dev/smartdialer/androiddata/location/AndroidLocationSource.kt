/*
 * The phone's location, through Android's LocationManager.
 *
 * What Android allows during a call (read 2026-12-01; not tried on a phone):
 * - Location is "in the foreground" only while an activity of the app is visible, or while the app
 *   runs a foreground service, which from Android 10 must have the type `location`. All else is
 *   background. A bound InCallService is not named as either, so count a call with no screen of the
 *   app showing as background.
 *   https://developer.android.com/develop/sensors-and-location/location/permissions
 * - Background reading needs ACCESS_BACKGROUND_LOCATION. It is asked for after, and apart from, the
 *   foreground permissions, and from Android 11 the user grants it on a settings page ("Allow all
 *   the time"). With only approximate location allowed, background location is approximate too.
 *   https://developer.android.com/develop/sensors-and-location/location/permissions/background
 * - A `location` foreground service needs FOREGROUND_SERVICE_LOCATION, a location permission and
 *   location switched on, and cannot be created from the background without
 *   ACCESS_BACKGROUND_LOCATION. The `phoneCall` type is a different one. This module has no service.
 *   https://developer.android.com/develop/background-work/services/fgs/service-types
 *   https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start
 * - Asking from the background may fail more often and may be throttled. A request ends with no
 *   position after a time the system caps.
 *   https://developer.android.com/reference/android/location/LocationManager
 * - Precise and approximate are asked for together; the user may give only approximate.
 *   https://developer.android.com/develop/sensors-and-location/location/permissions/runtime
 *
 * So, to know the place when a call arrives with the screen off, ask for "Allow all the time".
 * Without it the answer is often "unavailable", which only makes the recording rules stricter.
 *
 * The app never uses the internet. The phone's own location service may.
 */
package dev.smartdialer.androiddata.location

import android.Manifest
import android.content.Context
import android.location.LocationManager
import dev.smartdialer.domain.location.CountryGuesser
import dev.smartdialer.domain.location.FixResult
import dev.smartdialer.domain.location.GuessSource
import dev.smartdialer.domain.location.LocationAccess
import dev.smartdialer.domain.location.LocationFix
import dev.smartdialer.domain.location.LocationPrecision
import dev.smartdialer.domain.location.LocationProblem
import dev.smartdialer.domain.location.LocationSource
import dev.smartdialer.domain.location.RegionGuess
import dev.smartdialer.model.GeoPoint
import dev.smartdialer.model.RegionCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration

/** The permissions to request, in two steps. */
object LocationPermissions {
    /** Ask for both at once. */
    val foreground: List<String> = listOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
    )

    /** Ask for it on its own, and only once one of [foreground] is granted. */
    const val BACKGROUND: String = Manifest.permission.ACCESS_BACKGROUND_LOCATION
}

private val DEFAULT_LIMIT: Duration = Duration.ofSeconds(10)

/** Making one reads nothing and needs no permission. */
class AndroidLocationSource internal constructor(private val phone: PhoneLocation, private val limit: Duration) :
    LocationSource {
    constructor(context: Context, limit: Duration = DEFAULT_LIMIT) : this(AndroidPhoneLocation(context), limit)

    override fun access(): LocationAccess {
        val precision = when {
            phone.granted(Manifest.permission.ACCESS_FINE_LOCATION) -> LocationPrecision.Precise
            phone.granted(Manifest.permission.ACCESS_COARSE_LOCATION) -> LocationPrecision.Approximate
            else -> null
        }
        return LocationAccess(precision, precision != null && phone.granted(LocationPermissions.BACKGROUND))
    }

    override suspend fun currentFix(): FixResult = try {
        read()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: SecurityException) {
        FixResult.Failed(LocationProblem.PermissionDenied)
    } catch (_: RuntimeException) {
        // The message is dropped: it is not known to be free of private data.
        FixResult.Failed(LocationProblem.Failed)
    }

    private suspend fun read(): FixResult {
        val precision = access().precision ?: return FixResult.Failed(LocationProblem.PermissionDenied)
        if (!phone.switchedOn()) return FixResult.Failed(LocationProblem.LocationOff)
        val enabled = phone.enabledProviders()
        // Android's combined provider first. The satellite one is only asked with precise access.
        val usable = listOfNotNull(
            LocationManager.FUSED_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.GPS_PROVIDER.takeIf { precision == LocationPrecision.Precise },
        )
        val provider = usable.firstOrNull { it in enabled }
            ?: return FixResult.Failed(LocationProblem.NoProvider)
        val raw = withTimeoutOrNull(limit.toMillis()) { phone.current(provider, limit) }
            ?: return FixResult.Failed(LocationProblem.NoFix)
        // A position outside the globe is refused by GeoPoint and reported as a failure.
        return FixResult.Fix(
            LocationFix(
                GeoPoint(raw.latitude, raw.longitude),
                raw.accuracyMeters?.toDouble(),
                raw.age,
                precision,
            ),
        )
    }
}

/**
 * Guesses the country from the mobile network, which needs no permission and no internet. It gives
 * no state, and nothing without a network to hear.
 * https://developer.android.com/reference/android/telephony/TelephonyManager#getNetworkCountryIso()
 */
class NetworkCountryGuesser internal constructor(private val phone: PhoneLocation) : CountryGuesser {
    constructor(context: Context) : this(AndroidPhoneLocation(context))

    override fun guess(): RegionGuess? {
        val country = try {
            phone.networkCountry()
        } catch (_: RuntimeException) {
            null
        }
        val letters = country?.takeIf { text -> text.length == 2 && text.all { it in 'a'..'z' || it in 'A'..'Z' } }
        return letters?.let { RegionGuess(RegionCode(it.uppercase()), GuessSource.MobileNetwork) }
    }
}
