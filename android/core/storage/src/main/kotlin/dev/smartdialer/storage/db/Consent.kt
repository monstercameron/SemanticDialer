package dev.smartdialer.storage.db

import dev.smartdialer.domain.recording.Reading
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.RecordingRuleSettings
import dev.smartdialer.model.RecordingSettings
import dev.smartdialer.model.RegionCode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOf

/** What to use when the database could not be opened: nothing can be read, so nothing is recorded. */
object UnavailableConsentReadings : ConsentReadings {
    override fun recordingRules(): Flow<Reading<RecordingRuleSettings>> = flowOf(Reading.Unreadable)

    override fun recordingSettings(): Flow<Reading<RecordingSettings>> = flowOf(Reading.Unreadable)

    override fun blockingRules(): Flow<Reading<BlockingConfig>> = flowOf(Reading.Unreadable)

    override fun places(): Flow<Reading<SavedPlaces>> = flowOf(Reading.Unreadable)

    override fun setRegion(person: PersonId): Flow<Reading<RegionCode?>> = flowOf(Reading.Unreadable)

    override fun unreadable(): Flow<Set<GuardedArea>> = flowOf(GuardedArea.entries.toSet())

    override suspend fun acknowledge(area: GuardedArea) = Unit
}

internal class RealConsentReadings(
    private val core: Core,
    private val choices: ChoiceTables,
    private val settings: RealSettings,
) : ConsentReadings {
    private fun lost(area: GuardedArea): Boolean = when (area) {
        GuardedArea.RecordingChoices -> settings.recordingRules.locked() || settings.recording.locked()
        GuardedArea.Places -> choices.places.unaccepted().isNotEmpty() || settings.places.locked()
        GuardedArea.PersonChoices -> choices.prefs.unaccepted().isNotEmpty()
        GuardedArea.BlockingRules -> choices.blocking.unaccepted().isNotEmpty()
    }

    /** What [block] answers, or unreadable when anything at all goes wrong. */
    private fun <T> reading(vararg tables: String, block: () -> Reading<T>): Flow<Reading<T>> = core
        .watch(*tables, Tables.ACK) {
            try {
                block()
            } catch (_: Exception) {
                Reading.Unreadable
            }
        }
        .catch { emit(Reading.Unreadable) }

    // Rules say what happens to a call, recording included, so lost ones stop recording too.
    private fun choicesLost() = lost(GuardedArea.RecordingChoices) || lost(GuardedArea.BlockingRules)

    override fun recordingRules(): Flow<Reading<RecordingRuleSettings>> = reading(Tables.SETTING, Tables.BLOCKING) {
        if (choicesLost()) Reading.Unreadable else Reading.Value(settings.recordingRules.load())
    }

    override fun recordingSettings(): Flow<Reading<RecordingSettings>> = reading(Tables.SETTING, Tables.BLOCKING) {
        if (choicesLost()) Reading.Unreadable else Reading.Value(settings.recording.load())
    }

    override fun blockingRules(): Flow<Reading<BlockingConfig>> = reading(Tables.BLOCKING) {
        if (lost(GuardedArea.BlockingRules)) {
            Reading.Unreadable
        } else {
            Reading.Value(choices.blocking.find(choices.blockingKey) ?: BlockingConfig())
        }
    }

    override fun places(): Flow<Reading<SavedPlaces>> = reading(Tables.PLACE, Tables.SETTING) {
        if (lost(GuardedArea.Places)) return@reading Reading.Unreadable
        val places = choices.places.list(order = listOf(Order("position"), Order("id")))
        val chosen = settings.places.load().chosenPlace
        // A chosen place that cannot be found might be one where nothing may be recorded.
        if (chosen != null && places.none { it.id == chosen }) {
            Reading.Unreadable
        } else {
            Reading.Value(SavedPlaces(places, chosen))
        }
    }

    override fun setRegion(person: PersonId): Flow<Reading<RegionCode?>> = reading(Tables.PERSON_PREF) {
        if (lost(GuardedArea.PersonChoices)) {
            Reading.Unreadable
        } else {
            Reading.Value(choices.prefs.find(choices.personKey(person))?.region)
        }
    }

    override fun unreadable(): Flow<Set<GuardedArea>> = core.watch(
        Tables.SETTING,
        Tables.PLACE,
        Tables.PERSON_PREF,
        Tables.BLOCKING,
        Tables.ACK,
    ) { GuardedArea.entries.filter(::lost).toSet() }

    override suspend fun acknowledge(area: GuardedArea) = core.write {
        when (area) {
            GuardedArea.RecordingChoices -> {
                settings.recordingRules.acknowledge()
                settings.recording.acknowledge()
            }

            GuardedArea.Places -> {
                choices.places.accept()
                settings.places.acknowledge()
            }

            GuardedArea.PersonChoices -> choices.prefs.accept()

            GuardedArea.BlockingRules -> choices.blocking.accept()
        }
    }
}
