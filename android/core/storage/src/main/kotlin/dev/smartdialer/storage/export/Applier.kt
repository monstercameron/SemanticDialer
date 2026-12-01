/*
 * Saves a checked file's data. The conflict rules are in docs/export-format.md and, where two
 * versions of one thing are combined, in MergeRules.kt of the domain module.
 */
package dev.smartdialer.storage.export

import dev.smartdialer.domain.export.ExportCategory
import dev.smartdialer.domain.export.ExportOptions
import dev.smartdialer.domain.export.ImportMode
import dev.smartdialer.domain.export.ImportReport
import dev.smartdialer.domain.export.mergeBlocking
import dev.smartdialer.domain.export.mergeMessage
import dev.smartdialer.domain.export.mergePlace
import dev.smartdialer.domain.export.mergePrefs
import dev.smartdialer.domain.export.mergeRecordingRules
import dev.smartdialer.model.CallId
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.RecordingRuleSettings
import dev.smartdialer.storage.db.Order
import dev.smartdialer.storage.db.SavedConsent
import dev.smartdialer.storage.db.SavedMessage
import dev.smartdialer.storage.db.Tables

/**
 * Used once, inside one write of the database, so that all of it is saved or none of it.
 *
 * @param added the new files put aside for this import, still marked to be removed
 */
