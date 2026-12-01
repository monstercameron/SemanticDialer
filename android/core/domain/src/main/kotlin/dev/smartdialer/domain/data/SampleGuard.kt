/*
 * Keeps sample data out of the real bundle (ARCHITECTURE.md section 4). Every id of sample data,
 * file names included, starts with SAMPLE_ID_PREFIX. Ids of built-in tones and patterns are not
 * sample data and have no prefix.
 */
package dev.smartdialer.domain.data

import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.CallId
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.Greeting
import dev.smartdialer.model.LineId
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.NextStep
import dev.smartdialer.model.NumberListKind
import dev.smartdialer.model.Party
import dev.smartdialer.model.PatternId
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.PersonSound
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.RecordingId
import dev.smartdialer.model.SAMPLE_ID_PREFIX
import dev.smartdialer.model.SavedCall
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.model.VibrationPattern

/** Whether an id, as text, belongs to sample data. */
fun isSampleId(id: String): Boolean = id.startsWith(SAMPLE_ID_PREFIX)

/** A write to real data carried the id of sample data. */
class SampleIdException(val id: String) : IllegalArgumentException("Real data refuses the sample id $id")

private fun refuse(vararg ids: String?) = refuseAll(ids.asList())

private fun refuseAll(ids: Iterable<String?>) {
    ids.forEach { if (it != null && isSampleId(it)) throw SampleIdException(it) }
}

private fun refuseIn(call: SavedCall) = refuse((call.party as? Party.Known)?.person?.value, call.place?.place?.value)

private fun refuseSteps(steps: List<NextStep>) = refuseAll(steps.map { it.id.value })

private fun refuseIn(edit: NotesEdit) {
    when (edit) {
        is NotesEdit.SetCall -> refuseIn(edit.call)

        is NotesEdit.SetGeneratedSummary -> refuseSteps(edit.nextSteps)

        is NotesEdit.AddStep -> refuse(edit.step.id.value)

        is NotesEdit.SetStepText -> refuse(edit.id.value)

        is NotesEdit.SetStepDone -> refuse(edit.id.value)

        is NotesEdit.RemoveStep -> refuse(edit.id.value)

        is NotesEdit.AddTimedNote -> refuse(edit.note.id.value)

        is NotesEdit.RemoveTimedNote -> refuse(edit.id.value)

        is NotesEdit.SetHighlight -> refuse(edit.line.value)

        is NotesEdit.SetNote,
        is NotesEdit.AddSummaryPoint,
        is NotesEdit.SetSummaryPoint,
        is NotesEdit.RemoveSummaryPoint,
        is NotesEdit.AddTag,
        is NotesEdit.RemoveTag,
        NotesEdit.RestoreSummary,
        -> Unit
    }
}

private fun refuseIn(proof: TranscriptProof) = when (proof) {
    is TranscriptProof.LiveCall -> refuse(proof.grant.call.value)
    is TranscriptProof.StoredRecording -> refuse(proof.recording.value)
}

private fun refuseIn(sound: PersonSound) = refuse(sound.tone?.value, sound.pattern?.value)

private fun refuseIn(prefs: PersonPrefs) {
    refuse(prefs.person.value, prefs.sim?.value)
    refuseIn(prefs.sound)
}

private fun refuseIn(config: BlockingConfig) = refuseAll(config.rules.map { it.id.value })

private fun refuseIn(greeting: Greeting) = refuse(greeting.recording?.value)

internal class RealContacts(private val inner: ContactRepository) : ContactRepository by inner {
    override suspend fun setFavorite(id: PersonId, favorite: Boolean) {
        refuse(id.value)
        inner.setFavorite(id, favorite)
    }
}

internal class RealCallLog(private val inner: CallLogRepository) : CallLogRepository by inner {
    override suspend fun delete(ids: Set<CallId>) {
        refuseAll(ids.map { it.value })
        inner.delete(ids)
    }

    override suspend fun deleteHistory(person: PersonId) {
        refuse(person.value)
        inner.deleteHistory(person)
    }

    override suspend fun markSeen(ids: Set<CallId>) {
        refuseAll(ids.map { it.value })
        inner.markSeen(ids)
    }
}

internal class RealNotes(private val inner: CallNotesRepository) : CallNotesRepository by inner {
    override suspend fun create(id: CallId, call: SavedCall) {
        refuse(id.value)
        refuseIn(call)
        inner.create(id, call)
    }

    override suspend fun apply(id: CallId, edit: NotesEdit): Boolean {
        refuse(id.value)
        refuseIn(edit)
        return inner.apply(id, edit)
    }

    override suspend fun delete(id: CallId) {
        refuse(id.value)
        inner.delete(id)
    }
}

