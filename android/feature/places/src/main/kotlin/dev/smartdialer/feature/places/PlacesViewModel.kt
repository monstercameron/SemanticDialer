package dev.smartdialer.feature.places

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.PlaceRepository
import dev.smartdialer.domain.data.SettingsStore
import dev.smartdialer.domain.location.PlaceFinding
import dev.smartdialer.domain.recording.Reading
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.PlaceSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * What the list of places shows.
 *
 * @property settings Unreadable settings are shown as tagging off and no chosen place.
 * @property here Where the user is: the chosen place in a sample, the phone's position for real.
 */
@Immutable
internal data class PlacesState(
    val origin: DataOrigin,
    val places: Reading<List<Place>>,
    val settings: Reading<PlaceSettings>,
    val here: PlaceFinding,
    val saveFailed: Boolean = false,
    /** What to ask for so that the place is known during calls, if anything. */
    val background: BackgroundNeed? = null,
) {
    val tagging: Boolean get() = settings.valueOrNull?.tagging == true

    /** The sample's chosen place, or null for "Location unavailable". */
    val chosen: PlaceId?
        get() {
            val id = settings.valueOrNull?.chosenPlace
            return places.valueOrNull?.firstOrNull { it.id == id }?.id
        }
}

/** The saved places and the choices about place tags. [state] is null until the first read. */
internal class PlacesViewModel(
    origin: DataOrigin,
    repository: PlaceRepository,
    private val settings: SettingsStore<PlaceSettings>,
    device: PlacesDevice?,
) : ViewModel() {
    private val asks = MutableStateFlow(0)
    private val saveFailed = MutableStateFlow(false)

    val state: StateFlow<PlacesState?> = run {
        val places = repository.places().asReading()
        val choices = settings.value.asReading()
        // Read again whenever the position is, as when the user returns from Android's settings.
        val background = combine(places, asks) { saved, _ ->
            backgroundNeed(origin, saved, device?.location?.access())
        }
        combine(
            places,
            choices,
            whereabouts(origin, places, choices, device, asks),
            saveFailed,
            background,
        ) { saved, chosen, here, failed, need -> PlacesState(origin, saved, chosen, here, failed, need) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_AFTER_MILLIS), null)
    }

    fun setTagging(on: Boolean) = change { it.copy(tagging = on) }

    /** Sample only: where to pretend to be. Null is "Location unavailable". */
    fun chooseHere(place: PlaceId?) = change { it.copy(chosenPlace = place) }

    /** Reads the phone's position again. */
    fun askAgain() = asks.update { it + 1 }

    private fun change(change: (PlaceSettings) -> PlaceSettings) {
        viewModelScope.launch { saveFailed.value = !saved { settings.update(change) } }
    }
}

/** Keeps reading through a rotation, and stops soon after the page is left. */
internal const val STOP_AFTER_MILLIS = 5_000L
