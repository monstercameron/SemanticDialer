package dev.smartdialer.feature.records.notes

import dev.smartdialer.domain.data.CallLogRepository
import dev.smartdialer.domain.data.CallNotesRepository
import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.NotesFilter
import dev.smartdialer.domain.data.PlaceRepository
import dev.smartdialer.domain.data.RecordingRepository
import dev.smartdialer.domain.data.TranscriptRepository
import dev.smartdialer.domain.data.personId
import dev.smartdialer.feature.records.common.who
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallNotes
import dev.smartdialer.model.SavedCall
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.Duration

/** Puts together what is known about one call. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class CallNotesSource(
    private val origin: DataOrigin,
    private val notes: CallNotesRepository,
    private val transcripts: TranscriptRepository,
    private val recordings: RecordingRepository,
    private val callLog: CallLogRepository,
    private val contacts: ContactRepository,
    private val places: PlaceRepository,
    private val tagging: Flow<Boolean>,
) {
    /**
     * The notes of [id], or of the newest call when null. When [inFront] is false, as in an empty
     * detail pane, a call without notes also gives way to the newest.
     */
    fun shown(id: CallId?, inFront: Boolean): Flow<NotesShown> = if (id == null) {
        newest()
    } else {
        notes.notes(id).flatMapLatest { own ->
            when {
                own != null -> detail(own)
                inFront -> missing(id)
                else -> newest()
            }
        }
    }

    private fun newest(): Flow<NotesShown> =
        combine(recordings.recordings(1), notes.list(NotesFilter(), 1)) { audio, written ->
            audio.firstOrNull()?.call ?: written.firstOrNull()?.id
        }.flatMapLatest { id ->
            if (id == null) {
                flowOf(NotesShown.Missing(null))
            } else {
                notes.notes(id).flatMapLatest { own -> own?.let(::detail) ?: missing(id) }
            }
        }

    private fun missing(id: CallId): Flow<NotesShown> =
        callLog.call(id).map { NotesShown.Missing(id, canStart = it != null) }

    private fun detail(own: CallNotes): Flow<NotesShown> {
        val party = own.call.party
        val people = contacts.people(setOfNotNull(party.personId))
        val region = own.call.place?.let { tag -> places.place(tag.place).map { it?.region } } ?: flowOf(null)
        return combine(
            people,
            transcripts.lines(own.id),
            recordings.forCall(own.id),
            tagging,
            region,
        ) { known, lines, audio, tags, yourRegion ->
            val who = party.who(own.call.name ?: known[party.personId]?.name)
            val recording = audio.firstOrNull()
            val recordedSides = own.consent.flatMap { it.sides }.distinct()
            val sample = origin == DataOrigin.Sample
            NotesShown.Call(
                notes = own,
                who = who,
                lines = lines,
                recording = recording,
                playable = recording != null || (sample && own.call.duration > Duration.ZERO),
                tagging = tags,
                sides = when {
                    recordedSides.isNotEmpty() -> recordedSides
                    sample && own.consent.isNotEmpty() -> sampleSides(yourRegion, who.number?.raw)
                    else -> emptyList()
                },
            )
        }
    }

    /** Starts empty notes for a call in the history. False when it is not in the history. */
    suspend fun start(id: CallId): Boolean {
        val entry = callLog.call(id).first() ?: return false
        val number = entry.party.who().number
        val name = number?.let { contacts.lookup(it)?.name }
        notes.create(id, SavedCall(entry.party, entry.startedAt, entry.duration, name, entry.place))
        return true
    }
}