internal class Applier(
    private val source: TransferSource,
    private val bundle: Bundle,
    private val options: ExportOptions,
    private val mode: ImportMode,
    private val added: Collection<FileRef>,
) {
    private val core = source.core
    private val records = source.records
    private val choices = source.choices
    private val saved = mutableMapOf<ExportCategory, Int>()
    private val kept = mutableMapOf<ExportCategory, Int>()

    private fun count(category: ExportCategory, taken: Boolean, items: Int = 1) {
        if (items > 0) {
            val into = if (taken) saved else kept
            into[category] = (into[category] ?: 0) + items
        }
    }

    fun apply(): ImportReport {
        val filesBefore = ownedFiles()
        val callsBefore = writtenCalls()
        if (mode == ImportMode.Replace) clear()
        // A recording or message cannot be stored before its consent record.
        val consents = bundle.consents.associate { it.id to records.saveConsent(it.call, it.record) }
        settings()
        sounds()
        people()
        places()
        blocking()
        written()
        recordings(consents)
        messages(consents)
        bundle.consents.map { it.call }.toSet().forEach(records::forgetConsentIfUnused)
        val filesAfter = ownedFiles()
        (filesBefore - filesAfter).forEach(core::deleteLater)
        added.filter { it in filesAfter }.forEach(core::keepFile)
        (callsBefore + writtenCalls()).forEach(source.index::changed)
        source.index.peopleChanged()
        return ImportReport(saved, kept)
    }

    /** The files that something saved refers to. */
    private fun ownedFiles(): Set<FileRef> {
        val greetings = source.settings.takeMessage.readable()
            ?.let { listOfNotNull(it.greeting.recording, it.contactsGreeting.recording) }
            .orEmpty()
        return (
            records.recordings.list().map { it.audio } +
                records.messages.list().mapNotNull { it.message.audio } +
                choices.tones.list().mapNotNull { it.file } +
                choices.portraits.list().mapNotNull { it.media?.file } +
                greetings
            ).toSet()
    }

    private fun writtenCalls(): Set<CallId> =
        (records.notes.list().map { it.id } + records.lines.list().map { it.call }).toSet()

    /**
     * Takes away what the file is to stand in place of. A file made without audio or without words
     * says nothing about this phone's, so they stay. Unreadable rows are kept, out of use.
     */
    private fun clear() {
        val everything = mapOf<String, Any?>()
        val carried = bundle.settings.map { it.name }.toSet()
        source.settings.all.filterNot { it.name in carried }.forEach { it.reset() }
        records.notes.clear(everything)
        if (options.includeTranscripts) records.lines.clear(everything)
        if (options.includeRecordings) records.recordings.clear(everything)
        // A message holds both, so messages are combined unless the file has both.
        if (options.includeRecordings && options.includeTranscripts) records.messages.clear(everything)
        removeUnusedConsents()
        choices.prefs.clear(everything)
        choices.portraits.clear(everything)
        choices.places.clear(everything)
        choices.blocking.clear(everything)
        choices.tones.clear(everything)
        choices.patterns.clear(everything)
    }

    private fun removeUnusedConsents() {
        core.db.select(Tables.CONSENT, mapOf("live" to 1L)).forEach { row ->
            if (records.consents.read(row) == null) return@forEach
            val named = listOf(Tables.RECORDING, Tables.MESSAGE)
                .any { core.db.select(it, mapOf("consent_id" to row.id), limit = 1).isNotEmpty() }
            val words = core.db.select(Tables.LINE, mapOf("call_key" to row.blob("call_key")), limit = 1)
            if (!named && words.isEmpty()) core.db.delete(Tables.CONSENT, mapOf("id" to row.id))
        }
    }

    private fun settings() = bundle.settings.forEach { count(ExportCategory.Settings, save(it)) }

    /** False when this phone's settings stay as they are. */
    private fun <T : Any> save(setting: SettingValue<T>): Boolean {
        val local = if (mode == ImportMode.Merge) setting.store.readable() else null
        if (local == null) {
            setting.save()
            return true
        }
        val imported: Any = setting.value
        if (local !is RecordingRuleSettings || imported !is RecordingRuleSettings) return false
        val merged = mergeRecordingRules(local, imported)
        if (merged == local) return false
        @Suppress("UNCHECKED_CAST")
        setting.store.put(merged as T)
        return true
    }

    private fun sounds() {
        bundle.tones.forEach { tone ->
            val new = choices.tones.find(choices.toneKey(tone.id)) == null
            val file = checkNotNull(tone.file)
            if (new) choices.tones.put(tone, mapOf("file_key" to records.fileKey(file)))
            count(ExportCategory.Ringtones, new)
        }
        bundle.patterns.forEach { pattern ->
            val new = choices.patterns.find(choices.patternKey(pattern.id)) == null
            if (new) choices.patterns.put(pattern)
            count(ExportCategory.Vibrations, new)
        }
    }

    private fun people() {
        bundle.prefs.forEach { imported ->
            val local = choices.prefs.find(choices.personKey(imported.person))
            val next = if (local == null) imported else mergePrefs(local, imported)
            if (next != local) choices.savePrefs(next)
            count(ExportCategory.PersonChoices, next != local)
        }
        bundle.portraits.forEach { portrait ->
            val new = choices.portraits.find(choices.personKey(portrait.person)) == null
            if (new) choices.portraits.put(portrait)
            count(ExportCategory.Portraits, new)
        }
    }

    private fun places() {
        val last = core.db.select(Tables.PLACE, order = listOf(Order("position", descending = true)), limit = 1)
        var position = last.singleOrNull()?.long("position")?.plus(1) ?: 0L
        bundle.places.forEach { imported ->
            val local = choices.places.find(choices.placeKey(imported.id))
            if (local == null) {
                choices.places.put(imported, mapOf("position" to position++))
                count(ExportCategory.Places, true)
            } else {
                val next = mergePlace(local, imported)
                if (next != local) choices.places.put(next)
                count(ExportCategory.Places, next != local)
            }
        }
    }

    private fun blocking() {
        val imported = bundle.blocking.singleOrNull() ?: return
        val local = choices.blocking.find(choices.blockingKey)
        val next = if (local == null) imported else mergeBlocking(local, imported)
        if (next != local) choices.blocking.put(next)
        val total = imported.rules.size + imported.blockedNumbers.size
        val taken = next.rules.size + next.blockedNumbers.size -
            (local?.let { it.rules.size + it.blockedNumbers.size } ?: 0)
        count(ExportCategory.BlockingRules, true, taken)
        count(ExportCategory.BlockingRules, false, total - taken)
    }

    /** Notes and words. A call's transcript is taken whole or not at all. */
    private fun written() {
        bundle.notes.forEach { notes ->
            val new = records.notes.find(records.callKey(notes.id)) == null
            if (new) records.notes.put(notes, records.notesColumns(notes))
            count(ExportCategory.CallNotes, new)
        }
        bundle.lines.groupBy { it.call }.forEach { (call, lines) ->
            val key = records.callKey(call)
            val new = records.lines.list(mapOf("call_key" to key), limit = 1).isEmpty()
            if (new) lines.forEach { records.lines.put(it, mapOf("call_key" to key)) }
            count(ExportCategory.TranscriptLines, new, lines.size)
        }
    }

    private fun recordings(consents: Map<String, Pair<Long, SavedConsent>>) {
        bundle.recordings.forEach { recording ->
            val new = records.recordings.find(records.recordingKey(recording.id)) == null
            if (new) {
                val (row, consent) = consents.getValue(recording.consentId)
                records.recordings.put(
                    recording.copy(consentId = consent.id),
                    mapOf(
                        "call_key" to records.callKey(recording.call),
                        "time" to recording.startedAt.toEpochMilli(),
                        "consent_id" to row,
                        "file_key" to records.fileKey(recording.audio),
                    ),
                )
            }
            count(ExportCategory.Recordings, new)
        }
    }

    private fun messages(consents: Map<String, Pair<Long, SavedConsent>>) {
        bundle.messages.forEach { imported ->
            val consent = imported.consentId?.let(consents::getValue)
            val local = records.messages.find(records.messageKey(imported.message.id))
            if (local == null) {
                records.messages.put(
                    SavedMessage(imported.message, consent?.second?.id),
                    records.messageColumns(imported.message, consent?.first),
                )
                count(ExportCategory.Messages, true)
                return@forEach
            }
            val message = mergeMessage(local.message, imported.message)
            val changed = message != local.message
            if (changed) {
                val columns = records.messageColumns(message, consent?.first)
                records.messages.put(
                    SavedMessage(message, local.consentId ?: consent?.second?.id),
                    // A consent record this message already has stays the one it names.
                    if (local.consentId == null) columns else columns - "consent_id",
                )
            }
            count(ExportCategory.Messages, changed)
        }
    }
}
