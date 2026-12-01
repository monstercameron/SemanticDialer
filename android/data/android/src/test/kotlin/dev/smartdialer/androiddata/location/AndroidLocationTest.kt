package dev.smartdialer.androiddata.location

import dev.smartdialer.domain.location.FixResult
import dev.smartdialer.domain.location.LocationAccess
import dev.smartdialer.domain.location.LocationPrecision
import dev.smartdialer.domain.location.LocationProblem
import dev.smartdialer.model.RegionCode
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Duration

private const val FINE = "android.permission.ACCESS_FINE_LOCATION"
private const val COARSE = "android.permission.ACCESS_COARSE_LOCATION"
private const val BACKGROUND = "android.permission.ACCESS_BACKGROUND_LOCATION"

class AndroidLocationTest {
    private class FakePhone : PhoneLocation {
        var permissions = setOf(FINE, COARSE)
        var on = true
        var providers = listOf("passive", "gps", "network", "fused")
        var country: String? = "us"
        var answer: suspend () -> RawFix? = { RawFix(10.0, 20.0, 12f, Duration.ofSeconds(3)) }
        val asked = mutableListOf<String>()

        override fun granted(permission: String) = permission in permissions

        override fun switchedOn() = on

        override fun enabledProviders() = providers

        override suspend fun current(provider: String, limit: Duration): RawFix? {
            asked += provider
            return answer()
        }

        override fun networkCountry() = country
    }

    private val phone = FakePhone()
    private val source = AndroidLocationSource(phone, Duration.ofSeconds(10))

    private fun failed(problem: LocationProblem) = FixResult.Failed(problem)

    @Test
    fun reportsWhatIsAllowed() {
        assertEquals(LocationAccess(LocationPrecision.Precise), source.access())
        phone.permissions = setOf(COARSE)
        assertEquals(LocationAccess(LocationPrecision.Approximate), source.access())
        phone.permissions = setOf(COARSE, BACKGROUND)
        assertEquals(LocationAccess(LocationPrecision.Approximate, background = true), source.access())
        phone.permissions = setOf(BACKGROUND)
        assertEquals(LocationAccess(null), source.access())
    }

    @Test
    fun handsOverAPosition() = runTest {
        val fix = (source.currentFix() as FixResult.Fix).fix
        assertEquals(10.0, fix.point.latitude, 0.0)
        assertEquals(20.0, fix.point.longitude, 0.0)
        assertEquals(12.0, fix.accuracyMeters!!, 0.0)
        assertEquals(Duration.ofSeconds(3), fix.age)
        assertEquals(LocationPrecision.Precise, fix.precision)
        assertEquals(listOf("fused"), phone.asked)
    }

    @Test
    fun approximateAccessSaysSoAndNeverAsksTheSatellites() = runTest {
        phone.permissions = setOf(COARSE)
        assertEquals(LocationPrecision.Approximate, (source.currentFix() as FixResult.Fix).fix.precision)
        phone.providers = listOf("gps")
        assertEquals(failed(LocationProblem.NoProvider), source.currentFix())
        phone.permissions = setOf(FINE, COARSE)
        source.currentFix()
        assertEquals(listOf("fused", "gps"), phone.asked)
    }

    @Test
    fun saysWhyThereIsNoPosition() = runTest {
        phone.permissions = emptySet()
        assertEquals(failed(LocationProblem.PermissionDenied), source.currentFix())
        phone.permissions = setOf(FINE)
        phone.on = false
        assertEquals(failed(LocationProblem.LocationOff), source.currentFix())
        phone.on = true
        phone.answer = { null }
        assertEquals(failed(LocationProblem.NoFix), source.currentFix())
        phone.answer = { awaitCancellation() }
        assertEquals(failed(LocationProblem.NoFix), source.currentFix())
        phone.answer = { throw SecurityException() }
        assertEquals(failed(LocationProblem.PermissionDenied), source.currentFix())
        phone.answer = { throw IllegalStateException() }
        assertEquals(failed(LocationProblem.Failed), source.currentFix())
        phone.answer = { RawFix(Double.NaN, 0.0, 1f, Duration.ZERO) }
        assertEquals(failed(LocationProblem.Failed), source.currentFix())
    }

    @Test
    fun guessesOnlyFromTwoLetters() {
        val guesser = NetworkCountryGuesser(phone)
        assertEquals(RegionCode("US"), guesser.guess()?.country)
        for (nothing in listOf(null, "", "u", "usa", "1a")) {
            phone.country = nothing
            assertNull(guesser.guess())
        }
    }
}
