package dev.smartdialer.feature.everyday

import dev.smartdialer.domain.data.CallFilter
import dev.smartdialer.domain.data.CallLogRepository
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.model.CallId
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.testing.data.FakeRepositories
import dev.smartdialer.ui.nav.Destination
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class HistoryViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val telecom = FakeTelecom()

    private fun model(data: Repositories, id: PersonId? = ADA.id) =
        HistoryViewModel(id, data, telecom, allAvailable(), main.time())

    private fun HistoryState.rows() = (sections as Load.Ready).value.flatMap { it.rows }

    @Test
    fun aNumberIsCalledWithItsSimHoweverItWasSaved() = main.run {
        val fakes = FakeRepositories()
        val logged = PhoneNumber("4155550177")
        fakes.personPrefs.update(PersonId.ofNumber(PhoneNumber("+14155550177"))) { it.copy(sim = SECOND_SIM) }
        val history = model(fakes.repositories, PersonId.ofNumber(logged))
        val state = watch(history.state)
        state()

        history.call()
        state()

        assertEquals(listOf(FakeTelecom.Dialed(logged, SECOND_SIM)), telecom.dialed)
    }

    @Test
    fun showsCallsWithTheirRecordingsAndNotes() = main.run {
        val state = watch(model(filledRepositories().repositories).state)

        val row = state().rows().single() as HistoryRow.Calls
        assertEquals("Ada Okafor", state().person.name)
        assertEquals(CallId("recorded"), row.notes)
        assertEquals(252L, row.recording?.length?.seconds)
        assertTrue(state().hasCalls)
    }

    @Test
    fun messagesStandBetweenTheCalls() = main.run {
        val state = watch(model(filledRepositories().repositories, BEN.id).state)

        val rows = state().rows()
        assertEquals(listOf("call:missed", "message:message", "call:older"), rows.map { it.key })
        assertEquals("message", (rows.first() as HistoryRow.Calls).message?.id?.value)
        assertEquals(
            listOf(DayGroup.Yesterday, DayGroup.Older),
            (state().sections as Load.Ready).value.map { it.day },
        )
    }

    @Test
    fun deletingTheHistoryKeepsRecordings() = main.run {
        val fakes = filledRepositories()
        val history = model(fakes.repositories)
        val state = watch(history.state)
        val sent = events(history)
        state()

        history.delete()

        assertEquals(listOf("recording:recorded"), state().rows().map { it.key })
        assertEquals(false, state().hasCalls)
        assertEquals(emptyList<PageEvent>(), sent())
        assertEquals(2, fakes.callLog.calls(CallFilter(), 10).first().size)
    }

    @Test
    fun aDeletionThePhoneRefusesIsSaid() = main.run {
        val fakes = filledRepositories()
        val refusing = object : CallLogRepository by fakes.callLog {
            override suspend fun deleteHistory(person: PersonId) = Unit
        }
        val history = model(fakes.with(callLog = refusing))
        val sent = events(history)

        history.delete()
        watch(history.state)()

        assertEquals(listOf(PageEvent.Say(R.string.everyday_history_delete_failed)), sent())
    }

    @Test
    fun callingUsesTheGatewayAndTheChosenSim() = main.run {
        val fakes = filledRepositories()
        fakes.personPrefs.update(ADA.id) { PersonPrefs(it.person, sim = SECOND_SIM) }
        val history = model(fakes.repositories)
        val state = watch(history.state)
        state()

        history.call()
        state()

        assertEquals(
            listOf(FakeTelecom.Dialed(ADA.numbers.single().number, SECOND_SIM)),
            telecom.dialed,
        )
    }

    @Test
    fun theButtonsOpenWhatTheySay() = main.run {
        val history = model(filledRepositories().repositories)
        val state = watch(history.state)
        val sent = events(history)
        state()

        history.message()
        history.contact()
        history.numberCopied()

        assertEquals(
            listOf(
                PageEvent.External(ExternalRequest.SendText(ADA.numbers.single().number)),
                PageEvent.Open(Destination.Contact(ADA.id)),
                PageEvent.Say(R.string.everyday_history_number_copied),
            ),
            sent(),
        )
    }

    @Test
    fun aSampleHistorySendsNoText() = main.run {
        val history = model(filledRepositories(DataOrigin.Sample).repositories)
        val state = watch(history.state)
        val sent = events(history)
        state()

        history.message()

        assertEquals(listOf(PageEvent.Say(R.string.everyday_not_enabled)), sent())
    }

    @Test
    fun nobodyChosenIsEmpty() = main.run {
        val state = watch(model(FakeRepositories().repositories, null).state)

        assertEquals(emptyList<HistoryRow>(), state().rows())
    }
}
