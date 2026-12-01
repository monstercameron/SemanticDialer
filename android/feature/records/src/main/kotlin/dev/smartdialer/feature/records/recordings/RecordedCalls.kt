package dev.smartdialer.feature.records.recordings

import androidx.compose.runtime.Immutable
import dev.smartdialer.domain.data.CallLogRepository
import dev.smartdialer.domain.data.CallNotesRepository
import dev.smartdialer.domain.data.NotesFilter
import dev.smartdialer.domain.data.RecordingRepository
import dev.smartdialer.domain.data.SearchField
import dev.smartdialer.domain.data.SearchHit
import dev.smartdialer.feature.records.common.Who
import dev.smartdialer.feature.records.common.who
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallNotes
import dev.smartdialer.model.Recording
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.Duration
import java.time.Instant

/** One call in the list of recordings or of search results. */
@Immutable
internal data class RecordingRow(
    val call: CallId,
    val who: Who,
    val startedAt: Instant,
    val duration: Duration,
    /** The place's name, left out when place tagging is off. */
    val place: String?,
    /** The first summary point, or for a search result the text that matched. */
    val line: String?,
    val matched: Boolean = false,
)

/** How many calls' notes are looked through for those to list, before asking one by one. */
private const val NOTES_READ = 500

/** What the app knows about one listed call. */
private data class Known(val call: CallId, val notes: CallNotes?, val entry: CallEntry?)

/**
 * The calls that were recorded, newest first: those with saved audio, and those whose notes say
 * recording was allowed, whose audio may since have been removed.
 */
internal class RecordedCalls(
    private val recordings: RecordingRepository,
    private val notes: CallNotesRepository,
    private val callLog: CallLogRepository,
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    fun list(limit: Int, tagging: Boolean): Flow<List<RecordingRow>> =
        combine(recordings.recordings(limit), notes.list(NotesFilter(), NOTES_READ)) { audio, written ->
            audio to written
        }.flatMapLatest { (audio, written) ->
            val byCall = written.associateBy { it.id }
            val recorded = audio.groupBy { it.call }
            // Notes beyond the ones read, or calls that have no notes yet.
            val others = recorded.keys.filter { it !in byCall }.map { id ->
                combine(notes.notes(id), callLog.call(id)) { own, entry -> Known(id, own, entry) }
            }
            val found = if (others.isEmpty()) flowOf(emptyList()) else combine(others) { it.toList() }
            val listed = written.filter { it.id in recorded || it.consent.isNotEmpty() }
                .map { Known(it.id, it, null) }
            found.map { extra ->
                (listed + extra)
                    .map { row(it, recorded[it.call].orEmpty(), tagging) }
                    .sortedByDescending { it.startedAt }
                    .take(limit)
            }
        }

    private fun row(known: Known, audio: List<Recording>, tagging: Boolean): RecordingRow {
        val saved = known.notes?.call
        val entry = known.entry
        val party = saved?.party ?: entry?.party
        // A call known only by its sound began with its first recording, and all of them count.
        val heardFrom = audio.minOfOrNull { it.startedAt }
        val heard = audio.fold(Duration.ZERO) { sum, recording -> sum + recording.duration }
        return RecordingRow(
            call = known.call,
            who = party?.who(saved?.name) ?: Who(null, null, null),
            startedAt = saved?.startedAt ?: entry?.startedAt ?: heardFrom ?: Instant.EPOCH,
            duration = saved?.duration ?: entry?.duration ?: heard,
            place = (saved?.place ?: entry?.place)?.name?.takeIf { tagging },
            line = known.notes?.summary?.firstOrNull { it.isNotBlank() },
        )
    }

    /**
     * The calls whose notes or transcript contain [query], newest first. [listed] adds the listed
     * calls known only by a number that contains it.
     */
    suspend fun search(query: String, limit: Int, tagging: Boolean, listed: List<RecordingRow>): List<RecordingRow> {
        val fields = SearchField.entries.filter { tagging || (it != SearchField.Tag && it != SearchField.Place) }
        val hits = notes.search(query, limit, fields).map { row(it, tagging) }
        val found = hits.map { it.call }.toSet()
        val wanted = query.trim()
        val byNumber = listed.mapNotNull { row ->
            val number = row.who.number?.raw
            if (row.call !in found && row.who.name == null && number != null && wanted in number) {
                row.copy(line = number, matched = true)
            } else {
                null
            }
        }
        return (hits + byNumber).sortedByDescending { it.startedAt }.take(limit)
    }

    private fun row(hit: SearchHit, tagging: Boolean) = RecordingRow(
        call = hit.call,
        who = hit.saved.party.who(hit.saved.name),
        startedAt = hit.saved.startedAt,
        duration = hit.saved.duration,
        place = hit.saved.place?.name?.takeIf { tagging },
        line = hit.text,
        matched = true,
    )
}
