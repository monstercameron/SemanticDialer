package dev.smartdialer.androiddata.location

import android.Manifest
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import dev.smartdialer.domain.location.FixResult
import dev.smartdialer.domain.location.LocationPrecision
import dev.smartdialer.domain.location.LocationProblem
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Asks the phone where it is, once. The position is neither saved nor printed. It holds with
 * location switched off and with no position to be had.
 */
@RunWith(AndroidJUnit4::class)
class LocationDeviceTest {
    @get:Rule
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
    )

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val source = AndroidLocationSource(context)

    @Test
    fun answersWithAPositionOrAReason() = runBlocking {
        assertEquals(LocationPrecision.Precise, source.access().precision)
        when (val result = withTimeout(TIMEOUT) { source.currentFix() }) {
            is FixResult.Fix -> assertEquals(LocationPrecision.Precise, result.fix.precision)

            is FixResult.Failed -> assertTrue(
                "${result.problem}",
                result.problem in
                    setOf(LocationProblem.LocationOff, LocationProblem.NoProvider, LocationProblem.NoFix),
            )
        }
    }

    @Test
    fun guessesACountryOrNothing() {
        val guess = NetworkCountryGuesser(context).guess()
        assertTrue(guess == null || guess.country.value.length == 2)
    }

    private companion object {
        const val TIMEOUT = 20_000L
    }
}
