package dev.smartdialer.feature.places

import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.PlaceRepository
import dev.smartdialer.domain.data.SettingsStore
import dev.smartdialer.domain.location.LocationProblem
import dev.smartdialer.domain.location.PlaceResolution
import dev.smartdialer.domain.recording.Reading
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.PlaceSettings
import dev.smartdialer.testing.data.FakeRepositories
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlacesViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val data = FakeRepositories(DataOrigin.Sample)
    private val settings = data.repositories.settings.places

    private fun TestScope.model(
        origin: DataOrigin = DataOrigin.Sample,
        places: PlaceRepository = data.places,
        store: SettingsStore<PlaceSettings> = settings,
        device: PlacesDevice? = null,
    ) = PlacesViewModel(origin, places, store, device).also { it.state.launchIn(backgroundScope) }

    private val PlacesViewModel.now get() = requireNotNull(state.value)

    @Test
    fun showsTheSavedPlacesAndFollowsChanges() = runTest(main.dispatcher) {
        data.places.save(office)
        val model = model()
        assertEquals(Reading.Value(listOf(office)), model.now.places)
        data.places.save(gym)
        assertEquals(Reading.Value(listOf(office, gym)), model.now.places)
    }

    @Test
    fun savesTheTaggingChoice() = runTest(main.dispatcher) {
        val model = model()
        assertTrue(model.now.tagging)
        model.setTagging(false)
        assertFalse(model.now.tagging)
        assertFalse(settings.value.value.tagging)
    }

    @Test
    fun aSampleBelievesTheChosenPlace() = runTest(main.dispatcher) {
        data.places.save(office)
        val model = model()
        assertNull(model.now.chosen)
        assertTrue(model.now.here.resolution is PlaceResolution.Unavailable)
        model.chooseHere(office.id)
        assertEquals(office.id, model.now.chosen)
        assertEquals(PlaceResolution.Certain(listOf(office), office), model.now.here.resolution)
        model.chooseHere(null)
        assertNull(model.now.chosen)
    }

    @Test
    fun aChosenPlaceThatIsGoneMeansNoPlace() = runTest(main.dispatcher) {
        settings.update { it.copy(chosenPlace = PlaceId("gone")) }
        assertNull(model().now.chosen)
    }

    @Test
    fun realDataAsksThePhoneAndIgnoresTheChosenPlace() = runTest(main.dispatcher) {
        data.places.save(office)
        data.places.save(gym)
        settings.update { it.copy(chosenPlace = gym.id) }
        val location = FakeLocation()
        val model = model(DataOrigin.Real, device = PlacesDevice(location))
        val here = model.now.here.resolution as PlaceResolution.Certain
        assertEquals(listOf(office), here.places)
        val before = location.asked
        model.askAgain()
        assertEquals(before + 1, location.asked)
    }

    @Test
    fun realDataWithoutAPhoneIsNotKnown() = runTest(main.dispatcher) {
        data.places.save(office)
        val here = model(DataOrigin.Real).now.here.resolution
        assertEquals(PlaceResolution.Unavailable(LocationProblem.NoProvider, listOf(office)), here)
    }

    @Test
    fun placesThatCannotBeReadAreSaidToBeSo() = runTest(main.dispatcher) {
        val model = model(places = BrokenPlaces)
        assertEquals(Reading.Unreadable, model.now.places)
        assertEquals(
            PlaceResolution.Unavailable(LocationProblem.PlacesUnreadable),
            model.now.here.resolution,
        )
    }

    @Test
    fun unreadableChoicesShowTaggingOffAndFailToSave() = runTest(main.dispatcher) {
        val model = model(store = BrokenStore(PlaceSettings()))
        assertEquals(Reading.Unreadable, model.now.settings)
        assertFalse(model.now.tagging)
        assertFalse(model.now.saveFailed)
        model.setTagging(true)
        assertTrue(model.now.saveFailed)
        assertFalse(model.now.tagging)
    }
}
