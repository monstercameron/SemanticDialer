package dev.smartdialer.engine.speech.tts

import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.model.ModelKind
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
class SystemVoiceTest {
    private val session = FakeSession()
    private var connects = true

    private fun TestScope.voice() = SystemVoice(
        tts = { session.takeIf { connects } },
        dispatcher = StandardTestDispatcher(testScheduler),
        userLocale = { Locale.US },
    )

    private suspend fun problemOf(voice: SystemVoice, text: String = "hello"): EngineProblem? = try {
        voice.speak(text, null).toList()
        null
    } catch (failed: EngineException) {
        failed.problem
    }

    @Test
    fun theSoundArrivesAsSamplesAtTheEnginesRate() = runTest {
        val chunks = voice().speak("hello", null).toList()
        assertEquals(1, chunks.size)
        assertEquals(22_050, chunks[0].sampleRate)
        assertArrayEquals(floatArrayOf(0.5f, -0.5f), chunks[0].samples, 0f)
        assertEquals("en-offline", session.used)
        assertEquals(1, session.closes)
    }

    @Test
    fun longTextIsSpokenInPieces() = runTest {
        session.longestInput = 12
        assertEquals(2, voice().speak("one two. three four", null).toList().size)
        assertEquals(listOf("one two.", "three four"), session.spoken)
    }

    @Test
    fun blankTextNeedsNoEngine() = runTest {
        connects = false
        assertTrue(voice().speak("  ", null).toList().isEmpty())
    }

    @Test
    fun anEngineThatWillNotStartIsALoadFailure() = runTest {
        connects = false
        assertEquals(EngineProblem.LoadFailed(ModelKind.Voice), problemOf(voice()))
    }

    @Test
    fun aNetworkVoiceIsNeverUsed() = runTest {
        session.voices = listOf(SystemVoiceTraits("en-network", "en", "US", needsNetwork = true))
        assertEquals(EngineProblem.ModelMissing(ModelKind.Voice), problemOf(voice()))
        assertNull(session.used)
        assertTrue(session.spoken.isEmpty())
        assertEquals(1, session.closes)
    }

    @Test
    fun aVoiceThatCannotBeSetIsNotReplaced() = runTest {
        session.usable = false
        assertEquals(EngineProblem.ModelMissing(ModelKind.Voice), problemOf(voice()))
        assertTrue(session.spoken.isEmpty())
    }

    @Test
    fun theEnginesFailuresAreTyped() = runTest {
        val voice = voice()
        session.script = { listOf(SystemTtsEvent.Error()) }
        assertEquals(EngineProblem.Failed, problemOf(voice))
        session.script = { listOf(SystemTtsEvent.Error(noVoiceData = true)) }
        assertEquals(EngineProblem.ModelMissing(ModelKind.Voice), problemOf(voice))
        // Success without any sound.
        session.script = { listOf(SystemTtsEvent.Done) }
        assertEquals(EngineProblem.Failed, problemOf(voice))
        // Sound before saying what kind it is.
        session.script = { listOf(SystemTtsEvent.Audio(ByteArray(2))) }
        assertEquals(EngineProblem.Failed, problemOf(voice))
        session.script = { listOf(SystemTtsEvent.Begin(22_050, null, 1)) }
        assertEquals(EngineProblem.Failed, problemOf(voice))
        session.starts = false
        assertEquals(EngineProblem.Failed, problemOf(voice))
        session.failure = IllegalStateException()
        assertEquals(EngineProblem.Failed, problemOf(voice))
        assertEquals(7, session.closes)
    }

    @Test
    fun aSilentEngineIsGivenUpOn() = runTest {
        session.script = { emptyList() }
        assertEquals(EngineProblem.Failed, problemOf(voice()))
        assertEquals(1, session.closes)
    }

    @Test
    fun cancellingClosesTheConnection() = runTest {
        session.script = { emptyList() }
        val voice = voice()
        val listening = launch { voice.speak("hello", null).toList() }
        runCurrent()
        advanceTimeBy(1_000)
        assertEquals(0, session.closes)
        listening.cancel()
        runCurrent()
        assertEquals(1, session.closes)
    }

