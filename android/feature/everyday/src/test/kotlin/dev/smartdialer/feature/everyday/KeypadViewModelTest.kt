package dev.smartdialer.feature.everyday

import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.telecom.PlaceBlocker
import dev.smartdialer.domain.telecom.PlaceResult
import dev.smartdialer.domain.telecom.VoicemailResult
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.testing.data.FakeRepositories
import dev.smartdialer.ui.nav.Destination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class KeypadViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val telecom = FakeTelecom()

    /** The sample keypad's way to the real phone. */
    private class Dialer(var answer: DialAnswer = DialAnswer.Preview("Not the phone app.")) : KeypadDialer {
        val numbers = mutableListOf<String>()

        override fun call(number: String): DialAnswer {
            numbers += number
            return answer
        }

        override fun voicemail(): DialAnswer = answer
    }

    private val unused = object : KeypadDialer {
        override fun call(number: String): DialAnswer = error("The user's own keypad uses the gateway only.")

        override fun voicemail(): DialAnswer = error("The user's own keypad uses the gateway only.")
    }

    private fun model(fakes: FakeRepositories) =
        KeypadViewModel(fakes.origin, fakes.contacts, fakes.personPrefs, telecom, allAvailable())

    private fun KeypadViewModel.dial(keys: String) = keys.forEach(::type)

    @Test
    fun typedKeysFindContactsByNameAndNumber() = main.run {
        val keypad = model(filledRepositories())
        val state = watch(keypad.state)

        // 236 spells "Ben".
        keypad.dial("236")
        assertEquals(listOf("Ben Alvarez"), state().matches?.map { it.name })

        repeat(3) { keypad.erase() }
        assertNull(state().matches)

        keypad.dial("0112")
        assertEquals(listOf("Ada Okafor"), state().matches?.map { it.name })

        keypad.dial("99")
        assertEquals(emptyList<DialMatch>(), state().matches)
    }

    @Test
    fun aRealCallUsesTheGatewayWithTheContactsSimAndClearsTheNumber() = main.run {
        val fakes = filledRepositories()
        fakes.personPrefs.update(ADA.id) { PersonPrefs(it.person, sim = SECOND_SIM) }
        val keypad = model(fakes)
        val state = watch(keypad.state)
        keypad.dial("4155550112")
        assertEquals(SECOND_SIM, state().exact?.sim)

        keypad.call(unused)
        state()

        assertEquals(listOf(FakeTelecom.Dialed(PhoneNumber("4155550112"), SECOND_SIM)), telecom.dialed)
        assertEquals("", keypad.typed.value)
    }

    @Test
    fun aCallDoesNotWaitForTheContactsAndPassesTheNumberUnchanged() = main.run {
        val keypad = model(filledRepositories())
        watch(keypad.state)
        keypad.dial("*#31#0112")

        // Nothing has been looked up yet.
        keypad.call(unused)
        watch(keypad.state)()

        assertEquals(listOf(FakeTelecom.Dialed(PhoneNumber("*#31#0112"), null)), telecom.dialed)
    }

    @Test
    fun aRefusedCallKeepsTheNumberAndSaysWhy() = main.run {
        telecom.answer = PlaceResult.NotAllowed(PlaceBlocker.NotDefaultDialer)
        val keypad = model(filledRepositories())
        val state = watch(keypad.state)
        val sent = events(keypad)
        keypad.dial("5550100")

        keypad.call(unused)
        state()

        assertEquals(listOf(PageEvent.Say(R.string.everyday_call_not_default)), sent())
        assertEquals("5550100", keypad.typed.value)
    }

    @Test
    fun aNumberHandedToTheSystemDialerStaysWithoutAMessage() = main.run {
        telecom.answer = PlaceResult.HandedToSystemDialer
        val keypad = model(filledRepositories())
        val sent = events(keypad)
        keypad.dial("5550100")

        keypad.call(unused)

        assertEquals(emptyList<PageEvent>(), sent())
        assertEquals("5550100", keypad.typed.value)
    }

    @Test
    fun theSampleKeypadCanStillPlaceARealCall() = main.run {
        val dialer = Dialer(DialAnswer.Placed)
        val keypad = model(filledRepositories(DataOrigin.Sample))
        keypad.dial("5550100")

        keypad.call(dialer)

        assertEquals(listOf("5550100"), dialer.numbers)
        assertEquals("", keypad.typed.value)
        assertEquals(emptyList<FakeTelecom.Dialed>(), telecom.dialed)
    }

    @Test
    fun theSampleKeypadShowsThePreviewWhenNothingCanBeCalled() = main.run {
        val keypad = model(filledRepositories(DataOrigin.Sample))
        val state = watch(keypad.state)
        val sent = events(keypad)
        keypad.dial("5550100")
        state()

        keypad.call(Dialer())

        val shown = sent()
        assertEquals(PageEvent.Say(R.string.everyday_keypad_preview, "Not the phone app."), shown.first())
        assertEquals(PersonId("5550100"), (shown.last() as PageEvent.ShowCall).person)
        assertEquals("5550100", keypad.typed.value)
    }

    @Test
    fun anEmptyKeypadCallsNothing() = main.run {
        val keypad = model(filledRepositories())

        keypad.call(unused)

        assertEquals(emptyList<FakeTelecom.Dialed>(), telecom.dialed)
    }

    @Test
    fun aDialRequestIsTakenOnceAndOnlyFillsTheKeypad() = main.run {
        val keypad = model(filledRepositories())
        val request = PhoneNumber("+1 (415) 555-0100")
        val first = Any()

        keypad.takeRequest(request, first)
        assertEquals("+14155550100", keypad.typed.value)

        keypad.erase()
        keypad.takeRequest(request, first)
        keypad.takeRequest(request, null)
        assertEquals("+1415555010", keypad.typed.value)

        keypad.takeRequest(request, Any())
        assertEquals("+14155550100", keypad.typed.value)
        assertEquals(emptyList<FakeTelecom.Dialed>(), telecom.dialed)
    }

    @Test
    fun anUnknownNumberIsAddedThroughTheContactsApp() = main.run {
        val keypad = model(filledRepositories())
        val sent = events(keypad)
        keypad.dial("99")

        keypad.addToContacts()

        assertEquals(
            listOf(PageEvent.External(ExternalRequest.AddToContact(PhoneNumber("99")))),
            sent(),
        )
    }

    @Test
    fun theSampleKeypadOpensAPageForAnUnknownNumber() = main.run {
        val keypad = model(filledRepositories(DataOrigin.Sample))
        val sent = events(keypad)
        keypad.dial("99")

        keypad.addToContacts()

        assertEquals(listOf(PageEvent.Open(Destination.Contact(PersonId("99")))), sent())
    }

    @Test
    fun voicemailGoesThroughTheGateway() = main.run {
        telecom.voicemailAnswer = VoicemailResult.NotSetUp(settingsOpened = true)
        val keypad = model(filledRepositories())
        val sent = events(keypad)

        keypad.voicemail(unused)

        assertEquals(listOf(PageEvent.Say(R.string.everyday_voicemail_not_set)), sent())
        assertEquals(1, telecom.voicemailCalls)
    }
}
