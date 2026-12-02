package dev.smartdialer.feature.portraits

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.smartdialer.domain.data.ContactPictureSync
import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.PortraitRepository
import dev.smartdialer.domain.data.defaultPortrait
import dev.smartdialer.model.Portrait
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** How long reading continues after the page leaves the screen, such as while the phone folds. */
internal const val KEEP_READING_MILLIS = 5_000L

/** One contact and the portrait their calls show. */
@Immutable
internal data class GalleryEntry(val name: String, val portrait: Portrait)

@Immutable
internal data class GalleryState(val loading: Boolean = true, val entries: List<GalleryEntry> = emptyList()) {
    /** How many people have a photo, GIF or video. */
    val pictured: Int get() = entries.count { it.portrait.type.usesFile }
}

/** Everyone's portraits. Opening it also clears away files that an interrupted change left. */
internal class PortraitGalleryViewModel(
    contacts: ContactRepository,
    portraits: PortraitRepository,
    files: PortraitFiles?,
    compute: CoroutineDispatcher = Dispatchers.Default,
    contactPictures: ContactPictureSync? = null,
) : ViewModel() {
    val state: StateFlow<GalleryState> =
        combine(contacts.contacts(), portraits.saved()) { people, saved ->
            val entries = people.map { GalleryEntry(it.name, saved[it.id] ?: defaultPortrait(it.id)) }
            GalleryState(loading = false, entries = entries)
        }
            .flowOn(compute)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(KEEP_READING_MILLIS), GalleryState())

    init {
        if (files != null) {
            viewModelScope.launch {
                try {
                    // Only after the saved portraits were read, so that nothing in use is removed.
                    val sweep: suspend () -> Unit = {
                        val used = portraits.saved().first().values.mapNotNull { it.media?.file }.toSet()
                        files.sweep(used)
                    }
                    if (contactPictures == null) sweep() else contactPictures.whenIdle(sweep)
                } catch (stopped: CancellationException) {
                    throw stopped
                } catch (_: Exception) {
                    // Tidying up can wait for the next visit.
                }
            }
        }
    }
}
