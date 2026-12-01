package dev.smartdialer.data

import dev.smartdialer.domain.data.CallLogRepository
import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.Repositories

/**
 * The user's own data: the phone's contacts and call log, and nothing else until core:storage can
 * keep it. Replace one Unavailable object at a time here.
 */
internal fun realRepositories(contacts: ContactRepository, callLog: CallLogRepository) = Repositories(
    origin = DataOrigin.Real,
    contacts = contacts,
    callLog = callLog,
    notes = UnavailableNotes,
    transcripts = UnavailableTranscripts,
    recordings = UnavailableRecordings,
    messages = UnavailableMessages,
    personPrefs = UnavailablePersonPrefs,
    rules = UnavailableRules,
    places = UnavailablePlaces,
    portraits = UnavailablePortraits,
    sounds = UnavailableSounds,
    settings = unavailableSettings(),
)
