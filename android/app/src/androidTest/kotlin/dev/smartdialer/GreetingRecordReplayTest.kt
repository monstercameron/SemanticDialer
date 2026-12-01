package dev.smartdialer

import android.Manifest
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import dev.smartdialer.assistant.AndroidGreetingStudio
import dev.smartdialer.assistant.AppGreetingRecordings
import dev.smartdialer.assistant.GREETING_RATE
import dev.smartdialer.assistant.writeWav
import dev.smartdialer.data.AppFiles
import dev.smartdialer.domain.assistant.AssistantLimits
import dev.smartdialer.domain.assistant.AssistantNoticeAudio
import dev.smartdialer.domain.assistant.AssistantScript
import dev.smartdialer.domain.assistant.CallOpenings
import dev.smartdialer.domain.assistant.messageOpening
import dev.smartdialer.domain.export.MediaKind
import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.domain.recording.RECORDING_NOTICE
import dev.smartdialer.domain.rules.ContactStatus
import dev.smartdialer.domain.speech.AudioChunk
import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.Voice
import dev.smartdialer.domain.speech.VoiceChoice
import dev.smartdialer.model.CallId
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.Greeting
import dev.smartdialer.model.GreetingKind
import dev.smartdialer.model.NoticeOccasion
import dev.smartdialer.model.TakeMessageSettings
import dev.smartdialer.model.VoiceId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.time.Duration
import kotlin.math.PI
import kotlin.math.sin
import kotlin.time.Duration.Companion.minutes

/**
 * C-020: the user's own greeting on an installed app. The recording goes through the app's
 * `AndroidGreetingStudio` (the phone's microphone, the app's private files, the phone's player) and
 * the replay into a call through `AppGreetingRecordings` and the real `AssistantNoticeAudio`, which
 * must put the recording notice after the greeting, in full, and must say the standard greeting
 * and still the notice when the recording cannot be used.
 *
 * Only the speech engine is replaced: a [Voice] that makes a tone as long as its text, and writes
 * down what it was asked to say (the real voices are tested in `engine:speech`, and need models).
 * The microphone test needs a microphone that gives sound: on an emulator without one the recording
 * is only silence, which the app refuses to keep as a greeting, and that test is skipped with the
 * reason; the same path is then covered with a greeting file written as the app writes it.
 */
@RunWith(AndroidJUnit4::class)
class GreetingRecordReplayTest {
    @get:Rule
    val microphone: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val folder = File(context.cacheDir, "greeting-test")
    private val files = AppFiles(folder)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val studio = AndroidGreetingStudio(context, files, scope, Dispatchers.IO) { false }
    private val recordings = AppGreetingRecordings(files, Dispatchers.IO)
    private val script = AssistantScript()
    private val call = CallId("greeting-test")

    /** A speech engine that makes a 440 Hz tone, a third of a second for each word, and keeps the texts. */
    private class ToneVoice(private val silent: Boolean = false) : Voice {
        val said = mutableListOf<String>()

        override suspend fun voices(): List<VoiceChoice> = emptyList()

        override suspend fun unsupportedWords(text: String, voice: VoiceId?): List<String> = emptyList()

        override fun speak(text: String, voice: VoiceId?): Flow<AudioChunk> = flow {
            said += text
            if (silent) return@flow
            val seconds = maxOf(1.5, text.split(' ').size / 3.0)
            val rate = 24_000
            val tone = FloatArray((seconds * rate).toInt()) { 0.3f * sin(2 * PI * 440 * it / rate).toFloat() }
            emit(AudioChunk(tone, rate))
        }
    }

    @Before
    fun cleanFolder() {
        folder.deleteRecursively()
    }

    @After
    fun tidyUp() {
        scope.cancel()
        folder.deleteRecursively()
    }

    // ---- Helpers ------------------------------------------------------------------------------

