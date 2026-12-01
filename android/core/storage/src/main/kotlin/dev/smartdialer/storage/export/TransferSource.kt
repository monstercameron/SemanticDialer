package dev.smartdialer.storage.export

import dev.smartdialer.domain.export.UnreadableArea
import dev.smartdialer.storage.db.ChoiceTables
import dev.smartdialer.storage.db.Core
import dev.smartdialer.storage.db.RealSettings
import dev.smartdialer.storage.db.RecordTables
import dev.smartdialer.storage.db.SearchIndex

/**
 * The parts of the real database that export and import work on. Only the user's real data has one,
 * so the sample data cannot be exported.
 */
internal class TransferSource(
    val core: Core,
    val settings: RealSettings,
    val choices: ChoiceTables,
    val records: RecordTables,
    val index: SearchIndex,
) {
    /**
     * The areas with something unreadable that the user has not acknowledged. Call inside a
     * transaction.
     */
    fun blockedAreas(): Set<UnreadableArea> = UnreadableArea.entries.filter { area ->
        when (area) {
            UnreadableArea.RecordingChoices -> settings.recordingRules.locked() || settings.recording.locked()
            UnreadableArea.Places -> choices.places.unaccepted().isNotEmpty() || settings.places.locked()
            UnreadableArea.PersonChoices -> choices.prefs.unaccepted().isNotEmpty()
            UnreadableArea.BlockingRules -> choices.blocking.unaccepted().isNotEmpty()
        }
    }.toSet()
}
