package dev.smartdialer.testing.assistant

import dev.smartdialer.domain.assistant.AssistantLimits
import dev.smartdialer.domain.assistant.AssistantNoticeAudio
import dev.smartdialer.domain.assistant.AssistantScript
import dev.smartdialer.domain.assistant.CallOpenings
import dev.smartdialer.domain.assistant.messageOpening
import dev.smartdialer.domain.assistant.screeningOpening
import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.domain.recording.RECORDING_NOTICE
import dev.smartdialer.domain.rules.ContactStatus
import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.Greeting
import dev.smartdialer.model.GreetingKind
import dev.smartdialer.model.NoticeOccasion
import dev.smartdialer.model.ScreeningSettings
import dev.smartdialer.model.TakeMessageSettings
import dev.smartdialer.model.VoiceId
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration

class AssistantNoticeAudioTest {
    private val voice = FakeAssistantVoice()
    private val recordings = FakeGreetingRecordings()
    private val openings = CallOpenings()
    private val script = AssistantScript()
    private val mine = FileRef("mine")
    private val theirs = FileRef("contacts")
    private val limits = AssistantLimits()
    private val audio = AssistantNoticeAudio(openings, voice, recordings, { null }, script, limits)

    /** The fake voice makes a fifth of a second for each word. */
    private fun spoken(text: String): Duration = Duration.ofMillis(200L * text.split(' ').size)

    private suspend fun play(occasion: NoticeOccasion = NoticeOccasion.TakingMessage): Duration =
        audio.audio(CALL, occasion, RECORDING_NOTICE).toList().total()

    private fun List<CallAudioChunk>.total() = fold(Duration.ZERO) { sum, chunk -> sum.plus(chunk.duration) }

    private fun open(greeting: Greeting) = openings.put(
        CALL,
        messageOpening(TakeMessageSettings(greeting = greeting), ContactStatus.NotContact, null, script),
    )

    private fun recordedGreeting(file: FileRef = mine) = Greeting(GreetingKind.Recorded, recording = file)

    @Test
    fun `a recording is followed by the notice`() = runTest {
        recordings.lengths[mine] = Duration.ofSeconds(7)
        open(recordedGreeting())
        assertEquals(Duration.ofSeconds(7).plus(spoken(RECORDING_NOTICE)), play())
        assertEquals(listOf(RECORDING_NOTICE), voice.texts)
    }

    @Test
    fun `an overlong recording is cut and the notice still follows`() = runTest {
        recordings.lengths[mine] = Duration.ofMinutes(5)
        open(recordedGreeting())
        assertEquals(limits.greeting.plus(spoken(RECORDING_NOTICE)), play())
    }

    @Test
    fun `a recording that cannot be read is replaced by the app's wording`() = runTest {
        open(recordedGreeting(FileRef("lost")))
        play()
        assertEquals(listOf(script.messageGreeting, RECORDING_NOTICE), voice.texts)
    }

    @Test
    fun `a recording that breaks part way fails the notice`() = runTest {
        recordings.lengths[mine] = Duration.ofSeconds(3)
        recordings.breaking += mine
        open(recordedGreeting())
        assertTrue(runCatching { play() }.isFailure)
        assertTrue(voice.texts.isEmpty())
    }

    @Test
    fun `typed words are spoken, and replaced when the voice cannot say them`() = runTest {
        open(Greeting(GreetingKind.Spoken, text = "Hello from Xylo."))
        play()
        assertEquals(listOf("Hello from Xylo.", RECORDING_NOTICE), voice.texts)
        voice.said.clear()
        voice.unknownWords += "Xylo."
        play()
        assertEquals(
            listOf("Hello from Xylo.", script.messageGreeting, RECORDING_NOTICE),
            voice.texts,
        )
    }

    @Test
    fun `a greeting never makes up for a silent notice`() = runTest {
        recordings.lengths[mine] = Duration.ofSeconds(30)
        open(recordedGreeting())
        voice.silentOn += RECORDING_NOTICE
        val failure = runCatching { play() }.exceptionOrNull()
        assertTrue("$failure", failure is EngineException)
    }

    @Test
    fun `an ordinary recording notice has no greeting`() = runTest {
        open(Greeting(GreetingKind.Spoken, text = "Hello."))
        play(NoticeOccasion.Recording)
        assertEquals(listOf(RECORDING_NOTICE), voice.texts)
    }

    @Test
    fun `without a chosen greeting each occasion has its own wording`() = runTest {
        play(NoticeOccasion.Screening)
        play(NoticeOccasion.TakingMessage)
        assertEquals(
            listOf(script.screeningGreeting, RECORDING_NOTICE, script.messageGreeting, RECORDING_NOTICE),
            voice.texts,
        )
    }

    @Test
    fun `contacts get their own greeting when it is on and ready`() {
        val settings = TakeMessageSettings(
            greeting = recordedGreeting(),
            contactsGreetingOn = true,
            contactsGreeting = recordedGreeting(theirs),
        )
        fun chosen(settings: TakeMessageSettings, contact: ContactStatus) =
            messageOpening(settings, contact, null, script).recording

        assertEquals(theirs, chosen(settings, ContactStatus.Contact))
        assertEquals(mine, chosen(settings, ContactStatus.NotContact))
        assertEquals(mine, chosen(settings, ContactStatus.Unknown))
        assertEquals(mine, chosen(settings.copy(contactsGreetingOn = false), ContactStatus.Contact))
        assertEquals(mine, chosen(settings.copy(contactsGreeting = Greeting()), ContactStatus.Contact))
        val words = settings.copy(contactsGreeting = Greeting(GreetingKind.Spoken, theirs, text = "Hi friend"))
        val opening = messageOpening(words, ContactStatus.Contact, VoiceId("v"), script)
        assertNull(opening.recording)
        assertEquals("Hi friend", opening.words)
        assertEquals(VoiceId("v"), opening.voice)
    }

    @Test
    fun `screening uses the user's script unless it is blank`() {
        assertEquals("Mine", screeningOpening(ScreeningSettings(script = "Mine"), script).words)
        assertNull(screeningOpening(ScreeningSettings(script = "  "), script).words)
        assertNull(screeningOpening(ScreeningSettings(), script).words)
    }
}