    /** A greeting file as the app writes it: 16 kHz, 16-bit, mono, [seconds] long. Returns its sound. */
    private fun greetingFile(seconds: Int): Pair<FileRef, ByteArray> {
        val pcm = ByteArray(GREETING_RATE * 2 * seconds)
        for (i in 0 until GREETING_RATE * seconds) {
            val sample = (9_000 * sin(2 * PI * 300 * i / GREETING_RATE)).toInt().toShort()
            pcm[2 * i] = (sample.toInt() and 0xFF).toByte()
            pcm[2 * i + 1] = (sample.toInt() shr 8).toByte()
        }
        val file = files.newFile(MediaKind.Greeting)
        files.write(file).use { writeWav(it, pcm, GREETING_RATE) }
        return file to pcm
    }

    /** The sound in a greeting file, after its 44-byte header. */
    private fun soundOf(file: FileRef): ByteArray {
        val all = checkNotNull(files.find(file)).readBytes()
        return all.copyOfRange(44, all.size)
    }

    /** A file that is no greeting: bytes that no player and no reader can use. */
    private fun damagedGreeting(): FileRef = files.newFile(MediaKind.Greeting).also {
        files.write(it).use { out -> out.write(ByteArray(500) { 7 }) }
    }

    private fun bytes(chunks: List<CallAudioChunk>): ByteArray =
        chunks.fold(ByteArray(0)) { all, chunk -> all + chunk.pcm }

    private fun noticeAudio(voice: Voice, openings: CallOpenings, limits: AssistantLimits = AssistantLimits()) =
        AssistantNoticeAudio(openings, voice, recordings, { null }, script, limits)

    private suspend fun said(
        voice: Voice,
        openings: CallOpenings,
        occasion: NoticeOccasion,
        limits: AssistantLimits = AssistantLimits(),
    ) = bytes(noticeAudio(voice, openings, limits).audio(call, occasion, RECORDING_NOTICE).toList())

    /** The opening the app makes for Take a Message from a greeting recorded in [file]. */
    private fun recordedOpening(file: FileRef) = messageOpening(
        TakeMessageSettings(greeting = Greeting(GreetingKind.Recorded, file, Duration.ofSeconds(2))),
        ContactStatus.NotContact,
        null,
        script,
    )

    private fun test(block: suspend () -> Unit) = runBlocking { withTimeout(5.minutes) { block() } }

    // ---- The microphone -----------------------------------------------------------------------

    @Test
    fun aGreetingRecordedWithTheMicrophoneIsSavedReplayedAndFollowedByTheNotice() = test {
        val take = studio.record()
        assumeTrue("SKIPPED: the microphone could not be opened.", take != null)
        delay(1_500)
        val saved = checkNotNull(take).keep()
        assumeTrue("SKIPPED: the microphone gave only silence, so the app keeps no greeting.", saved != null)
        checkNotNull(saved)

        assertTrue("${saved.length}", saved.length >= Duration.ofSeconds(1))
        val sound = soundOf(saved.file)
        // 32 bytes for each millisecond of 16 kHz, 16-bit sound.
        assertEquals(saved.length.toMillis() * 32.0, sound.size.toDouble(), 64.0)
        assertTrue("The phone's player must play the file.", studio.play(saved.file))
        assertEquals(
            "Replayed into a call, the recording is the file's sound.",
            sound.toList(),
            replayed(saved.file).toList(),
        )

        val voice = ToneVoice()
        val openings = CallOpenings().apply { put(call, recordedOpening(saved.file)) }
        val out = said(voice, openings, NoticeOccasion.TakingMessage)
        assertEquals(listOf(RECORDING_NOTICE), voice.said)
        assertTrue("The greeting comes first.", out.copyOf(sound.size).contentEquals(sound))
        assertTrue("The notice follows it.", out.size > sound.size)
    }

    @Test
    fun theMicrophoneIsNotGivenDuringACall() = test {
        val during = AndroidGreetingStudio(context, files, scope, Dispatchers.IO) { true }
        assertNull(during.record())
    }

    // ---- Replay and the notice ----------------------------------------------------------------

    private suspend fun replayed(file: FileRef): ByteArray = bytes(recordings.read(file).toList())

