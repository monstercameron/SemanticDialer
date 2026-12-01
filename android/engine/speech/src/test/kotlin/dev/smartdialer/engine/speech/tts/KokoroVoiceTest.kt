package dev.smartdialer.engine.speech.tts

import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.domain.recording.RECORDING_NOTICE
import dev.smartdialer.domain.speech.AudioChunk
import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.domain.speech.ModelCoordinator
import dev.smartdialer.domain.speech.VoiceSex
import dev.smartdialer.model.ModelKind
import dev.smartdialer.model.VoiceId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class KokoroVoiceTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val heart = KokoroSpeakers.id("af_heart")
    private val coordinator = ModelCoordinator(MutableStateFlow(false))
    private val engine = FakeEngine()
    private var directory: File? = null
    private var loadProblem: EngineProblem? = null
    private var loads = 0

    @Before
    fun writeTheDictionary() {
        val words = "this call is about to be recorded if you don't agree please hang up now one minute two".split(" ")
        directory = folder.newFolder().also { model ->
            File(model, KOKORO_LEXICON).writeText(words.joinToString("") { "$it a\n" })
        }
    }

    private fun TestScope.voice(): KokoroVoice {
        val dispatcher = StandardTestDispatcher(testScheduler)
        return KokoroVoice(coordinator, AppDispatchers(dispatcher, dispatcher, dispatcher), { directory }) {
            loads++
            loadProblem?.let { throw EngineException(it) }
            engine
        }
    }

    private suspend fun problemOf(work: suspend () -> Unit): EngineProblem {
        try {
            work()
        } catch (failed: EngineException) {
            return failed.problem
        }
        fail("Nothing failed.")
        error("Unreachable")
    }

    @Test
    fun theVoicesAreThereOnlyWithAModel() = runTest {
        val voice = voice()
        assertEquals(20, voice.voices().size)
        assertEquals(heart, voice.voices().first().id)
        assertEquals("Heart", voice.voices().first().name)
        assertEquals(VoiceSex.Female, voice.voices().first().sex)
        directory = null
        assertTrue(voice.voices().isEmpty())
    }

    @Test
    fun speakerNumbersAreThoseOfTheModel() {
        assertEquals(3, KokoroSpeakers.number(heart))
        assertEquals(19, KokoroSpeakers.number(KokoroSpeakers.id("am_santa")))
        assertEquals(null, KokoroSpeakers.number(VoiceId("other")))
    }

    @Test
    fun theNoticeIsSpokenInPiecesAndTheModelThenClosed() = runTest {
        val voice = voice()
        assertTrue(voice.unsupportedWords(RECORDING_NOTICE, heart).isEmpty())
        val chunks = voice.speak(RECORDING_NOTICE, heart).toList()
        assertEquals(
            listOf("this call is about to be recorded.", "if you don't agree, please hang up now."),
            engine.said,
        )
        assertEquals(listOf(3, 3), engine.speakers)
        assertEquals(4, chunks.size)
        assertTrue(chunks.all { it.sampleRate == 24_000 })
        assertEquals(1, engine.closes)
        assertTrue(coordinator.loaded.value.isEmpty())
    }

    @Test
    fun formsTheDictionaryLacksCanStillBeSaid() = runTest {
        assertTrue(voice().unsupportedWords("two minutes", heart).isEmpty())
    }

    @Test
    fun anUnknownWordStopsEverythingBeforeTheModelIsLoaded() = runTest {
        val voice = voice()
        assertEquals(listOf("Zyx", "3"), voice.unsupportedWords("Call Zyx now 3", heart))
        val problem = problemOf { voice.speak("Call Zyx now", heart).toList() }
        assertEquals(EngineProblem.UnsupportedWords(listOf("Zyx")), problem)
        assertEquals(0, loads)
    }

    @Test
    fun textWithoutWordsIsSilentAndNeedsNoModel() = runTest {
        assertTrue(voice().speak("...", heart).toList().isEmpty())
        assertEquals(0, loads)
    }

    @Test
    fun aMissingModelOrAnotherVoiceIsReported() = runTest {
        val voice = voice()
        val missing = EngineProblem.ModelMissing(ModelKind.Voice)
        assertEquals(missing, problemOf { voice.speak("call", null).toList() })
        directory = null
        assertEquals(missing, problemOf { voice.speak("call", heart).toList() })
        assertEquals(missing, problemOf { voice.unsupportedWords("call", heart) })
    }

    @Test
    fun anUnreadableDictionaryIsALoadFailure() = runTest {
        directory = folder.newFolder()
        val problem = problemOf { voice().speak("call", heart).toList() }
        assertEquals(EngineProblem.LoadFailed(ModelKind.Voice), problem)
    }

    @Test
    fun aLoadOrWorkFailureComesOutAsItIs() = runTest {
        loadProblem = EngineProblem.LoadFailed(ModelKind.Voice)
        val voice = voice()
        assertEquals(loadProblem, problemOf { voice.speak("call", heart).toList() })
        loadProblem = null
        engine.problem = EngineProblem.Failed
        assertEquals(EngineProblem.Failed, problemOf { voice.speak("call", heart).toList() })
        assertEquals(1, engine.closes)
    }

    @Test
    fun cancellingStopsTheWorkAndClosesTheModel() = runTest {
        engine.hang = true
        val heard = CompletableDeferred<AudioChunk>()
        val voice = voice()
        val listening = launch { voice.speak("call. now.", heart).collect { heard.complete(it) } }
        heard.await()
        listening.cancel()
        advanceUntilIdle()
        assertFalse(engine.accepts)
        assertEquals(listOf("call."), engine.said)
        assertEquals(1, engine.closes)
        assertTrue(coordinator.loaded.value.isEmpty())
    }

    @Test
    fun takingOnePieceStopsTheRest() = runTest {
        voice().speak("call. now.", heart).first()
        advanceUntilIdle()
        assertEquals(1, engine.closes)
    }

    /** Makes two pieces of sound for each text, or waits for ever after the first. */
    private class FakeEngine : KokoroEngine {
        val said = mutableListOf<String>()
        val speakers = mutableListOf<Int>()
        var problem: EngineProblem? = null
        var hang = false
        var closes = 0

        /** What the voice answered to a piece offered after the work was cancelled. */
        var accepts = true

        override suspend fun synthesize(text: String, speaker: Int, onAudio: (AudioChunk) -> Boolean) {
            problem?.let { throw EngineException(it) }
            said += text
            speakers += speaker
            val chunk = AudioChunk(FloatArray(240) { 0.5f }, 24_000)
            onAudio(chunk)
            if (hang) {
                try {
                    awaitCancellation()
                } finally {
                    accepts = onAudio(chunk)
                }
            }
            onAudio(chunk)
        }

        override suspend fun close() {
            closes++
        }
    }
}
