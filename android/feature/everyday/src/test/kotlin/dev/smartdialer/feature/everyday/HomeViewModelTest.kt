package dev.smartdialer.feature.everyday

import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.domain.data.CallFilter
import dev.smartdialer.domain.data.CallLogRepository
import dev.smartdialer.domain.data.CallPage
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.HistoryEnd
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.PlaceTag
import dev.smartdialer.testing.capability.FakeFeatureRegistry
import dev.smartdialer.testing.data.FakeRepositories
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Duration

class HomeViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val telecom = FakeTelecom()

    private fun model(data: Repositories, features: FakeFeatureRegistry = allAvailable()) =
        HomeViewModel(data, telecom, features, main.time())

    private fun HomeState.rows() = (calls as Load.Ready).value.flatMap { it.rows }

    @Test
    fun showsFavoritesAndCallsByDayWithWhatIsKnownAboutThem() = main.run {
        val state = watch(model(filledRepositories().repositories).state)

        val shown = state()
        assertEquals(listOf("Ada Okafor"), shown.favorites.map { it.who.name })
        val sections = (shown.calls as Load.Ready).value
        assertEquals(listOf(DayGroup.Today, DayGroup.Yesterday, DayGroup.Older), sections.map { it.day })
        assertEquals(
            listOf(CallMark.Recorded, CallMark.LeftMessage, CallMark.None),
            shown.rows().map { it.mark },
        )
        assertEquals("Ada Okafor", shown.rows().first().who.name)
        assertNull(shown.moreAfter)
    }

    @Test
    fun callsInARowBecomeOneRow() = main.run {
        val fakes = FakeRepositories(DataOrigin.Real)
        fakes.contacts.put(BEN)
        fakes.callLog.put(call("one", BEN, CallKind.Outgoing, Duration.ofMinutes(1)))
        fakes.callLog.put(call("two", BEN, CallKind.Outgoing, Duration.ofMinutes(4)))
        val state = watch(model(fakes.repositories).state)

        assertEquals(listOf(2), state().rows().map { it.count })
    }

    @Test
    fun aLongHistoryIsReadPageByPageToItsEnd() = main.run {
        val fakes = FakeRepositories(DataOrigin.Real)
        fakes.contacts.put(BEN)
        val total = 2 * CALL_PAGE_SIZE + 25
        repeat(total) { fakes.callLog.put(call("c$it", BEN, CallKind.Outgoing, Duration.ofMinutes(it.toLong()))) }
        val home = model(fakes.repositories)
        val state = watch(home.state)

        assertEquals(CALL_PAGE_SIZE, state().moreAfter)
        assertEquals(HistoryEnd.More, state().olderEnd)
        home.readMore(CALL_PAGE_SIZE)
        assertEquals(2 * CALL_PAGE_SIZE, state().moreAfter)
        home.readMore(2 * CALL_PAGE_SIZE)

        assertEquals(total, state().rows().sumOf { it.count })
        assertEquals(HistoryEnd.Complete, state().olderEnd)
        assertNull(state().moreAfter)
    }

    @Test
    fun olderCallsThatCannotBeReadAreNotCalledTheEnd() = main.run {
        val fakes = filledRepositories()
        val log = object : CallLogRepository by fakes.callLog {
            override fun page(filter: CallFilter, limit: Int) = flow {
                emit(CallPage(fakes.callLog.calls(filter, limit).first(), HistoryEnd.Failed))
            }
        }
        val state = watch(model(fakes.with(callLog = log)).state)

        assertEquals(3, state().rows().size)
        assertEquals(HistoryEnd.Failed, state().olderEnd)
        assertNull(state().moreAfter)
    }

    @Test
    fun aKindFilterNarrowsTheList() = main.run {
        val home = model(filledRepositories().repositories)
        val state = watch(home.state)
        state()

        home.choose(HomeFilter.Missed)

        assertEquals(listOf(CallKind.Missed), state().rows().map { it.kind })
        assertEquals(HomeFilter.Missed, state().filter)
    }

    @Test
    fun aPlaceFilterEndsWhenThePlaceIsRemoved() = main.run {
        val fakes = filledRepositories()
        val office = PlaceId("office")
        fakes.places.save(Place(office, "Office"))
        fakes.callLog.put(
            call("there", ADA, CallKind.Outgoing, Duration.ofMinutes(5))
                .copy(place = PlaceTag(office, "Office")),
        )
        val home = model(fakes.repositories)
        val state = watch(home.state)
        assertEquals(listOf("Office"), state().places.map { it.name })

        home.choosePlace(office)
        assertEquals(listOf(CallId("there")), state().rows().map { it.id })
        assertEquals("Office", state().rows().single().place)

        fakes.places.delete(office)
        assertEquals(4, state().rows().size)
        assertNull(state().place)
    }

    @Test
    fun theUsersOwnDataSaysWhenItMayNotBeRead() = main.run {
        val paused = CapabilityState.Paused(PauseReason.PermissionMissing)
        val features = FakeFeatureRegistry(mapOf(FeatureId.Recents to paused))
        val state = watch(model(FakeRepositories().repositories, features).state)

        assertEquals(paused, state().access)
        assertTrue(state().rows().isEmpty())
        // A feature that is not enabled gives no assistant banner on the user's own data.
        assertNull(state().assistant)
    }

    @Test
    fun sampleDataNeedsNothingFromThePhoneAndItsBannerCanBeClosed() = main.run {
        val data = filledRepositories(DataOrigin.Sample).repositories
        val home = model(data, FakeFeatureRegistry())
        val state = watch(home.state)

        assertEquals(CapabilityState.Available, state().access)
        assertEquals(PauseReason.ShizukuNotRunning, state().assistant?.reason)

        home.dismissBanner()

        assertNull(state().assistant)
    }

    @Test
    fun aFailedReadCanBeTriedAgain() = main.run {
        val fakes = filledRepositories()
        var broken = true
        val log = object : CallLogRepository by fakes.callLog {
            override fun page(filter: CallFilter, limit: Int) = flow<CallPage> {
                if (broken) error("unreadable")
                fakes.callLog.page(filter, limit).collect { emit(it) }
            }
        }
        val home = model(fakes.with(callLog = log))
        val state = watch(home.state)
        assertEquals(Load.Failed, state().calls)

        broken = false
        home.retry()

        assertEquals(3, state().rows().size)
    }

    @Test
    fun aRealCallGoesToTheGatewayWithTheChosenSim() = main.run {
        val fakes = filledRepositories()
        fakes.personPrefs.update(ADA.id) { PersonPrefs(it.person, sim = SECOND_SIM) }
        val home = model(fakes.repositories)
        val state = watch(home.state)
        val sent = events(home)
        val favorite = state().favorites.single()

        home.call(favorite.who, favorite.sim)

        assertEquals(emptyList<PageEvent>(), sent())
        assertEquals(listOf(FakeTelecom.Dialed(ADA.numbers.single().number, SECOND_SIM)), telecom.dialed)
    }

    @Test
    fun aNewSamplePreviewEndsTheOneBeforeButRealCallsAreLeftAlone() = main.run {
        val sample = model(filledRepositories(DataOrigin.Sample).repositories)
        sample.call(Who(ADA.id, number = ADA.numbers.single().number), null)
        sample.call(Who(BEN.id, number = BEN.numbers.single().number), null)
        watch(sample.state)()
        assertEquals(listOf(CallId("call-1") to CallAction.End), telecom.actions)

        val real = model(filledRepositories().repositories)
        real.call(Who(ADA.id, number = ADA.numbers.single().number), null)
        watch(real.state)()
        assertEquals(1, telecom.actions.size)
    }

    @Test
    fun aSampleCallOpensThePreview() = main.run {
        val home = model(filledRepositories(DataOrigin.Sample).repositories)
        val state = watch(home.state)
        val sent = events(home)

        home.call(state().favorites.single().who, null)

        assertEquals(listOf(PageEvent.ShowCall(ADA.id, CallId("call-1"))), sent())
        assertEquals(FIRST_SIM, telecom.dialed.single().sim)
    }
}
