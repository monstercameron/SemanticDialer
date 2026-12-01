package dev.smartdialer.androiddata.location

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.location.LocationRequest
import android.os.CancellationSignal
import android.os.SystemClock
import android.telephony.TelephonyManager
import kotlinx.coroutines.suspendCancellableCoroutine
import java.time.Duration
import kotlin.coroutines.resume

/** A position as the phone gave it, in plain types. */
internal class RawFix(val latitude: Double, val longitude: Double, val accuracyMeters: Float?, val age: Duration)

/** The few things asked of Android, so that the rest can be tested on the computer. */
internal interface PhoneLocation {
    fun granted(permission: String): Boolean

    /** Whether location is switched on for the phone. */
    fun switchedOn(): Boolean

    fun enabledProviders(): List<String>

    /** One current position from [provider], or null when it has none to give. */
    suspend fun current(provider: String, limit: Duration): RawFix?

    /** The two letters of the mobile network's country, or empty or null when not known. */
    fun networkCountry(): String?
}

/** Android's own location service. No Google Play library is used. */
internal class AndroidPhoneLocation(context: Context) : PhoneLocation {
    private val app = context.applicationContext

    private val manager: LocationManager?
        get() = app.getSystemService(LocationManager::class.java)

    override fun granted(permission: String): Boolean =
        app.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    override fun switchedOn(): Boolean = manager?.isLocationEnabled == true

    override fun enabledProviders(): List<String> = manager?.getProviders(true).orEmpty()

    // The caller has checked the permission; one withdrawn since then ends in a SecurityException.
    @SuppressLint("MissingPermission")
    override suspend fun current(provider: String, limit: Duration): RawFix? {
        val service = manager ?: return null
        val request = LocationRequest.Builder(0)
            .setQuality(LocationRequest.QUALITY_HIGH_ACCURACY)
            .setDurationMillis(limit.toMillis())
            .build()
        return suspendCancellableCoroutine { continuation ->
            val signal = CancellationSignal()
            continuation.invokeOnCancellation { signal.cancel() }
            service.getCurrentLocation(provider, request, signal, Runnable::run) { location: Location? ->
                if (continuation.isActive) continuation.resume(location?.let(::raw))
            }
        }
    }

    private fun raw(location: Location) = RawFix(
        location.latitude,
        location.longitude,
        if (location.hasAccuracy()) location.accuracy else null,
        Duration.ofNanos(SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos),
    )

    override fun networkCountry(): String? = app.getSystemService(TelephonyManager::class.java)?.networkCountryIso
}
