@file:OptIn(ExperimentalCoroutinesApi::class)

package dev.smartdialer.feature.sound.model

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.PersonPrefsRepository
import dev.smartdialer.domain.data.SettingsStore
import dev.smartdialer.domain.data.SoundRepository
import dev.smartdialer.feature.sound.device.DeviceTones
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonSound
import dev.smartdialer.model.RingMode
import dev.smartdialer.model.RingSettings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

/** How many contacts are listed at first, and added by "show more". */
internal const val PEOPLE_PAGE = 100

/** One contact; [own] is null for someone who rings like everyone. */
internal data class PersonRow(val id: PersonId, val name: String, val own: SoundSummary?)

internal data class SoundsState(
    val mode: RingMode,
    val startQuiet: Boolean,
    val everyone: SoundSummary,
    val people: List<PersonRow>,
    /** How many people have choices of their own. */
    val changed: Int,
    val morePeople: Boolean = false,
    val saveFailed: Boolean = false,
)

/** The page of everyone's ringing choices and the list of people. */
internal class SoundsViewModel(
    contacts: ContactRepository,
    prefs: PersonPrefsRepository,
    sounds: SoundRepository,
    private val ring: SettingsStore<RingSettings>,
    tones: DeviceTones,
) : ViewModel(),
    SoundPageModel {
    private val device = DeviceToneLoader(tones, viewModelScope)
    private val changes = Changes(viewModelScope)
    private val limit = MutableStateFlow(PEOPLE_PAGE)

    // One more than is shown tells whether there are more.
    private val listed = limit.flatMapLatest { count ->
        contacts.contacts(limit = count + 1).map { it.take(count) to (it.size > count) }
    }

    val state: StateFlow<SoundsState?> = combine(
        ring.value,
        sounds.catalog(),
        device.list,
        combine(listed, prefs.changed(), ::Pair),
        changes.failed,
    ) { settings, catalog, deviceTones, (listing, changed), failed ->
        val (people, more) = listing
        SoundsState(
            mode = settings.mode,
            startQuiet = settings.startQuiet,
            everyone = summaryOf(settings, catalog, deviceTones),
            people = people.map { contact ->
                val own = changed[contact.id]?.sound?.takeIf { it != PersonSound() }
                PersonRow(
                    contact.id,
                    contact.name,
                    own?.let { summaryOf(settings.withChoicesOf(it), catalog, deviceTones) },
                )
            },
            changed = changed.values.count { it.sound != PersonSound() },
            morePeople = more,
            saveFailed = failed,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MILLIS), null)

    fun setMode(mode: RingMode) = changes.make { ring.update { it.copy(mode = mode) } }

    fun setStartQuiet(startQuiet: Boolean) = changes.make { ring.update { it.copy(startQuiet = startQuiet) } }

    fun showMore() = limit.update { it + PEOPLE_PAGE }

    override fun resume() = device.refresh()

    override fun pause() = Unit
}

/** How long a page's data is kept up to date after the page stops looking. */
internal const val STOP_MILLIS = 5_000L
