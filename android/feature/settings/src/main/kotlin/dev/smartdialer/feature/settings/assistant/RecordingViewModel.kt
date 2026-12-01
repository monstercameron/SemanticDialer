package dev.smartdialer.feature.settings.assistant

import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.SettingsStore
import dev.smartdialer.feature.settings.common.SettingsViewModel
import dev.smartdialer.model.Contact
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.RecordingSettings
import dev.smartdialer.model.Retention
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

internal class RecordingViewModel(
    private val store: SettingsStore<RecordingSettings>,
    contactRepository: ContactRepository,
) : SettingsViewModel() {
    val settings: StateFlow<RecordingSettings> = store.value

    /** Everyone who can be chosen, or null while they are being read. Read only while asked for. */
    val contacts: StateFlow<List<Contact>?> = contactRepository.contacts()
        .map<_, List<Contact>?> { it }
        .onStart { emit(null) }
        .catch { emit(emptyList()) }
        .asState(null)

    fun setUnknownNumbers(on: Boolean) = change { it.copy(unknownNumbers = on) }

    fun setAllContacts(on: Boolean) = change { it.copy(allContacts = on) }

    fun setSelected(person: PersonId, selected: Boolean) = change {
        val people = if (selected) it.selectedPeople + person else it.selectedPeople - person
        it.copy(selectedPeople = people)
    }

    fun setTranscribe(on: Boolean) = change { it.copy(transcribe = on) }

    fun setSummarize(on: Boolean) = change { it.copy(summarize = on) }

    fun setRetention(retention: Retention) = change { it.copy(retention = retention) }

    private fun change(change: (RecordingSettings) -> RecordingSettings) = save { store.update(change) }
}
