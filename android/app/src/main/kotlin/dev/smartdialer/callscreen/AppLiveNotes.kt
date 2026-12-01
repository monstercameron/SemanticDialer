// The note typed during a real call, kept with the saved call notes.

package dev.smartdialer.callscreen

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.smartdialer.domain.data.CallNotesRepository
import dev.smartdialer.domain.data.NotesEdit
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.feature.calls.LiveNote
import dev.smartdialer.feature.calls.LiveNotes
import dev.smartdialer.model.CallId
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.SavedCall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.yield
import java.time.Duration
import java.time.Instant

/**
 * The notes of the live calls. A note belongs to the call whose id it was asked for with, whichever
 * call is in front when it is saved, and what was typed is saved also if the call ends meanwhile.
 * Nothing is saved for a call that was never there. Main thread only; [scope] outlives the screens.
 */
internal class AppLiveNotes(
    private val notes: CallNotesRepository,
    private val calls: StateFlow<List<PhoneCall>>,
    private val nameOf: suspend (PhoneNumber) -> String?,
    private val time: TimeSource,
    private val scope: CoroutineScope,
) : LiveNotes {
    private val open = HashMap<CallId, Note>()
    private val saving = Mutex()
    private var following = false

    override fun of(call: CallId): LiveNote = open.getOrPut(call) { Note(call).also { it.load() } }

    private inner class Note(private val id: CallId) : LiveNote {
        override var text by mutableStateOf("")
            private set
        override var notSaved by mutableStateOf(false)
            private set

        private var typed = false

        /** What is saved about the call, as it was when first seen here. */
        private var about: Pair<Party, Instant>? = null

        /** When the call connected, once it has. */
        private var connectedAt: Instant? = null

        init {
            see()
        }

        private fun see() {
            val call = calls.value.firstOrNull { it.id == id } ?: return
            connectedAt = call.connectedAt ?: connectedAt
            if (about == null) {
                // A conference has no single other person.
                val party = call.party.takeUnless { call.isConference } ?: Party.Hidden
                about = party to (call.connectedAt ?: time.now())
            }
        }

        fun load() {
            scope.launch {
                // Asked for while the screen is being drawn, which the answer must not interrupt.
                yield()
                val saved = quietly { notes.notes(id).first() } ?: return@launch
                if (!typed) text = saved.note
            }
        }

        override fun change(text: String) {
            see()
            // Never a call here: there is nothing the words could belong to.
            val (party, startedAt) = about ?: return
            typed = true
            this.text = text
            follow()
            scope.launch {
                saving.withLock {
                    val ok = quietly {
                        val name = (party as? Party.Known)?.let { quietly { nameOf(it.number) } }
                        // Notes that already exist are left as they are.
                        notes.create(id, SavedCall(party, startedAt, Duration.ZERO, name))
                        // The latest words, so that an older save never overtakes them.
                        notes.apply(id, NotesEdit.SetNote(this@Note.text))
                    }
                    notSaved = ok != true
                }
            }
        }

        /** The call has gone: its length goes on its notes, unless something has put it there. */
        fun ended() {
            val connected = connectedAt ?: return
            if (!typed) return
            val lasted = Duration.between(connected, time.now()).coerceAtLeast(Duration.ZERO)
            scope.launch {
                saving.withLock {
                    quietly {
                        val saved = notes.notes(id).first() ?: return@quietly
                        if (saved.call.duration.isZero) {
                            notes.apply(id, NotesEdit.SetCall(saved.call.copy(duration = lasted)))
                        }
                    }
                }
            }
        }

        fun heard() = see()
    }

    /** Watches for the calls with notes to connect and to end. */
    private fun follow() {
        if (following) return
        following = true
        scope.launch {
            calls.collect { now ->
                val present = now.map { it.id }.toSet()
                val gone = open.keys.filter { it !in present }
                gone.forEach { open.remove(it)?.ended() }
                open.values.forEach { it.heard() }
            }
        }
    }

    // Saved data that cannot be used must not disturb a call.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun <T> quietly(action: suspend () -> T): T? = try {
        action()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
}