    @Test
    fun theUsersOwnEnglishComesFirstThenTheUsualVoiceThenTheBest() {
        val american = SystemVoiceTraits("us", "en", "US", needsNetwork = false, quality = 1)
        val better = SystemVoiceTraits("us-better", "eng", "USA", needsNetwork = false, quality = 2)
        val british = SystemVoiceTraits("gb", "en", "GB", needsNetwork = false, quality = 5)
        val french = SystemVoiceTraits("fr", "fr", "FR", needsNetwork = false, quality = 5)
        val absent = SystemVoiceTraits("absent", "en", "US", needsNetwork = false, installed = false, quality = 9)
        val voices = listOf(american, better, british, french, absent)
        assertEquals(better, pickOfflineVoice(voices, Locale.US, null))
        assertEquals(american, pickOfflineVoice(voices, Locale.US, "us"))
        assertEquals(british, pickOfflineVoice(voices, Locale.UK, "us"))
        // Someone who uses another language hears American English.
        assertEquals(better, pickOfflineVoice(voices, Locale.FRANCE, "fr"))
        assertNull(pickOfflineVoice(listOf(french, absent), Locale.US, null))
    }

    @Test
    fun textIsCutAfterASentenceElseAtASpaceElseWhereItMust() {
        assertEquals(listOf("ab. cd"), splitText(" ab. cd ", 100))
        assertEquals(listOf("ab.", "cd ef"), splitText("ab. cd ef", 6))
        assertEquals(listOf("abc", "def"), splitText("abc def", 4))
        assertEquals(listOf("abcd", "ef"), splitText("abcdef", 4))
        assertEquals(listOf("ab", "😀c"), splitText("ab😀c", 3))
    }

    @Test
    fun pcmOfEveryKindBecomesMono() {
        assertArrayEquals(
            floatArrayOf(0f, -1f),
            PcmDecoder(PcmEncoding.Pcm8, 1).decode(byteArrayOf(128.toByte(), 0)),
            0f,
        )
        // Two channels, 0.5 and 0, then half a sample that the next piece completes.
        val stereo = PcmDecoder(PcmEncoding.Pcm16, 2)
        assertArrayEquals(floatArrayOf(0.25f), stereo.decode(byteArrayOf(0, 0x40, 0, 0, 0)), 0f)
        assertArrayEquals(floatArrayOf(0.5f), stereo.decode(byteArrayOf(0x40, 0, 0x40)), 0f)
        val float = java.nio.ByteBuffer.allocate(8).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            .putFloat(0.75f).putFloat(3f).array()
        assertArrayEquals(floatArrayOf(0.75f, 1f), PcmDecoder(PcmEncoding.Float32, 1).decode(float), 0f)
    }

    private class FakeSession : SystemTtsSession {
        override var voices = listOf(SystemVoiceTraits("en-offline", "en", "US", needsNetwork = false))
        override val usualVoice: String? = null
        override var longestInput = 4_000
        var usable = true
        var starts = true
        var failure: RuntimeException? = null
        var used: String? = null
        var closes = 0
        val spoken = mutableListOf<String>()
        var script: () -> List<SystemTtsEvent> = {
            listOf(
                SystemTtsEvent.Begin(22_050, PcmEncoding.Pcm16, 1),
                SystemTtsEvent.Audio(byteArrayOf(0, 0x40, 0, 0xC0.toByte())),
                SystemTtsEvent.Done,
            )
        }

        override fun use(voice: String): Boolean {
            if (usable) used = voice
            return usable
        }

        override fun synthesize(text: String, listener: (SystemTtsEvent) -> Unit): Boolean {
            failure?.let { throw it }
            if (!starts) return false
            spoken += text
            script().forEach(listener)
            return true
        }

        override fun close() {
            closes++
        }
    }
}
