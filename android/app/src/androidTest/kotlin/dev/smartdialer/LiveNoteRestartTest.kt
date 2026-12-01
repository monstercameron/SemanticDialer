package dev.smartdialer

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.smartdialer.callscreen.AppLiveNotes
import dev.smartdialer.domain.platform.SystemTimeSource
import dev.smartdialer.model.CallDirection
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.testing.AppInstance
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import kotlin.time.Duration.Companion.minutes

/**
 * C-019: a note typed during a call is still there when the app starts again. The note goes through
 * the app's `AppLiveNotes` into the app's real, encrypted storage (a database of its own, opened
 * with the app's Keystore wrapping), and is read back by a new `AppLiveNotes` over a database opened
 * again from the file.
 *
 * Process death is real when the two halves are run as two instrumentation runs, which end the
 * process between them:
 *
 *     am instrument -w -e liveNotePhase write -e class dev.smartdialer.LiveNoteRestartTest dev.smartdialer.test/androidx.test.runner.AndroidJUnitRunner
 *     am instrument -w -e liveNotePhase read  -e class dev.smartdialer.LiveNoteRestartTest dev.smartdialer.test/androidx.test.runner.AndroidJUnitRunner
 *
 * Without `liveNotePhase`, both halves run in one process, with the database closed and opened again
 * between them (a restart of the storage, but not of the process), and everything is removed after.
 * The `read` run removes what the `write` run left.
 */
@RunWith(AndroidJUnit4::class)
class LiveNoteRestartTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val phase = InstrumentationRegistry.getArguments().getString("liveNotePhase")
    private val call = CallId("live:restart-1")

    private fun test(block: suspend () -> Unit) = runBlocking { withTimeout(5.minutes) { block() } }

    /** Types the note on a live call, and waits until it has been saved. */
    private suspend fun typeDuringACall(instance: AppInstance) {
        val live = MutableStateFlow(
            listOf(
                PhoneCall(
                    call,
                    Party.Known(PhoneNumber("5550102")),
                    CallState.Active,
                    CallDirection.Incoming,
                    connectedAt = Instant.now(),
                ),
            ),
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        try {
            val notes = AppLiveNotes(instance.repositories.notes, live, { "Alice Testman" }, SystemTimeSource(), scope)
            // The screen types on the main thread.
            val note = withContext(Dispatchers.Main) { notes.of(call).also { it.change(NOTE) } }
            assertEquals(NOTE, note.text)
            waitFor("The note was not saved.") { instance.repositories.notes.notes(call).first()?.note == NOTE }
            assertFalse(note.notSaved)
            val saved = checkNotNull(instance.repositories.notes.notes(call).first())
            assertEquals("Alice Testman", saved.call.name)
            assertEquals(Party.Known(PhoneNumber("5550102")), saved.call.party)
        } finally {
            scope.cancel()
        }
    }

    /** What a new screen of the call, after the app started again, shows. */
    private suspend fun noteAfterRestart(instance: AppInstance): String {
        // The call is over, so nothing but what was saved can supply the text.
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        try {
            val notes = AppLiveNotes(
                instance.repositories.notes,
                MutableStateFlow(emptyList()),
                { null },
                SystemTimeSource(),
                scope,
            )
            val note = withContext(Dispatchers.Main) { notes.of(call) }
            waitFor("Nothing was read back.") { note.text.isNotEmpty() }
            return note.text
        } finally {
            scope.cancel()
        }
    }

    private suspend fun waitFor(message: String, condition: suspend () -> Boolean) {
        repeat(200) {
            if (condition()) return
            delay(100)
        }
        throw AssertionError(message)
    }

    @Test
    fun aNoteTypedDuringACallIsThereAfterTheAppStartsAgain() = test {
        if (phase == "read") {
            val instance = AppInstance.reopen(context, NAME)
            try {
                assertEquals("Run the write phase first.", NOTE, noteAfterRestart(instance))
                assertEquals(NOTE, instance.repositories.notes.notes(call).first()?.note)
            } finally {
                instance.close()
            }
            return@test
        }
        val first = AppInstance.open(context, NAME)
        try {
            typeDuringACall(first)
            first.closeKeeping()
            if (phase == "write") return@test
            val second = AppInstance.reopen(context, NAME)
            try {
                assertEquals(NOTE, noteAfterRestart(second))
            } finally {
                second.close()
            }
        } catch (failed: Throwable) {
            runCatching { first.close() }
            throw failed
        }
    }

    private companion object {
        const val NAME = "live-note-restart"
        const val NOTE = "Bring the signed invoice on Friday"
    }
}
