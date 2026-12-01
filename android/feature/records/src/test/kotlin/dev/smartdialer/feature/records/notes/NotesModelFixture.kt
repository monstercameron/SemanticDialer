package dev.smartdialer.feature.records.notes

import dev.smartdialer.domain.data.CallNotesRepository
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.feature.records.FakeActions
import dev.smartdialer.feature.records.common.valueOrNull
import dev.smartdialer.feature.records.player.SimulatedPlayer
import dev.smartdialer.model.CallId
import dev.smartdialer.testing.SequentialIds
import dev.smartdialer.testing.data.FakeRepositories
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent

/** A call notes model over fakes, with its state being read. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class NotesModelFixture(val data: FakeRepositories = FakeRepositories()) {
    val actions = FakeActions()
    val tagging = MutableStateFlow(true)

    fun TestScope.model(
        id: String?,
        inFront: Boolean = true,
        origin: DataOrigin = DataOrigin.Real,
        notes: CallNotesRepository = data.notes,
    ): CallNotesViewModel {
        val source = CallNotesSource(
            origin = origin,
            notes = notes,
            transcripts = data.transcripts,
            recordings = data.recordings,
            callLog = data.callLog,
            contacts = data.contacts,
            places = data.places,
            tagging = tagging,
        )
        val model = CallNotesViewModel(
            id = id?.let(::CallId),
            source = source,
            notes = notes,
            transcripts = data.transcripts,
            recordings = data.recordings,
            ids = SequentialIds(),
            actions = actions,
            capability = flowOf(NotesCapability()),
            players = ::SimulatedPlayer,
        )
        model.setFront(inFront)
        backgroundScope.launch { model.state.collect {} }
        runCurrent()
        return model
    }
}

internal val CallNotesViewModel.call: NotesShown.Call get() = state.value.load.valueOrNull as NotesShown.Call
