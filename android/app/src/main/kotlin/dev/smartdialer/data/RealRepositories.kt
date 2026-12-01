package dev.smartdialer.data

import dev.smartdialer.domain.data.CallLogRepository
import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.data.RuleRepository

/**
 * The user's own data when the saved part cannot be used, such as after a lost key: the phone's
 * contacts and call log, and nothing else.
 */
internal fun realRepositories(
    contacts: ContactRepository,
    callLog: CallLogRepository,
    rules: RuleRepository = UnavailableRules,
) = Repositories(
    origin = DataOrigin.Real,
    contacts = contacts,
    callLog = callLog,
    notes = UnavailableNotes,
    transcripts = UnavailableTranscripts,
    recordings = UnavailableRecordings,
    messages = UnavailableMessages,
    personPrefs = UnavailablePersonPrefs,
    rules = rules,
    places = UnavailablePlaces,
    portraits = UnavailablePortraits,
    sounds = UnavailableSounds,
    settings = unavailableSettings(),
)