internal class RealTranscripts(private val inner: TranscriptRepository) : TranscriptRepository by inner {
    override suspend fun append(id: CallId, line: TranscriptLine, proof: TranscriptProof) {
        refuse(id.value, line.id.value)
        refuseIn(proof)
        inner.append(id, line, proof)
    }

    override suspend fun replace(id: CallId, lines: List<TranscriptLine>, proof: TranscriptProof) {
        refuse(id.value)
        refuseAll(lines.map { it.id.value })
        refuseIn(proof)
        inner.replace(id, lines, proof)
    }

    override suspend fun removeSuperseded(
        id: CallId,
        candidates: List<TranscriptLine>,
        proof: TranscriptProof.StoredRecording,
    ) {
        refuse(id.value)
        refuseAll(candidates.map { it.id.value })
        refuseIn(proof)
        inner.removeSuperseded(id, candidates, proof)
    }

    override suspend fun correct(id: CallId, line: LineId, text: String?): Boolean {
        refuse(id.value, line.value)
        return inner.correct(id, line, text)
    }

    override suspend fun restore(id: CallId) {
        refuse(id.value)
        inner.restore(id)
    }

    override suspend fun delete(id: CallId) {
        refuse(id.value)
        inner.delete(id)
    }
}

internal class RealRecordings(private val inner: RecordingRepository) : RecordingRepository by inner {
    override suspend fun delete(id: RecordingId) {
        refuse(id.value)
        inner.delete(id)
    }
}

internal class RealMessages(private val inner: MessageRepository) : MessageRepository by inner {
    override suspend fun markRead(id: MessageId) {
        refuse(id.value)
        inner.markRead(id)
    }

    override suspend fun delete(id: MessageId) {
        refuse(id.value)
        inner.delete(id)
    }
}

internal class RealPersonPrefs(private val inner: PersonPrefsRepository) : PersonPrefsRepository by inner {
    override suspend fun update(id: PersonId, change: (PersonPrefs) -> PersonPrefs) {
        refuse(id.value)
        inner.update(id) { change(it).also(::refuseIn) }
    }
}

internal class RealRules(private val inner: RuleRepository) : RuleRepository by inner {
    override suspend fun save(config: BlockingConfig) {
        refuseIn(config)
        inner.save(config)
    }

    override suspend fun update(change: (BlockingConfig) -> BlockingConfig) {
        inner.update { change(it).also(::refuseIn) }
    }

    override suspend fun importNumberList(kind: NumberListKind, file: FileRef, sourceName: String): NumberListImport {
        refuse(file.value)
        return inner.importNumberList(kind, file, sourceName)
    }
}

internal class RealPlaces(private val inner: PlaceRepository) : PlaceRepository by inner {
    override suspend fun save(place: Place) {
        refuse(place.id.value)
        inner.save(place)
    }

    override suspend fun delete(id: PlaceId) {
        refuse(id.value)
        inner.delete(id)
    }
}

internal class RealPortraits(private val inner: PortraitRepository) : PortraitRepository by inner {
    override suspend fun save(portrait: Portrait) {
        refuse(portrait.person.value, portrait.media?.file?.value)
        inner.save(portrait)
    }

    override suspend fun reset(id: PersonId) {
        refuse(id.value)
        inner.reset(id)
    }
}

internal class RealSounds(private val inner: SoundRepository) : SoundRepository by inner {
    override suspend fun save(pattern: VibrationPattern) {
        refuse(pattern.id.value)
        inner.save(pattern)
    }

    override suspend fun deletePattern(id: PatternId) {
        refuse(id.value)
        inner.deletePattern(id)
    }
}

private class CheckedStore<T : Any>(private val inner: SettingsStore<T>, private val check: (T) -> Unit) :
    SettingsStore<T> by inner {
    override suspend fun update(change: (T) -> T) {
        inner.update { change(it).also(check) }
    }
}

private fun <T : Any> SettingsStore<T>.checked(check: (T) -> Unit): SettingsStore<T> = CheckedStore(this, check)

/** The settings that hold ids, guarded; the others hold none. */
internal fun realSettings(inner: SettingsStores) = SettingsStores(
    appearance = inner.appearance,
    ring = inner.ring.checked { refuse(it.tone.value, it.pattern.value) },
    gestures = inner.gestures,
    screening = inner.screening.checked { refuse(it.voice?.value) },
    takeMessage = inner.takeMessage.checked {
        refuseIn(it.greeting)
        refuseIn(it.contactsGreeting)
    },
    replies = inner.replies,
    recording = inner.recording.checked { settings -> refuseAll(settings.selectedPeople.map { it.value }) },
    recordingRules = inner.recordingRules,
    places = inner.places.checked { refuse(it.chosenPlace?.value) },
    backup = inner.backup,
)
