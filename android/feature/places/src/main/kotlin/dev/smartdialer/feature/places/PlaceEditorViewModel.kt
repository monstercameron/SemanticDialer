package dev.smartdialer.feature.places

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.smartdialer.domain.data.PlaceRepository
import dev.smartdialer.domain.location.FixResult
import dev.smartdialer.domain.location.LocationFix
import dev.smartdialer.domain.location.LocationPrecision
import dev.smartdialer.domain.location.LocationProblem
import dev.smartdialer.domain.location.LocationSource
import dev.smartdialer.domain.location.ResolutionPolicy
import dev.smartdialer.domain.platform.IdSource
import dev.smartdialer.domain.recording.Reading
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Saving or deleting is done and the page can be left. [place] is the saved one, null if deleted. */
internal data class Finished(val place: PlaceId?)

/** What the editor knows besides the draft and the saved place. */
internal data class EditorProgress(
    val location: LocationStatus = LocationStatus.Idle,
    val writing: Boolean = false,
    val saveFailed: Boolean = false,
    val finished: Finished? = null,
)

/**
 * What the editor shows.
 *
 * @property existing Whether a saved place is being edited, so it can be deleted.
 * @property unreadable The place could not be read, so nothing may be saved over it.
 */
@Immutable
internal data class PlaceEditorState(
    val loading: Boolean = true,
    val unreadable: Boolean = false,
    val existing: Boolean = false,
    val draft: PlaceDraft = PlaceDraft(),
    val progress: EditorProgress = EditorProgress(),
) {
    val ready: Boolean get() = !loading && !unreadable
    val canSave: Boolean get() = ready && draft.name.isNotBlank() && !progress.writing
}

/**
 * Edits the place [id], or a new one when there is none or [id] is not saved. The draft outlives
 * the window and the process; [begin] throws it away when the page is opened afresh.
 *
 * [location] is null when the app gives no way to read the position.
 */
internal class PlaceEditorViewModel(
    private val handle: SavedStateHandle,
    private val id: PlaceId?,
    private val repository: PlaceRepository,
    private val ids: IdSource,
    private val location: LocationSource?,
) : ViewModel() {
    private val draft = MutableStateFlow(handle.readDraft())
    private val progress = MutableStateFlow(EditorProgress())
    private var locating: Job? = null

    private val source: StateFlow<Reading<Place?>?> = run {
        val saved: Flow<Place?> = if (id == null) flowOf(null) else repository.place(id)
        saved.asReading().stateIn(viewModelScope, SharingStarted.Eagerly, null)
    }

    val state: StateFlow<PlaceEditorState> = combine(source, draft, progress, ::stateOf)
        .stateIn(viewModelScope, SharingStarted.Eagerly, stateOf(source.value, draft.value, progress.value))

    private fun stateOf(read: Reading<Place?>?, edited: PlaceDraft?, now: EditorProgress): PlaceEditorState {
        val place = read?.valueOrNull
        return PlaceEditorState(
            loading = read == null,
            unreadable = read == Reading.Unreadable,
            existing = place != null,
            draft = edited ?: place?.let(PlaceDraft::of) ?: PlaceDraft(),
            progress = now,
        )
    }

    /**
     * Says which visit to the page this is. A recreated window gives the same [visit] and keeps the
     * draft; opening the page again gives another one and starts from the saved place.
     */
    fun begin(visit: String) {
        if (handle.get<String>(VISIT) == visit) return
        val first = handle.get<String>(VISIT) == null
        handle[VISIT] = visit
        if (!first) discard()
    }

    /** Changes the draft. Ignored until the saved place has been read. */
    fun edit(change: (PlaceDraft) -> PlaceDraft) {
        val read = source.value as? Reading.Value ?: return
        val current = draft.value ?: read.value?.let(PlaceDraft::of) ?: PlaceDraft()
        keep(change(current))
    }

    fun save() {
        val read = source.value as? Reading.Value ?: return
        val edited = draft.value ?: read.value?.let(PlaceDraft::of) ?: PlaceDraft()
        if (edited.name.isBlank() || progress.value.writing) return
        write {
            val place = edited.toPlace(read.value?.id ?: PlaceId(ids.newId()))
            repository.save(place)
            Finished(place.id)
        }
    }

    fun delete() {
        val place = source.value?.valueOrNull ?: return
        if (progress.value.writing) return
        write {
            repository.delete(place.id)
            Finished(null)
        }
    }

    /** The page has acted on [PlaceEditorState.progress]'s finished mark. */
    fun finishHandled() = progress.update { it.copy(finished = null) }

    /** Puts the phone's position in the draft, if it is good enough to be the middle of a place. */
    fun useCurrentLocation() {
        val reader = location ?: return
        if (locating?.isActive == true || source.value !is Reading.Value) return
        if (reader.access().precision == null) {
            report(LocationStatus.Failed(LocationProblem.PermissionDenied))
            return
        }
        report(LocationStatus.Reading)
        locating = viewModelScope.launch {
            when (val answer = read(reader)) {
                is FixResult.Failed -> report(LocationStatus.Failed(answer.problem))
                is FixResult.Fix -> take(answer.fix)
            }
        }
    }

    fun forgetLocation() {
        locating?.cancel()
        report(LocationStatus.Idle)
        edit { it.copy(center = null) }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun read(reader: LocationSource): FixResult = try {
        reader.currentFix()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        FixResult.Failed(LocationProblem.Failed)
    }

    private fun take(fix: LocationFix) {
        val accuracy = fix.accuracyMeters?.takeIf { it.isFinite() && it > 0 }
        val status = when {
            fix.precision != LocationPrecision.Precise -> LocationStatus.NeedsPrecise

            fix.age.isNegative || fix.age > ResolutionPolicy().maxFixAge ->
                LocationStatus.Failed(LocationProblem.Stale)

            accuracy == null -> LocationStatus.Failed(LocationProblem.NoAccuracy)

            // A middle that is further off than the smallest place could miss the place altogether.
            accuracy > MIN_RADIUS -> LocationStatus.TooRough(accuracy.roundToInt())

            else -> LocationStatus.Taken(accuracy.roundToInt())
        }
        if (status is LocationStatus.Taken) edit { it.copy(center = fix.point) }
        report(status)
    }

    private fun report(status: LocationStatus) = progress.update { it.copy(location = status) }

    private fun keep(next: PlaceDraft?) {
        handle.writeDraft(next)
        draft.value = next
    }

    private fun discard() {
        locating?.cancel()
        keep(null)
        progress.value = EditorProgress()
    }

    private fun write(change: suspend () -> Finished) {
        progress.update { it.copy(writing = true, saveFailed = false) }
        viewModelScope.launch {
            var result: Finished? = null
            val worked = saved { result = change() }
            if (worked) {
                // The next visit starts from what is saved, or blank for another new place.
                locating?.cancel()
                keep(null)
                progress.value = EditorProgress(finished = result)
            } else {
                progress.update { it.copy(writing = false, saveFailed = true) }
            }
        }
    }

    private companion object {
        const val VISIT = "draft.visit"
    }
}
