package dev.smartdialer.engine.speech.tts

import dev.smartdialer.domain.speech.AudioChunk
import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.domain.speech.Voice
import dev.smartdialer.domain.speech.VoiceChoice
import dev.smartdialer.model.ModelKind
import dev.smartdialer.model.VoiceId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FallbackVoiceTest {
    private val id = VoiceId("good")
    private val preferred = FakeVoice(rate = 24_000, listed = listOf(VoiceChoice(id, "Good")))
    private val system = FakeVoice(rate = 16_000)
    private val voice = FallbackVoice(preferred, system)

    private suspend fun rates(voiceId: VoiceId? = id) = voice.speak("hi", voiceId).toList().map { it.sampleRate }

    @Test
    fun theAskedVoiceSpeaksWhenItCan() = runTest {
        assertEquals(listOf(24_000), rates())
        assertEquals(preferred.listed, voice.voices())
        assertEquals(0, system.asked)
    }

    @Test
    fun theSystemSpeaksForNoVoiceAndForOneThatIsNotThere() = runTest {
        assertEquals(listOf(16_000), rates(null))
        assertEquals(listOf(16_000), rates(VoiceId("gone")))
        preferred.listed = emptyList()
        assertEquals(listOf(16_000), rates())
        assertEquals(0, preferred.asked)
    }

    @Test
    fun theSystemTakesOverWhenTheModelCannotBeUsed() = runTest {
        for (problem in listOf(
            EngineProblem.LoadFailed(ModelKind.Voice),
            EngineProblem.ModelMissing(ModelKind.Voice),
        )) {
            preferred.problem = problem
            assertEquals(listOf(16_000), rates())
            assertEquals(listOf("system"), voice.unsupportedWords("hi", id))
        }
    }

    @Test
    fun wordsItCannotSayAndOtherFailuresReachTheCaller() = runTest {
        for (problem in listOf(EngineProblem.UnsupportedWords(listOf("hi")), EngineProblem.Failed)) {
            preferred.problem = problem
            val failed = assertThrows(EngineException::class.java) { kotlinx.coroutines.runBlocking { rates() } }
            assertEquals(problem, failed.problem)
        }
        assertEquals(0, system.asked)
    }

    @Test
    fun theVoiceNeverChangesPartOfTheWay() = runTest {
        preferred.problem = EngineProblem.LoadFailed(ModelKind.Voice)
        preferred.soundFirst = true
        val heard = mutableListOf<AudioChunk>()
        var failed: EngineException? = null
        try {
            voice.speak("hi", id).collect { heard += it }
        } catch (problem: EngineException) {
            failed = problem
        }
        assertEquals(1, heard.size)
        assertTrue(failed != null)
        assertEquals(0, system.asked)
    }

    @Test
    fun unsupportedWordsComeFromTheVoiceThatWouldSpeak() = runTest {
        assertEquals(listOf("model"), voice.unsupportedWords("hi", id))
        assertEquals(listOf("system"), voice.unsupportedWords("hi", null))
    }

    private class FakeVoice(private val rate: Int, var listed: List<VoiceChoice> = emptyList()) : Voice {
        var problem: EngineProblem? = null
        var soundFirst = false
        var asked = 0

        override suspend fun voices() = listed

        override suspend fun unsupportedWords(text: String, voice: VoiceId?): List<String> {
            problem?.let { throw EngineException(it) }
            return listOf(if (rate == 24_000) "model" else "system")
        }

        override fun speak(text: String, voice: VoiceId?): Flow<AudioChunk> = flow {
            asked++
            if (soundFirst) emit(AudioChunk(FloatArray(1), rate))
            problem?.let { throw EngineException(it) }
            emit(AudioChunk(FloatArray(1), rate))
        }
    }
}
