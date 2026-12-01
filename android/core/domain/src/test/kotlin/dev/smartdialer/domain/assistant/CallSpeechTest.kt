package dev.smartdialer.domain.assistant

import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.domain.recording.CallAudioInjector
import dev.smartdialer.domain.recording.InjectResult
import dev.smartdialer.domain.speech.AudioChunk
import dev.smartdialer.model.CallId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration

@OptIn(ExperimentalCoroutinesApi::class)
class CallSpeechTest {
    private val call = CallId("call")
    private val sound = CallAudioChunk(ByteArray(320), 16_000)
    private val second = Duration.ofSeconds(1)

    private fun injector(result: InjectResult = InjectResult.Played) = CallAudioInjector { _, audio ->
        audio.collect { }
        result
    }

    @Test
    fun `engine sound becomes call sound and back`() {
        val samples = floatArrayOf(0f, 0.5f, -0.5f, 1f, -1f, 2f)
        val converted = AudioChunk(samples, 8_000).toCallAudio()
        assertEquals(8_000, converted.sampleRateHz)
        assertEquals(1, converted.channels)
        val back = converted.toSpeechAudio()
        assertArrayEquals(floatArrayOf(0f, 0.5f, -0.5f, 1f, -1f, 1f), back.samples, 0.001f)
    }

    @Test
    fun `channels are averaged`() {
        // One frame of two channels: 0x2000 and 0x4000.
        val stereo = CallAudioChunk(byteArrayOf(0, 0x20, 0, 0x40), 16_000, channels = 2)
        assertArrayEquals(floatArrayOf(0.375f), stereo.toSpeechAudio().samples, 0.001f)
    }

    @Test
    fun `a quiet line is not audible`() {
        assertFalse(sound.isAudible())
        assertFalse(CallAudioChunk(ByteArray(0), 16_000).isAudible())
        assertTrue(CallAudioChunk(byteArrayOf(0, 0x20), 16_000).isAudible())
    }

    @Test
    fun `playing succeeds only with sound`() = runTest {
        assertEquals(InjectResult.Played, playWithin(second, injector(), call, flowOf(sound)))
        assertEquals(InjectResult.Failed, playWithin(second, injector(), call, emptyFlow()))
        val failing = flow<CallAudioChunk> { error("no voice") }
        assertEquals(InjectResult.Failed, playWithin(second, injector(), call, failing))
        val cancelling = CallAudioInjector { _, _ -> throw CancellationException("gave up") }
        assertEquals(InjectResult.Failed, playWithin(second, cancelling, call, flowOf(sound)))
        val endless = CallAudioInjector { _, _ ->
            delay(60_000)
            InjectResult.Played
        }
        assertNull(playWithin(second, endless, call, flowOf(sound)))
    }

    @Test
    fun `turns keep two sounds apart and are given up on cancelling`() = runTest {
        val turns = SpeechTurns()
        var playing = 0
        var most = 0
        var played = 0
        val slow = turns.taking { _, _ ->
            playing++
            most = maxOf(most, playing)
            try {
                delay(1_000)
                played++
                InjectResult.Played
            } finally {
                playing--
            }
        }
        val first = launch { slow.play(call, flowOf(sound)) }
        launch { slow.play(call, flowOf(sound)) }
        launch { slow.play(call, flowOf(sound)) }
        testScheduler.advanceTimeBy(500)
        first.cancel()
        testScheduler.advanceUntilIdle()
        assertEquals(1, most)
        assertEquals(2, played)
    }

    @Test
    fun `another sound takes over only when the first made none`() = runTest {
        val other = flowOf(sound, sound)
        assertEquals(2, emptyFlow<CallAudioChunk>().orElse(other).toList().size)
        assertEquals(2, flow<CallAudioChunk> { error("gone") }.orElse(other).toList().size)
        assertEquals(1, flowOf(sound).orElse(other).toList().size)
        val breaking = flow {
            emit(sound)
            error("broke")
        }
        assertTrue(runCatching { breaking.orElse(other).toList() }.isFailure)
        // A failure of whoever listens is not answered with more sound.
        var received = 0
        val listener = runCatching {
            flowOf(sound).orElse(other).collect {
                received++
                error("listener")
            }
        }
        assertTrue(listener.isFailure)
        assertEquals(1, received)
    }
}
