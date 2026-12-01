package dev.smartdialer.feature.everyday

import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.telecom.PlaceBlocker
import dev.smartdialer.domain.telecom.PlaceResult
import dev.smartdialer.domain.telecom.SIM_LOOKUP_MILLIS
import dev.smartdialer.domain.telecom.VoicemailResult
import dev.smartdialer.model.Person
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.testing.data.FakeRepositories
import dev.smartdialer.ui.nav.Destination
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** A number the fake phone treats as an emergency number. It is from the range kept for fiction. */
private val PRETEND_EMERGENCY = PhoneNumber("5550199")

@OptIn(ExperimentalCoroutinesApi::class)
class KeypadViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val telecom = FakeTelecom().apply { emergencyNumbers += PRETEND_EMERGENCY }

    private fun model(fakes: FakeRepositories, contacts: ContactRepository = fakes.contacts) =
        KeypadViewModel(fakes.origin, contacts, fakes.personPrefs, telecom, allAvailable())

    /** Contacts that answer who has a number only after [wait] milliseconds. */
    private fun slow(contacts: ContactRepository, wait: Long) = object : ContactRepository by contacts {
        override suspend fun lookup(number: PhoneNumber): Person? {
            delay(wait)
            return contacts.lookup(number)
        }
    }

    private suspend fun FakeRepositories.withAdaOnTheSecondSim(): FakeRepositories {
        personPrefs.update(ADA.id) { PersonPrefs(it.person, sim = SECOND_SIM) }
        return this
    }

    private fun KeypadViewModel.dial(keys: String) = keys.forEach(::type)

    private fun dialed(number: String, sim: dev.smartdialer.model.SimId? = null) =
        FakeTelecom.Dialed(PhoneNumber(number), sim)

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
        val keypad = model(filledRepositories().withAdaOnTheSecondSim())
        keypad.dial("4155550112")

        keypad.call()
        runCurrent()

        assertEquals(listOf(dialed("4155550112", SECOND_SIM)), telecom.dialed)
        assertEquals("", keypad.typed.value)
    }

    @Test
    fun anImmediateCallWaitsForASlowLookUpAndUsesTheSavedSim() = main.run {
        val fakes = filledRepositories().withAdaOnTheSecondSim()
        val keypad = model(fakes, slow(fakes.contacts, wait = 800))
        keypad.dial("4155550112")

        // Tapped before anything was looked up, and tapped again while it still is.
        keypad.call()
        keypad.call()
        advanceTimeBy(799)
        assertTrue(telecom.dialed.isEmpty())
        advanceTimeBy(2)
        runCurrent()

        assertEquals(listOf(dialed("4155550112", SECOND_SIM)), telecom.dialed)
    }

    @Test
    fun aSimSavedUnderTheNumberIsFoundHoweverTheNumberIsTyped() = main.run {
        val fakes = filledRepositories()
        fakes.personPrefs.update(PersonId("+12125550100")) { PersonPrefs(it.person, sim = SECOND_SIM) }
        val keypad = model(fakes)
        keypad.dial("2125550100")

        keypad.call()
        runCurrent()

        assertEquals(listOf(dialed("2125550100", SECOND_SIM)), telecom.dialed)
    }

    @Test
    fun anEmergencyNumberIsPassedOnAtOnceHoweverSlowTheContacts() = main.run {
        val fakes = filledRepositories()
        val keypad = model(fakes, slow(fakes.contacts, wait = 60_000))
        keypad.dial(PRETEND_EMERGENCY.raw)

        keypad.call()
        runCurrent()

        assertEquals(listOf(dialed(PRETEND_EMERGENCY.raw)), telecom.dialed)
    }

    @Test
    fun anEmergencyCallGivesUpACallStillBeingLookedUp() = main.run {
        val fakes = filledRepositories()
        val keypad = model(fakes, slow(fakes.contacts, wait = 800))
        keypad.dial("4155550112")
        keypad.call()
        repeat(10) { keypad.erase() }
        keypad.dial(PRETEND_EMERGENCY.raw)

        keypad.call()
        advanceTimeBy(1_000)
        runCurrent()

        assertEquals(listOf(dialed(PRETEND_EMERGENCY.raw)), telecom.dialed)
    }

    @Test
    fun aLookUpThatNeverAnswersLeavesTheChoiceToThePhoneAndSaysSo() = main.run {
        val fakes = filledRepositories().withAdaOnTheSecondSim()
        val keypad = model(fakes, slow(fakes.contacts, wait = 60_000))
        val sent = events(keypad)
        keypad.dial("4155550112")

        keypad.call()
        advanceTimeBy(SIM_LOOKUP_MILLIS + 1)
        runCurrent()

        assertEquals(listOf(dialed("4155550112")), telecom.dialed)
        assertEquals(listOf(PageEvent.Say(R.string.everyday_keypad_sim_unknown)), sent())
    }

    @Test
    fun erasingWhileTheSimIsLookedUpTakesTheCallBack() = main.run {
        val fakes = filledRepositories()
        val keypad = model(fakes, slow(fakes.contacts, wait = 800))
        keypad.dial("4155550112")
        keypad.call()

        keypad.erase()
        advanceTimeBy(1_000)
        runCurrent()

        assertTrue(telecom.dialed.isEmpty())
    }

    @Test
    fun aNumberIsPassedOnUnchanged() = main.run {
        val keypad = model(filledRepositories())
        keypad.dial("*#31#0112")

        keypad.call()
        runCurrent()

        assertEquals(listOf(dialed("*#31#0112")), telecom.dialed)
    }

    @Test
    fun aRefusedCallKeepsTheNumberAndSaysWhy() = main.run {
        telecom.answer = PlaceResult.NotAllowed(PlaceBlocker.NotDefaultDialer)
        val keypad = model(filledRepositories())
        val sent = events(keypad)
        keypad.dial("5550100")

        keypad.call()

        assertEquals(listOf(PageEvent.Say(R.string.everyday_call_not_default)), sent())
        assertEquals("5550100", keypad.typed.value)
    }

    @Test
    fun aNumberHandedToTheSystemDialerStaysWithoutAMessage() = main.run {
        telecom.answer = PlaceResult.HandedToSystemDialer
        val keypad = model(filledRepositories())
        val sent = events(keypad)
        keypad.dial("5550100")

        keypad.call()

        assertEquals(emptyList<PageEvent>(), sent())
        assertEquals("5550100", keypad.typed.value)
    }

    // The sample keypad is given the pretend phone only, and has no other way to call.
    @Test
    fun theSampleKeypadCallsOnlyItsPretendPhoneAndSaysSo() = main.run {
        val keypad = model(filledRepositories(DataOrigin.Sample))
        val sent = events(keypad)
        keypad.dial("5550100")

        keypad.call()

        val shown = sent()
        assertEquals(PageEvent.Say(R.string.everyday_keypad_preview), shown.first())
        assertEquals(PersonId("5550100"), (shown.last() as PageEvent.ShowCall).person)
        assertEquals("5550100", keypad.typed.value)
    }

    @Test
    fun theSampleKeypadCallsNoVoicemailAtAll() = main.run {
        val keypad = model(filledRepositories(DataOrigin.Sample))
        val sent = events(keypad)

        keypad.voicemail()

        assertEquals(listOf(PageEvent.Say(R.string.everyday_keypad_no_voicemail)), sent())
        assertEquals(0, telecom.voicemailCalls)
    }

    @Test
    fun anEmptyKeypadCallsNothing() = main.run {
        val keypad = model(filledRepositories())

        keypad.call()
        runCurrent()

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

        keypad.voicemail()

        assertEquals(listOf(PageEvent.Say(R.string.everyday_voicemail_not_set)), sent())
        assertEquals(1, telecom.voicemailCalls)
    }

    @Test
    fun holdingAnUnassignedKeyAsksWhoItShouldCallAndCallsNobody() = main.run {
        val keypad = model(filledRepositories())

        keypad.holdSpeedDial(2)
        runCurrent()

        assertEquals(2, keypad.picking.value)
        assertTrue(telecom.dialed.isEmpty())
    }

    @Test
    fun anAssignedKeyIsSavedAndCallsThatContactWithTheirSim() = main.run {
        val fakes = filledRepositories().withAdaOnTheSecondSim()
        val number = ADA.numbers.single().number
        model(fakes).assignSpeedDial(2, ADA.id, number)
        runCurrent()
        assertEquals(mapOf(2 to number), fakes.personPrefs.prefs(ADA.id).first().speedDial)

        // A keypad made later, as after a restart, reads it from what was saved.
        val keypad = model(fakes)
        val state = watch(keypad.state)
        assertEquals(SpeedDial(2, ADA.id, number, ADA.name), state().speedDial[2])
        keypad.holdSpeedDial(2)
        runCurrent()

        assertEquals(listOf(FakeTelecom.Dialed(number, SECOND_SIM)), telecom.dialed)
    }

    @Test
    fun aKeyCallsOnePersonAndCanBeEmptied() = main.run {
        val fakes = filledRepositories()
        val keypad = model(fakes)
        val state = watch(keypad.state)
        keypad.assignSpeedDial(3, ADA.id, ADA.numbers.single().number)
        keypad.assignSpeedDial(3, BEN.id, BEN.numbers.single().number)

        assertEquals(BEN.id, state().speedDial[3]?.person)
        assertEquals(emptyMap<Int, PhoneNumber>(), fakes.personPrefs.prefs(ADA.id).first().speedDial)

        keypad.clearSpeedDial(3)

        assertTrue(state().speedDial.isEmpty())
    }

    @Test
    fun theSampleKeypadsSpeedDialStaysOnThePretendPhone() = main.run {
        val fakes = filledRepositories(DataOrigin.Sample)
        val keypad = model(fakes)
        val sent = events(keypad)
        keypad.assignSpeedDial(2, ADA.id, ADA.numbers.single().number)
        runCurrent()

        keypad.holdSpeedDial(2)
        runCurrent()

        assertTrue(sent().single() is PageEvent.ShowCall)
        assertEquals(1, telecom.dialed.size)
    }
}
