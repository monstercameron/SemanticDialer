package dev.smartdialer.testing.data

import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.SAMPLE_ID_PREFIX
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** Runs every contract against the fakes, through the bundle of each origin. */
class FakeContractsTest {
    private fun fakes() = FakeRepositories()

    @Test
    fun contacts() = ContactContract {
        val f = fakes()
        ContactHarness(f.repositories.contacts) { it.also(f.contacts::put) }
    }.verify()

    @Test
    fun callLog() = CallLogContract {
        val f = fakes()
        CallLogHarness(
            f.repositories.callLog,
            addCall = { it.also(f.callLog::put) },
            addContact = { it.also(f.contacts::put) },
        )
    }.verify()

    @Test
    fun notes() = NotesContract {
        val f = fakes()
        NotesHarness(f.repositories.notes, f.repositories.transcripts)
    }.verify()

    @Test
    fun transcripts() = TranscriptContract {
        val f = fakes()
        TranscriptHarness(f.repositories.transcripts) { it.also(f.recordings::put) }
    }.verify()

    @Test
    fun recordings() = RecordingContract {
        val f = fakes()
        RecordingHarness(f.repositories.recordings) { it.also(f.recordings::put) }
    }.verify()

    @Test
    fun messages() = MessageContract {
        val f = fakes()
        MessageHarness(f.repositories.messages) { it.also(f.messages::put) }
    }.verify()

    @Test
    fun personPrefs() = PersonPrefsContract { fakes().repositories.personPrefs }.verify()

    @Test
    fun portraits() = PortraitContract { fakes().repositories.portraits }.verify()

    @Test
    fun rules() = RuleContract {
        val f = fakes()
        var files = 0
        RuleHarness(
            f.repositories.rules,
            readableFile = { entries, rejected ->
                FileRef("list-${++files}").also { f.rules.addFile(it, entries, rejected) }
            },
            unreadableFile = FileRef("missing"),
        )
    }.verify()

    @Test
    fun places() = PlaceContract {
        val f = fakes()
        PlaceHarness(f.repositories.places, f.repositories.settings.places)
    }.verify()

    @Test
    fun sounds() = SoundContract {
        val f = fakes()
        SoundHarness(f.repositories.sounds, f.repositories.settings.ring, f.repositories.personPrefs)
    }.verify()

    @Test
    fun settings() = SettingsContract { fakes().repositories.settings.ring }.verify()

    @Test
    fun realOrigin() = RealOriginContract { fakes().repositories }.verify()

    @Test
    fun sampleBundleAcceptsSampleIds() {
        val f = FakeRepositories(DataOrigin.Sample)
        val id = PersonId("${SAMPLE_ID_PREFIX}ada")
        runTest {
            f.repositories.personPrefs.update(id) { it.copy(note = "hi") }
            assertEquals("hi", f.repositories.personPrefs.prefs(id).first().note)
        }
    }
}