    @Test
    fun aSavedGreetingIsPlayedAndReadIntoACallWithTheNoticeAfterIt() = test {
        val (file, pcm) = greetingFile(seconds = 2)

        assertTrue("The phone's player must play it.", studio.play(file))
        assertEquals(pcm.toList(), replayed(file).toList())

        val voice = ToneVoice()
        val openings = CallOpenings().apply { put(call, recordedOpening(file)) }
        val out = said(voice, openings, NoticeOccasion.TakingMessage)
        val noticeOnly = said(ToneVoice(), CallOpenings(), NoticeOccasion.Recording)

        // Exactly the greeting and then the whole notice, and the notice is not replaced by it.
        assertEquals(listOf(RECORDING_NOTICE), voice.said)
        assertEquals(pcm.size + noticeOnly.size, out.size)
        assertTrue(out.copyOf(pcm.size).contentEquals(pcm))
        assertTrue(out.copyOfRange(pcm.size, out.size).contentEquals(noticeOnly))
        assertTrue("The notice must have sound.", noticeOnly.any { it != 0.toByte() })
        // Screening reads the same greeting in front of the same notice.
        val openings2 = CallOpenings().apply { put(call, recordedOpening(file)) }
        val screening = said(ToneVoice(), openings2, NoticeOccasion.Screening)
        assertTrue(screening.contentEquals(out))
    }

    @Test
    fun aRecordingNoticeWithoutAnAssistantHasNoGreeting() = test {
        val voice = ToneVoice()
        said(voice, CallOpenings(), NoticeOccasion.Recording)
        assertEquals(listOf(RECORDING_NOTICE), voice.said)
    }

    @Test
    fun aGreetingLongerThanTheLimitIsCutAndTheNoticeStillFollows() = test {
        val (file, pcm) = greetingFile(seconds = 3)
        val limits = AssistantLimits(greeting = Duration.ofSeconds(1))
        val voice = ToneVoice()
        val openings = CallOpenings().apply { put(call, recordedOpening(file)) }
        val out = said(voice, openings, NoticeOccasion.TakingMessage, limits)
        val noticeOnly = said(ToneVoice(), CallOpenings(), NoticeOccasion.Recording)

        val kept = GREETING_RATE * 2
        assertEquals(kept + noticeOnly.size, out.size)
        assertTrue(out.copyOf(kept).contentEquals(pcm.copyOf(kept)))
        assertTrue(out.copyOfRange(kept, out.size).contentEquals(noticeOnly))
        assertEquals(listOf(RECORDING_NOTICE), voice.said)
    }

    // ---- Failures -----------------------------------------------------------------------------

    @Test
    fun aGreetingThatIsGoneOrDamagedIsNotPlayedAndReadsAsAFailure() = test {
        val gone = files.newFile(MediaKind.Greeting)
        val damaged = damagedGreeting()

        assertFalse(studio.play(gone))
        assertFalse(studio.play(damaged))
        assertFalse(studio.play(FileRef("not/a/file of the app")))
        for (file in listOf(gone, damaged)) {
            try {
                replayed(file)
                fail("$file cannot be read as a greeting.")
            } catch (_: IOException) {
                // As the assistant needs: a flow that fails.
            }
        }
    }

    @Test
    fun withoutAUsableRecordingTheStandardGreetingIsSpokenAndTheNoticeStillFollows() = test {
        val damaged = damagedGreeting()
        val gone = files.newFile(MediaKind.Greeting)
        for (file in listOf(damaged, gone)) {
            val voice = ToneVoice()
            val openings = CallOpenings().apply { put(call, recordedOpening(file)) }
            val out = said(voice, openings, NoticeOccasion.TakingMessage)

            assertEquals(listOf(script.messageGreeting, RECORDING_NOTICE), voice.said)
            assertTrue(out.any { it != 0.toByte() })
        }
    }

    @Test
    fun aNoticeThatMakesNoSoundFailsEvenAfterAGreeting() = test {
        val (file, _) = greetingFile(seconds = 1)
        val voice = ToneVoice(silent = true)
        val openings = CallOpenings().apply { put(call, recordedOpening(file)) }
        try {
            said(voice, openings, NoticeOccasion.TakingMessage)
            fail("A greeting must not make up for a notice that made no sound.")
        } catch (failed: EngineException) {
            assertNotNull(failed.problem)
        }
    }
}
