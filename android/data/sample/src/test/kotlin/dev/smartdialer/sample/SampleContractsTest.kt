package dev.smartdialer.sample

import dev.smartdialer.domain.data.CallNotesRepository
import dev.smartdialer.model.CallId
import dev.smartdialer.model.Contact
import dev.smartdialer.model.FileRef
import dev.smartdialer.testing.data.CallLogContract
import dev.smartdialer.testing.data.CallLogHarness
import dev.smartdialer.testing.data.ContactContract
import dev.smartdialer.testing.data.ContactHarness
import dev.smartdialer.testing.data.MessageContract
import dev.smartdialer.testing.data.MessageHarness
import dev.smartdialer.testing.data.NotesContract
import dev.smartdialer.testing.data.NotesHarness
import dev.smartdialer.testing.data.PersonPrefsContract
import dev.smartdialer.testing.data.PlaceContract
import dev.smartdialer.testing.data.PlaceHarness
import dev.smartdialer.testing.data.PortraitContract
import dev.smartdialer.testing.data.RecordingContract
import dev.smartdialer.testing.data.RecordingHarness
import dev.smartdialer.testing.data.RuleContract
import dev.smartdialer.testing.data.RuleHarness
import dev.smartdialer.testing.data.SettingsContract
import dev.smartdialer.testing.data.SoundContract
import dev.smartdialer.testing.data.SoundHarness
import dev.smartdialer.testing.data.TranscriptContract
import dev.smartdialer.testing.data.TranscriptHarness
import dev.smartdialer.ui.data.AppState
import dev.smartdialer.ui.data.CallRecord
import dev.smartdialer.ui.data.SampleDay
import dev.smartdialer.ui.data.SampleTime
import kotlinx.coroutines.test.TestScope
import org.junit.Test
import java.time.LocalTime

/** Runs every repository contract against the adapters, over an AppState with nothing in it. */
class SampleContractsTest {
    private fun TestScope.empty(app: AppState = emptyApp()) = sample(app, SampleSeed())

    @Test
    fun contacts() = ContactContract {
        val s = empty()
        ContactHarness(s.repositories.contacts) { contact: Contact -> contact.also(s.contacts::put) }
    }.verify()

    @Test
    fun callLog() = CallLogContract {
        val s = empty()
        CallLogHarness(
            s.repositories.callLog,
            addCall = { it.also(s.callLog::put) },
            addContact = { it.also(s.contacts::put) },
        )
    }.verify()

    @Test
    fun notesKeptInMemory() = NotesContract {
        val s = empty()
        deleteBuiltInNotes(s.repositories.notes)
        NotesHarness(s.repositories.notes, s.repositories.transcripts)
    }.verify()

    @Test
    fun notesKeptInCallRecords() = NotesContract {
        val app = emptyApp()
        val s = empty(app)
        withRecords(app, s.repositories.notes, "call", "newer", "old", "new", "middle")
        NotesHarness(s.repositories.notes, s.repositories.transcripts)
    }.verify()

    @Test
    fun transcriptsKeptInMemory() = TranscriptContract {
        // The built-in records have recordings of their own.
        val app = emptyApp()
        app.calls.calls.forEach { it.consent = null }
        val s = empty(app)
        TranscriptHarness(s.repositories.transcripts) { it.also(s.recordings::put) }
    }.verify()

    @Test
    fun transcriptsKeptInCallRecords() = TranscriptContract {
        val app = emptyApp()
        app.calls.restore(blankRecord("call"))
        val s = empty(app)
        TranscriptHarness(s.repositories.transcripts) { it.also(s.recordings::put) }
    }.verify()

    @Test
    fun recordings() = RecordingContract {
        // The built-in records have recordings of their own.
        val app = emptyApp()
        app.calls.calls.forEach { it.consent = null }
        val s = empty(app)
        RecordingHarness(s.repositories.recordings) { it.also(s.recordings::put) }
    }.verify()

    @Test
    fun messages() = MessageContract {
        val s = empty()
        MessageHarness(s.repositories.messages) { it.also(s.messages::put) }
    }.verify()

    @Test
    fun personPrefs() = PersonPrefsContract { empty().repositories.personPrefs }.verify()

    @Test
    fun portraits() = PortraitContract { empty().repositories.portraits }.verify()

    @Test
    fun rules() = RuleContract {
        val s = empty()
        var files = 0
        RuleHarness(
            s.repositories.rules,
            readableFile = { entries, rejected ->
                FileRef("list-${++files}").also { s.rules.offerFile(it, entries, rejected) }
            },
            unreadableFile = FileRef("missing"),
        )
    }.verify()

    @Test
    fun places() = PlaceContract {
        val s = empty()
        PlaceHarness(s.repositories.places, s.repositories.settings.places)
    }.verify()

    @Test
    fun sounds() = SoundContract {
        val s = empty()
        SoundHarness(s.repositories.sounds, s.repositories.settings.ring, s.repositories.personPrefs)
    }.verify()

    @Test
    fun settings() = SettingsContract { empty().repositories.settings.ring }.verify()

    /** AppState records for these calls, with no notes yet. */
    private suspend fun withRecords(app: AppState, notes: CallNotesRepository, vararg ids: String) {
        ids.forEach {
            app.calls.restore(blankRecord(it))
            notes.delete(CallId(it))
        }
        deleteBuiltInNotes(notes)
    }

    /** AppState's own records must not show in lists. */
    private suspend fun deleteBuiltInNotes(notes: CallNotesRepository) {
        listOf("ada", "hana", "delivery").forEach { notes.delete(CallId("sample:$it")) }
    }

    private fun blankRecord(id: String) = CallRecord(
        id,
        "Ada",
        SampleTime(SampleDay.Today, LocalTime.of(9, 0)),
        0,
        emptyList(),
        emptyList(),
        emptyList(),
        null,
        consent = null,
    )
}
