package dev.smartdialer.feature.places

import androidx.lifecycle.SavedStateHandle
import dev.smartdialer.domain.data.PlaceRepository
import dev.smartdialer.domain.location.LocationPrecision.Approximate
import dev.smartdialer.domain.location.LocationProblem
import dev.smartdialer.domain.location.LocationSource
import dev.smartdialer.feature.places.FakeLocation.Companion.failed
import dev.smartdialer.feature.places.FakeLocation.Companion.fix
import dev.smartdialer.model.GeoPoint
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.PlaceKind
import dev.smartdialer.model.PlaceSettings
import dev.smartdialer.testing.SequentialIds
import dev.smartdialer.testing.data.FakePlaceRepository
import dev.smartdialer.testing.data.FakeSettingsStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Duration

class PlaceEditorViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val settings = FakeSettingsStore(PlaceSettings())
    private val places = FakePlaceRepository(settings)
    private val ids = SequentialIds()
    private val location = FakeLocation()
    private val handle = SavedStateHandle()

    private fun model(
        id: PlaceId? = null,
        repository: PlaceRepository = places,
        reader: LocationSource? = location,
        saved: SavedStateHandle = handle,
        visit: String = "first",
    ) = PlaceEditorViewModel(saved, id, repository, ids, reader).also { it.begin(visit) }

    private val PlaceEditorViewModel.draft get() = state.value.draft
    private val PlaceEditorViewModel.progress get() = state.value.progress

    private suspend fun all() = places.places().first()

    @Test
    fun addsANewPlaceWithEverythingChosen() = runTest(main.dispatcher) {
        val model = model()
        assertFalse(model.state.value.existing)
        model.edit {
            it.copy(
                name = "  Studio ",
                kind = PlaceKind.Work,
                region = texas,
                tag = " Work ",
                radiusMeters = 350,
                neverRecord = true,
            )
        }
        model.save()
        val saved = all().single()
        assertEquals("id-1", saved.id.value)
        assertEquals("Studio", saved.name)
        assertEquals("Work", saved.tag)
        assertEquals(PlaceKind.Work, saved.kind)
        assertEquals(350, saved.radiusMeters)
        assertTrue(saved.neverRecord)
        assertEquals(Finished(saved.id), model.progress.finished)
        // Ready for another new place.
        assertEquals(PlaceDraft(), model.draft)
        model.finishHandled()
        assertNull(model.progress.finished)
    }

    @Test
    fun aNameIsNeeded() = runTest(main.dispatcher) {
        val model = model()
        model.edit { it.copy(name = "   ") }
        assertFalse(model.state.value.canSave)
        model.save()
        assertEquals(0, all().size)
    }

    @Test
    fun changesAPlaceWhereItIs() = runTest(main.dispatcher) {
        places.save(office)
        places.save(gym)
        val model = model(office.id)
        assertTrue(model.state.value.existing)
        assertEquals("Office", model.draft.name)
        model.edit { it.copy(name = "Desk") }
        model.save()
        assertEquals(listOf(office.copy(name = "Desk"), gym), all())
        assertEquals("Desk", model.draft.name)
    }

    @Test
    fun deletingAlsoClearsTheChosenPlace() = runTest(main.dispatcher) {
        places.save(office)
        settings.update { it.copy(chosenPlace = office.id) }
        val model = model(office.id)
        model.delete()
        assertEquals(0, all().size)
        assertNull(settings.value.value.chosenPlace)
        assertEquals(Finished(null), model.progress.finished)
    }

    @Test
    fun anIdThatIsNotSavedEditsANewPlace() = runTest(main.dispatcher) {
        val model = model(PlaceId("gone"))
        assertFalse(model.state.value.existing)
        model.edit { it.copy(name = "Again") }
        model.save()
        assertEquals("id-1", all().single().id.value)
    }

    @Test
    fun theDraftOutlivesTheWindowAndTheProcess() = runTest(main.dispatcher) {
        places.save(office)
        val first = model(office.id)
        first.edit { it.copy(name = "Half typed", region = null, radiusMeters = 500, center = GeoPoint(1.0, 2.0)) }
        // A new ViewModel with the saved state is what a recreated process gives.
        val restored = model(office.id, saved = handle)
        assertEquals(first.draft, restored.draft)
        assertEquals("Half typed", restored.draft.name)
        assertNull(restored.draft.region)
    }

    @Test
    fun openingThePageAgainStartsFromTheSavedPlace() = runTest(main.dispatcher) {
        places.save(office)
        val model = model(office.id)
        model.edit { it.copy(name = "Dropped") }
        model.begin("first")
        assertEquals("Dropped", model.draft.name)
        model.begin("second")
        assertEquals("Office", model.draft.name)
    }

    @Test
    fun takesAPositionAndCanRemoveIt() = runTest(main.dispatcher) {
        val model = model()
        location.answer = fix(GeoPoint(5.0, 6.0), accuracy = 20.4)
        model.useCurrentLocation()
        assertEquals(GeoPoint(5.0, 6.0), model.draft.center)
        assertEquals(LocationStatus.Taken(20), model.progress.location)
        model.forgetLocation()
        assertNull(model.draft.center)
        assertEquals(LocationStatus.Idle, model.progress.location)
    }

    @Test
    fun refusesAPositionThatIsNotGoodEnough() = runTest(main.dispatcher) {
        val model = model()
        fun statusAfter(change: () -> Unit): LocationStatus {
            change()
            model.useCurrentLocation()
            assertNull(model.draft.center)
            return model.progress.location
        }
        assertEquals(LocationStatus.TooRough(250), statusAfter { location.answer = fix(accuracy = 250.0) })
        assertEquals(LocationStatus.NeedsPrecise, statusAfter { location.answer = fix(precision = Approximate) })
        assertEquals(
            LocationStatus.Failed(LocationProblem.NoAccuracy),
            statusAfter { location.answer = fix(accuracy = null) },
        )
        assertEquals(
            LocationStatus.Failed(LocationProblem.Stale),
            statusAfter { location.answer = fix(age = Duration.ofMinutes(10)) },
        )
        assertEquals(
            LocationStatus.Failed(LocationProblem.LocationOff),
            statusAfter { location.answer = failed(LocationProblem.LocationOff) },
        )
        assertEquals(
            LocationStatus.Failed(LocationProblem.Failed),
            statusAfter { location.thrown = IllegalStateException() },
        )
    }

    @Test
    fun withoutPermissionThePositionIsNotAskedFor() = runTest(main.dispatcher) {
        location.precision = null
        val model = model()
        model.useCurrentLocation()
        assertEquals(LocationStatus.Failed(LocationProblem.PermissionDenied), model.progress.location)
        assertEquals(0, location.asked)
    }

    @Test
    fun withoutAWayToReadThereIsNothingToUse() = runTest(main.dispatcher) {
        val model = model(reader = null)
        model.useCurrentLocation()
        assertEquals(LocationStatus.Idle, model.progress.location)
    }

    @Test
    fun aFailedSaveKeepsTheDraft() = runTest(main.dispatcher) {
        places.save(office)
        val model = model(office.id, repository = ReadOnlyPlaces(places))
        model.edit { it.copy(name = "Kept") }
        model.save()
        assertTrue(model.progress.saveFailed)
        assertFalse(model.progress.writing)
        assertNull(model.progress.finished)
        assertEquals("Kept", model.draft.name)
        model.delete()
        assertEquals(listOf(office), all())
    }

    @Test
    fun anUnreadablePlaceCannotBeSavedOver() = runTest(main.dispatcher) {
        val model = model(office.id, repository = BrokenPlaces)
        assertTrue(model.state.value.unreadable)
        model.edit { it.copy(name = "Over") }
        assertFalse(model.state.value.canSave)
        assertEquals(PlaceDraft(), model.draft)
    }
}
