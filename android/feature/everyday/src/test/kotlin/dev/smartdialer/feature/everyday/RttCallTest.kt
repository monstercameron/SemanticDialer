// Starting a call with real-time text from the contact page and the keypad.

package dev.smartdialer.feature.everyday

import dev.smartdialer.domain.telecom.RttBlocker
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RegionCode
import dev.smartdialer.testing.data.FakeRepositories
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** A number the fake phone treats as an emergency number. It is from the range kept for fiction. */
private val PRETEND_EMERGENCY = PhoneNumber("5550199")

@OptIn(ExperimentalCoroutinesApi::class)
class RttCallTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val telecom = FakeTelecom().apply { emergencyNumbers += PRETEND_EMERGENCY }
    private val number = ADA.numbers.single().number

    private suspend fun fakes() = filledRepositories().also { filled ->
        filled.personPrefs.update(ADA.id) { PersonPrefs(it.person, sim = SECOND_SIM) }
    }

    private fun contact(fakes: FakeRepositories) =
        ContactViewModel(ADA.id, fakes.repositories, telecom, allAvailable(), RegionCode("US-TX"))

    private fun keypad(fakes: FakeRepositories) =
        KeypadViewModel(fakes.origin, fakes.contacts, fakes.personPrefs, telecom, allAvailable())

    @Test
    fun theContactPageOffersItOnlyWhereTheAccountDoes() = main.run {
        val page = contact(fakes())
        val state = watch(page.state)
        assertFalse(state().rtt)

        // Switched on, and seen when the page is looked at again.
        telecom.rttRefusal = null
        page.checkRtt()
        assertTrue(state().rtt)
        telecom.rttRefusal = RttBlocker.SimWithoutRtt
        page.checkRtt()
        assertFalse(state().rtt)
    }

    @Test
    fun theContactPageCallsWithTextOnTheContactsSim() = main.run {
        telecom.rttRefusal = null
        val page = contact(fakes())
        val state = watch(page.state)
        state()

        page.callWithText(number)
        state()

        assertEquals(listOf(FakeTelecom.Dialed(number, SECOND_SIM)), telecom.rttDialed)
        assertTrue(telecom.dialed.isEmpty())
    }

    @Test
    fun aCallWithTextThatCannotBeMadeSaysWhyAndDialsNothing() = main.run {
        val page = contact(fakes())
        val sent = events(page)

        page.callWithText(number)

        assertEquals(listOf(PageEvent.Say(R.string.everyday_rtt_no_account)), sent())
        assertTrue(telecom.rttDialed.isEmpty())
        assertTrue(telecom.dialed.isEmpty())
    }

    @Test
    fun theKeypadOffersItForTheTypedNumberAndCallsWithItsSim() = main.run {
        telecom.rttRefusal = null
        val keypad = keypad(fakes())
        val offered = watch(keypad.textCallFor)
        assertNull(offered())

        number.raw.forEach(keypad::type)
        assertEquals(number.raw, offered())
        keypad.callWithText()
        runCurrent()

        assertEquals(listOf(FakeTelecom.Dialed(number, SECOND_SIM)), telecom.rttDialed)
        assertTrue(telecom.dialed.isEmpty())
        assertEquals("", keypad.typed.value)
    }

    @Test
    fun theKeypadDoesNotOfferItWithoutSupport() = main.run {
        val keypad = keypad(fakes())
        val offered = watch(keypad.textCallFor)

        number.raw.forEach(keypad::type)

        assertNull(offered())
    }

    @Test
    fun anEmergencyNumberIsNeverOfferedTextAndCallStaysAsItWas() = main.run {
        telecom.rttRefusal = null
        val keypad = keypad(fakes())
        val offered = watch(keypad.textCallFor)
        PRETEND_EMERGENCY.raw.forEach(keypad::type)
        assertNull(offered())

        keypad.call()
        runCurrent()

        assertEquals(listOf(FakeTelecom.Dialed(PRETEND_EMERGENCY, null)), telecom.dialed)
        assertTrue(telecom.rttDialed.isEmpty())
    }
}
