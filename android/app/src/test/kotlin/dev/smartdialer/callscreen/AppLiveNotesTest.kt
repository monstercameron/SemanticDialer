package dev.smartdialer.callscreen

import dev.smartdialer.data.UnavailableNotes
import dev.smartdialer.domain.data.CallNotesRepository
import dev.smartdialer.model.CallDirection
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.testing.data.FakeRepositories
import dev.smartdialer.testing.platform.TestTimeSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration

/** Notes typed on real call screens, with invented calls. */
@OptIn(ExperimentalCoroutinesApi::class)
class AppLiveNotesTest {
    private val saved = FakeRepositories()
    private val calls = MutableStateFlow<List<PhoneCall>>(emptyList())

    private class World(val live: AppLiveNotes, val time: TestTimeSource)

    private fun TestScope.world(repository: CallNotesRepository = saved.notes): World {
        val time = TestTimeSource(testScheduler)
        return World(AppLiveNotes(repository, calls, { "Alice Testman" }, time, backgroundScope), time)
    }

    private fun TestScope.call(id: String, number: String = "5550101"): CallId {
        val call = PhoneCall(
            CallId(id),
            Party.Known(PhoneNumber(number)),
            CallState.Active,
            CallDirection.Incoming,
            connectedAt = TestTimeSource(testScheduler).now(),
        )
        calls.value += call
        return call.id
    }

    @Test
    fun whatIsTypedShowsAtOnceAndIsKeptWithTheCall() = runTest {
        val world = world()
        val id = call("live:1")

        val note = world.live.of(id)
        note.change("Call ba")
        note.change("Call back Friday")
        assertEquals("Call back Friday", note.text)
        runCurrent()

        val kept = saved.notes.notes(id).first()!!
        assertEquals("Call back Friday", kept.note)
        assertEquals("Alice Testman", kept.call.name)
        assertEquals(Party.Known(PhoneNumber("5550101")), kept.call.party)
        assertFalse(note.notSaved)
    }

    @Test
    fun eachCallKeepsItsOwnNoteWhicheverIsInFront() = runTest {
        val world = world()
        val first = call("live:1")
        val second = call("live:2", "5550102")
        val firstNote = world.live.of(first)
        val secondNote = world.live.of(second)

        firstNote.change("One")
        // The calls are swapped; the first note's field still writes to its own call.
        calls.value = calls.value.reversed()
        secondNote.change("Two")
        firstNote.change("One more")
        runCurrent()

        assertEquals("One more", saved.notes.notes(first).first()?.note)
        assertEquals("Two", saved.notes.notes(second).first()?.note)
        assertEquals("One more", world.live.of(first).text)
    }

    @Test
    fun wordsTypedAsTheCallEndsGoToThatCallWithItsLength() = runTest {
        val world = world()
        val id = call("live:1")
        val note = world.live.of(id)
        note.change("Gate code 12")
        runCurrent()

        world.time.advanceBy(Duration.ofSeconds(90))
        calls.value = emptyList()
        note.change("Gate code 1234")
        runCurrent()

        val kept = saved.notes.notes(id).first()!!
        assertEquals("Gate code 1234", kept.note)
        assertEquals(Duration.ofSeconds(90), kept.call.duration)
    }

    @Test
    fun nothingIsSavedForACallThatWasNeverThere() = runTest {
        val world = world()
        call("live:1")

        val stale = world.live.of(CallId("live:99"))
        stale.change("Lost")
        runCurrent()

        assertNull(saved.notes.notes(CallId("live:99")).first())
        assertNull(saved.notes.notes(CallId("live:1")).first())
    }

    @Test
    fun aNoteThatCannotBeSavedSaysSo() = runTest {
        val world = world(UnavailableNotes)
        val note = world.live.of(call("live:1"))

        note.change("Kept on screen only")
        runCurrent()

        assertTrue(note.notSaved)
        assertEquals("Kept on screen only", note.text)
    }
}
