package dev.smartdialer.storage.db

import dev.smartdialer.model.FileRef
import dev.smartdialer.testing.data.MessageContract
import dev.smartdialer.testing.data.MessageHarness
import dev.smartdialer.testing.data.NotesContract
import dev.smartdialer.testing.data.NotesHarness
import dev.smartdialer.testing.data.PersonPrefsContract
import dev.smartdialer.testing.data.PlaceContract
import dev.smartdialer.testing.data.PlaceHarness
import dev.smartdialer.testing.data.PortraitContract
import dev.smartdialer.testing.data.RealOriginContract
import dev.smartdialer.testing.data.RecordingContract
import dev.smartdialer.testing.data.RecordingHarness
import dev.smartdialer.testing.data.RuleContract
import dev.smartdialer.testing.data.RuleHarness
import dev.smartdialer.testing.data.SettingsContract
import dev.smartdialer.testing.data.SoundContract
import dev.smartdialer.testing.data.SoundHarness
import dev.smartdialer.testing.data.TranscriptContract
import dev.smartdialer.testing.data.TranscriptHarness
import kotlinx.coroutines.test.TestScope
import org.junit.After
import org.junit.Test

/**
 * Every repository contract this database implements, and its own rules. Contacts and the call log
 * come from the phone and are not here. A subclass says where the database lives.
 */
abstract class DatabaseTest {
    private val environments = mutableListOf<Environment>()

    internal abstract fun newEnvironment(): Environment

    internal fun environment(): Environment = newEnvironment().also(environments::add)

    internal suspend fun TestScope.openRig(): Rig = Rig(this, environment()).open()

    @After
    fun destroyEnvironments() {
        environments.forEach { it.destroy() }
        environments.clear()
    }
}

abstract class ContractTests : DatabaseTest() {
    @Test
    fun notes() = NotesContract {
        val repositories = openRig().repositories
        NotesHarness(repositories.notes, repositories.transcripts)
    }.verify()

    @Test
    fun transcripts() = TranscriptContract {
        val rig = openRig()
        TranscriptHarness(rig.repositories.transcripts, rig::addRecording)
    }.verify()

    @Test
    fun recordings() = RecordingContract {
        val rig = openRig()
        RecordingHarness(rig.repositories.recordings, rig::addRecording)
    }.verify()

    @Test
    fun messages() = MessageContract {
        val rig = openRig()
        MessageHarness(rig.repositories.messages) {
            it.also { message -> rig.storage.messageWriter.addMessage(message) }
        }
    }.verify()

    @Test
    fun personPrefs() = PersonPrefsContract { openRig().repositories.personPrefs }.verify()

    @Test
    fun portraits() = PortraitContract { openRig().repositories.portraits }.verify()

    @Test
    fun rules() = RuleContract {
        val rig = openRig()
        var files = 0
        RuleHarness(
            rig.repositories.rules,
            readableFile = { entries, rejected ->
                val good = List(entries) { "+1415555${1000 + it},Caller $it" }
                val bad = List(rejected) { "not a number $it" }
                FileRef("list-${++files}").also { rig.imports[it] = (good + bad).joinToString("\n").toByteArray() }
            },
            unreadableFile = FileRef("missing"),
        )
    }.verify()

    @Test
    fun places() = PlaceContract {
        val repositories = openRig().repositories
        PlaceHarness(repositories.places, repositories.settings.places)
    }.verify()

    @Test
    fun sounds() = SoundContract {
        val repositories = openRig().repositories
        SoundHarness(repositories.sounds, repositories.settings.ring, repositories.personPrefs)
    }.verify()

    @Test
    fun settings() = SettingsContract { openRig().repositories.settings.ring }.verify()

    @Test
    fun realOrigin() = RealOriginContract { openRig().repositories }.verify()
}
