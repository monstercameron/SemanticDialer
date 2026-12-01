package dev.smartdialer.data

import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.SampleIdException
import dev.smartdialer.model.ConsentAction
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.RingMode
import dev.smartdialer.storage.db.UnavailableConsentReadings
import dev.smartdialer.storage.db.UnavailableReason
import dev.smartdialer.testing.data.FakeRepositories
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RealDataTest {
    private val saved = FakeRepositories()
    private val gate = CompletableDeferred<Unit>()
    private var opened = 0

    private fun TestScope.data(
        scope: CoroutineScope = CoroutineScope(
            backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler),
        ),
    ) = RealData(scope, saved.repositories.contacts, saved.repositories.callLog) {
        opened++
        gate.await()
        RealBundle(saved.repositories, UnavailableConsentReadings)
    }

    @Test
    fun nothingIsOpenedUntilItIsNeededAndThenOnlyOnce() = runTest {
        val data = data()
        data.repositories
        runCurrent()
        assertEquals(0, opened)
        assertNull(data.state.value)
        data.start()
        data.start()
        val first = async { data.await() }
        val second = async { data.await() }
        gate.complete(Unit)
        assertTrue(first.await() === second.await())
        assertEquals(1, opened)
        assertTrue(data.state.value === first.await())
    }

    @Test
    fun readsAndWritesWaitForTheDatabase() = runTest {
        val data = data()
        val places = async { data.repositories.places.places().first { it.isNotEmpty() } }
        val write = async { data.repositories.places.save(Place(PlaceId("office"), "Office")) }
        runCurrent()
        assertFalse(places.isCompleted)
        assertFalse(write.isCompleted)
        gate.complete(Unit)
        write.await()
        assertEquals(listOf("Office"), places.await().map { it.name })
    }

    @Test
    fun settingsAreCautiousUntilTheSavedOnesAreIn() = runTest {
        saved.repositories.settings.ring.update { it.copy(mode = RingMode.Silent) }
        val data = data()
        val rules = data.repositories.settings.recordingRules.value.value
        assertEquals(setOf(ConsentAction.Off), setOf(rules.oneParty, rules.everyone, rules.unknown))
        assertEquals(RingMode.Both, data.repositories.settings.ring.value.value.mode)
        data.start()
        gate.complete(Unit)
        data.await()
        // Whoever waited reads the saved choice at once.
        assertEquals(RingMode.Silent, data.repositories.settings.ring.value.value.mode)
    }

    @Test
    fun aChangedSettingShowsAtOnce() = runTest {
        val data = data()
        gate.complete(Unit)
        data.repositories.settings.ring.update { it.copy(mode = RingMode.Vibrate) }
        assertEquals(RingMode.Vibrate, data.repositories.settings.ring.value.value.mode)
        assertEquals(RingMode.Vibrate, saved.repositories.settings.ring.value.value.mode)
    }

    @Test
    fun theBundleIsRealAndRefusesSampleIds() = runTest {
        val data = data()
        gate.complete(Unit)
        assertEquals(DataOrigin.Real, data.repositories.origin)
        val refused = runCatching { data.repositories.places.save(Place(PlaceId("sample:office"), "Office")) }
        assertTrue(refused.exceptionOrNull() is SampleIdException)
    }

    @Test
    fun anOpeningThatFailsLeavesThePhonesOwnData() = runTest {
        val scope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))
        val data = RealData(scope, saved.repositories.contacts, saved.repositories.callLog) { error("no disk") }
        val bundle = data.await()
        assertEquals(UnavailableReason.DatabaseUnreadable, bundle.unavailable)
        assertNull(bundle.transfer)
        assertTrue(data.repositories.places.places().first().isEmpty())
        val unsaved = runCatching { bundle.repositories.places.save(Place(PlaceId("office"), "Office")) }
        assertTrue(unsaved.exceptionOrNull() is DataUnavailableException)
    }
}
