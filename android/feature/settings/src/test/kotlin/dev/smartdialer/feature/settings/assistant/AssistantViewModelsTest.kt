package dev.smartdialer.feature.settings.assistant

import dev.smartdialer.feature.settings.FailingStore
import dev.smartdialer.feature.settings.MainDispatcherRule
import dev.smartdialer.feature.settings.contact
import dev.smartdialer.feature.settings.ports.AssistantVoice
import dev.smartdialer.feature.settings.ports.GreetingStudio
import dev.smartdialer.feature.settings.ports.GreetingTake
import dev.smartdialer.feature.settings.ports.SavedGreeting
import dev.smartdialer.feature.settings.watch
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.GreetingKind
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.RecordingSettings
import dev.smartdialer.model.Retention
import dev.smartdialer.model.ScreeningSettings
import dev.smartdialer.model.SpamCallerAction
import dev.smartdialer.model.TakeMessageSettings
import dev.smartdialer.model.UnknownCallerAction
import dev.smartdialer.model.VoiceId
import dev.smartdialer.testing.data.FakeContactRepository
import dev.smartdialer.testing.data.FakeSettingsStore
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Duration

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class AssistantViewModelsTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val screening = FakeSettingsStore(ScreeningSettings())
    private val voice = AssistantVoice(VoiceId("v"), "Voice")
    private val messages = FakeSettingsStore(TakeMessageSettings())

    private fun TestScope.takeMessage(canRecord: Boolean = true) =
        TakeMessageViewModel(messages, canRecord).also { watch(it.state) }

    private class Studio : GreetingStudio {
        var permission: String? = null
        var cannotRecord = false
        var keeps: SavedGreeting? = SavedGreeting(FileRef("new"), Duration.ofSeconds(3))
        var discarded = 0
        var plays = true
        val played = mutableListOf<FileRef>()
        val deleted = mutableListOf<FileRef>()

        override fun missingPermission() = permission

        override fun record(): GreetingTake? = if (cannotRecord) {
            null
        } else {
            object : GreetingTake {
                override suspend fun keep() = keeps

                override fun discard() {
                    discarded++
                }
            }
        }

        override suspend fun play(file: FileRef): Boolean {
            played += file
            return plays
        }

        override suspend fun delete(file: FileRef) {
            deleted += file
        }
    }

    private fun TestScope.recording(studio: Studio) =
        TakeMessageViewModel(messages, canRecord = true, studio).also { watch(it.state) }

    @Test
    fun aRealRecordingIsSavedAndTheOneItReplacesIsRemoved() = runTest {
        val studio = Studio()
        messages.update { it.copy(greeting = it.greeting.copy(recording = FileRef("old"))) }
        val model = recording(studio)

        model.toggleRecording(GreetingSlot.Everyone)
        advanceTimeBy(3_000)
        model.toggleRecording(GreetingSlot.Everyone)
        runCurrent()

        val greeting = messages.value.value.greeting
        assertEquals(FileRef("new"), greeting.recording)
        assertEquals(Duration.ofSeconds(3), greeting.recordingLength)
        assertEquals(GreetingKind.Recorded, greeting.kind)
        assertEquals(listOf(FileRef("old")), studio.deleted)

        model.togglePlaying(GreetingSlot.Everyone)
        runCurrent()
        assertEquals(listOf(FileRef("new")), studio.played)
        assertNull(model.state.value.audio.problem)

        studio.plays = false
        model.togglePlaying(GreetingSlot.Everyone)
        runCurrent()
        assertEquals(GreetingProblem.CannotPlay, model.state.value.audio.problem)
    }

    @Test
    fun aRecordingThatCannotStartOrBeSavedChangesNothing() = runTest {
        val studio = Studio().apply { cannotRecord = true }
        val model = recording(studio)

        model.toggleRecording(GreetingSlot.Everyone)
        runCurrent()
        assertEquals(GreetingProblem.CannotRecord, model.state.value.audio.problem)
        assertNull(model.state.value.audio.recording)

        studio.cannotRecord = false
        studio.keeps = null
        model.toggleRecording(GreetingSlot.Everyone)
        runCurrent()
        model.toggleRecording(GreetingSlot.Everyone)
        runCurrent()
        assertEquals(GreetingProblem.NotSaved, model.state.value.audio.problem)
        assertNull(messages.value.value.greeting.recording)
    }

    @Test
    fun leavingThePageDiscardsARecordingAndALongOneStopsByItself() = runTest {
        val studio = Studio()
        val model = recording(studio)

        model.toggleRecording(GreetingSlot.Everyone)
        runCurrent()
        model.stopAll()
        runCurrent()
        assertEquals(1, studio.discarded)
        assertNull(messages.value.value.greeting.recording)

        model.toggleRecording(GreetingSlot.Everyone)
        advanceTimeBy(LONGEST_GREETING.toMillis() + 5_000)
        runCurrent()
        assertNull(model.state.value.audio.recording)
        assertEquals(FileRef("new"), messages.value.value.greeting.recording)
    }

    @Test
    fun screeningChoicesAreSaved() = runTest {
        val model = ScreeningViewModel(screening) { listOf(voice) }

        model.setUnknownCallers(UnknownCallerAction.Screen)
        model.setSpamCallers(SpamCallerAction.Ring)
        model.setVoice(voice.id)
        model.setLiveTranscript(false)
        model.setSaveAudio(true)

        assertEquals(listOf(voice), model.voices.value)
        val expected = ScreeningSettings(
            unknownCallers = UnknownCallerAction.Screen,
            spamCallers = SpamCallerAction.Ring,
            voice = voice.id,
            liveTranscript = false,
            saveAudio = true,
        )
        assertEquals(expected, screening.value.value)
    }

    @Test
    fun theSpamChoiceSaysWhenTheBlockingSwitchDecidesInstead() {
        val on = BlockingConfig(blockSpam = true)
        val off = BlockingConfig(blockSpam = false)

        assertEquals(SpamChoiceNote.Rings, spamChoiceNote(SpamCallerAction.HangUp, off))
        assertEquals(SpamChoiceNote.Blocked, spamChoiceNote(SpamCallerAction.Ring, on))
        assertEquals(SpamChoiceNote.Blocked, spamChoiceNote(SpamCallerAction.Screen, on))
        assertNull(spamChoiceNote(SpamCallerAction.HangUp, on))
        assertNull(spamChoiceNote(SpamCallerAction.Ring, off))
        assertNull(spamChoiceNote(SpamCallerAction.Screen, off))
        assertNull(spamChoiceNote(SpamCallerAction.HangUp, null))
    }

    @Test
    fun theAppsOwnOrBlankWordsAreNotKeptAsTheUsers() = runTest {
        val model = ScreeningViewModel(screening) { error("unreadable") }

        model.setScript("  Who is it?  ", appWording = "Hi")
        assertEquals("Who is it?", screening.value.value.script)
        model.setScript(" ", appWording = "Hi")
        assertNull(screening.value.value.script)
        model.setScript("Hi", appWording = "Hi")
        assertNull(screening.value.value.script)
        assertEquals(emptyList<AssistantVoice>(), model.voices.value)
    }

    @Test
    fun aLongScriptIsCutAtAWord() {
        assertEquals("Short.", shortened("Short."))
        assertEquals("Hi, this call is being screened…", shortened("Hi, this call is being screened and transcribed."))
    }

    @Test
    fun aChangeThatCannotBeKeptIsReported() = runTest {
        val model = ScreeningViewModel(FailingStore(ScreeningSettings())) { emptyList() }

        model.setSaveAudio(true)

        assertTrue(model.saveFailed.value)
    }

    @Test
    fun aRecordingKeepsItsLength() = runTest {
        val model = takeMessage()

        model.toggleRecording(GreetingSlot.Everyone)
        advanceTimeBy(3_500)
        runCurrent()
        assertEquals(Duration.ofSeconds(3), model.state.value.audio.recorded)
        // Only one greeting is recorded at a time.
        model.toggleRecording(GreetingSlot.Contacts)
        assertEquals(GreetingSlot.Everyone, model.state.value.audio.recording)

        model.toggleRecording(GreetingSlot.Everyone)

        assertEquals(Duration.ofSeconds(3), messages.value.value.greeting.recordingLength)
        assertEquals(GreetingKind.Recorded, messages.value.value.greeting.kind)
        assertNull(model.state.value.audio.recording)
        assertTrue(model.state.value.audio.stopped)
    }

    @Test
    fun playingStopsByItself() = runTest {
        val model = takeMessage()
        model.toggleRecording(GreetingSlot.Everyone)
        model.toggleRecording(GreetingSlot.Everyone)

        model.togglePlaying(GreetingSlot.Everyone)
        assertEquals(GreetingSlot.Everyone, model.state.value.audio.playing)
        advanceTimeBy(1_001)

        assertNull(model.state.value.audio.playing)
    }

    @Test
    fun turningOffTheContactsGreetingDropsItsRecording() = runTest {
        val model = takeMessage()
        model.setContactsGreetingOn(true)
        model.toggleRecording(GreetingSlot.Contacts)

        model.setContactsGreetingOn(false)

        assertNull(model.state.value.audio.recording)
        assertNull(messages.value.value.contactsGreeting.recordingLength)
    }

    @Test
    fun leavingKeepsNoRecordingAndRealPagesRecordNothing() = runTest {
        val model = takeMessage()
        model.toggleRecording(GreetingSlot.Everyone)
        model.stopAll()
        assertNull(messages.value.value.greeting.recordingLength)

        val real = takeMessage(canRecord = false)
        real.toggleRecording(GreetingSlot.Everyone)
        assertNull(real.state.value.audio.recording)
    }

    @Test
    fun messageSwitchesAndTypedWordsAreSaved() = runTest {
        val model = takeMessage()

        model.setOnMissed(false)
        model.setOnDeclined(false)
        model.setKind(GreetingSlot.Contacts, GreetingKind.Spoken)
        model.setText(GreetingSlot.Contacts, "Hello")

        val saved = messages.value.value
        assertFalse(saved.onMissed || saved.onDeclined)
        assertEquals(GreetingKind.Spoken, saved.contactsGreeting.kind)
        assertEquals("Hello", saved.contactsGreeting.text)
    }

    @Test
    fun recordingChoicesAndSelectedPeopleAreSaved() = runTest {
        val store = FakeSettingsStore(RecordingSettings())
        val contacts = FakeContactRepository().apply { put(contact("Ada", "1")) }
        val model = RecordingViewModel(store, contacts)
        watch(model.contacts)
        assertEquals(listOf("Ada"), model.contacts.value?.map { it.name })

        model.setSelected(PersonId("Ada"), true)
        model.setUnknownNumbers(false)
        model.setAllContacts(true)
        model.setTranscribe(false)
        model.setSummarize(false)
        model.setRetention(Retention.Year)

        val expected = RecordingSettings(false, true, setOf(PersonId("Ada")), false, false, Retention.Year)
        assertEquals(expected, store.value.value)
        model.setSelected(PersonId("Ada"), false)
        assertEquals(emptySet<PersonId>(), store.value.value.selectedPeople)
    }
}
