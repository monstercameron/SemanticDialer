package dev.smartdialer.feature.calls.preview

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.smartdialer.domain.data.NotesEdit
import dev.smartdialer.domain.data.NotesFilter
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.platform.IdSource
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallNotes
import dev.smartdialer.model.NextStep
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.SavedCall
import dev.smartdialer.model.StepId
import dev.smartdialer.model.TranscriptLine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration

/** Which call a note belongs to: its notes if it has any, and whom to start them for if not. */
@Immutable
internal data class NoteTarget(val call: CallId?, val person: PersonId?, val party: Party)

/**
 * The note field of one call. What is typed shows at once and is saved in order, so typing is never
 * overtaken by an older save.
 */
internal class NoteEditor(
    private val repositories: Repositories,
    private val ids: IdSource,
    private val time: TimeSource,
    private val scope: CoroutineScope,
    private var target: NoteTarget,
) {
    var text by mutableStateOf("")
        private set

    private var typed = false
    private val saving = Mutex()

    init {
        scope.launch {
            val saved = existing()?.let { repositories.notes.notes(it).first() }
            if (saved != null && !typed) text = saved.note
        }
    }

    /** The notes the target names, or else its person's latest. */
    private suspend fun existing(): CallId? = target.call ?: target.person?.let { person ->
        repositories.notes.list(NotesFilter(person), 1).first().firstOrNull()?.id
    }

    fun change(value: String) {
        typed = true
        text = value
        scope.launch {
            saving.withLock {
                val call = existing() ?: CallId(ids.newId())
                target = target.copy(call = call)
                // Notes that already exist are left as they are.
                repositories.notes.create(call, SavedCall(target.party, time.now(), Duration.ZERO))
                repositories.notes.apply(call, NotesEdit.SetNote(value))
            }
        }
    }
}

/** The notes of sample calls. A person's latest notes stand for the call being previewed. */
internal class PreviewNotes(
    private val repositories: Repositories,
    private val ids: IdSource,
    private val time: TimeSource,
    private val scope: CoroutineScope,
) {
    private val editors = HashMap<Any, NoteEditor>()

    fun latest(person: PersonId): Flow<CallNotes?> =
        repositories.notes.list(NotesFilter(person), 1).map { it.firstOrNull() }

    suspend fun latestId(person: PersonId?): CallId? = person?.let { latest(it).first()?.id }

    /** The notes of [call], or the most recent ones when it is null. */
    fun notes(call: CallId?): Flow<CallNotes?> = if (call != null) {
        repositories.notes.notes(call)
    } else {
        repositories.notes.list(NotesFilter(), 1).map { it.firstOrNull() }
    }

    /** The words of [person]'s latest call. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun transcript(person: PersonId?): Flow<List<TranscriptLine>> {
        if (person == null) return flowOf(emptyList())
        return latest(person).flatMapLatest { found ->
            found?.let { repositories.transcripts.lines(it.id) } ?: flowOf(emptyList())
        }
    }

    /** The editor kept for [target]'s person or call. */
    fun editor(target: NoteTarget): NoteEditor = editors.getOrPut(target.person ?: target.call ?: target.party) {
        NoteEditor(repositories, ids, time, scope, target)
    }

    /** Forgets the editors, for a new call. */
    fun forget() = editors.clear()

    fun addStep(call: CallId, text: String) {
        val wanted = text.trim()
        if (wanted.isEmpty()) return
        scope.launch { repositories.notes.apply(call, NotesEdit.AddStep(NextStep(StepId(ids.newId()), wanted))) }
    }

    fun setStepDone(call: CallId, step: StepId, done: Boolean) {
        scope.launch { repositories.notes.apply(call, NotesEdit.SetStepDone(step, done)) }
    }
}
