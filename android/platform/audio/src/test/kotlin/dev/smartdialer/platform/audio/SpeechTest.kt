package dev.smartdialer.platform.audio

import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.domain.recording.InjectResult
import dev.smartdialer.domain.speech.AudioChunk
import dev.smartdialer.platform.audio.privileged.SpeechRoute
import dev.smartdialer.platform.audio.privileged.interruptible
import dev.smartdialer.platform.audio.probe.AudioAbility
import dev.smartdialer.platform.audio.speech.PrivilegedCallInjector
import dev.smartdialer.platform.audio.speech.SpeechPlayer
import dev.smartdialer.platform.audio.speech.asCallAudio
import dev.smartdialer.platform.audio.speech.asSpeechAudio
import dev.smartdialer.platform.audio.speech.monoPcm
import dev.smartdialer.platform.audio.speech.playableRate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private fun words(bytes: Int = 640) = CallAudioChunk(ByteArray(bytes) { 3 }, 24_000)

@OptIn(ExperimentalCoroutinesApi::class)
class InjectorTest {
    private val audio = FakeAudio()
    private val calls = FakeCalls()
    private val mute = FakeMute()
    private val focus = FakeFocus()
    private val store = results().apply { prove() }
    private val failure = MutableStateFlow<AudioFailure?>(null)
    private val player = SpeechPlayer(audio, calls, mute, focus, setups())

    private fun injector(muting: Boolean = true) =
        PrivilegedCallInjector(player, calls, capabilities(store).routes, muting, failure)

    /** Speech that goes on until cancelled. */
    private fun endless() = flow {
        emit(words())
        awaitCancellation()
    }

    @Test
    fun playsAllByTheProvenRouteAndRestoresTheMicrophone() = runTest {
        assertEquals(InjectResult.Played, injector().play(CALL, flowOf(words(), words(320))))
        val session = audio.speeches.single()
        assertEquals(SpeechRoute.Redirect, session.route)
        assertEquals(24_000, session.rate)
        assertEquals(960, session.played.size())
        assertTrue(session.finished && session.closed)
        assertEquals(listOf(true, false), mute.changes)
        assertEquals(0, focus.held)
        assertNull(failure.value)
    }

    @Test
    fun leavesAMutedMicrophoneMuted() = runTest {
        mute.state = true
        injector().play(CALL, flowOf(words()))
        assertTrue(mute.changes.isEmpty())
    }

    @Test
    fun canLeaveTheMicrophoneOpenForTypedSpeech() = runTest {
        injector(muting = false).play(CALL, flowOf(words()))
        assertTrue(mute.changes.isEmpty())
    }

    @Test
    fun speaksNowhereWithoutProof() = runTest {
        calls.change { it.copy(output = CallOutput.Speaker) }
        assertEquals(InjectResult.Unavailable, injector().play(CALL, flowOf(words())))
        assertEquals(AudioFailure.NotProven, failure.value)
        assertEquals(0, audio.connections)
        assertTrue(mute.changes.isEmpty())
    }

    @Test
    fun saysNothingOnAnEmergencyCall() = runTest {
        calls.change { it.copy(emergency = true) }
        assertEquals(InjectResult.Unavailable, injector().play(CALL, flowOf(words())))
        assertEquals(0, audio.connections)
    }

    @Test
    fun aHeldCallIsAnInterruption() = runTest {
        calls.change { it.copy(held = true) }
        assertEquals(InjectResult.Interrupted, injector().play(CALL, flowOf(words())))
    }

    @Test
    fun stopsWhenTheCallEnds() = runTest {
        val result = async { injector().play(CALL, endless()) }
        runCurrent()
        calls.endAll()
        runCurrent()
        assertEquals(InjectResult.Interrupted, result.await())
        assertTrue(audio.speeches.single().closed)
        assertEquals(false, mute.muted)
    }

    @Test
    fun stopsWhenTheOutputChanges() = runTest {
        val result = async { injector().play(CALL, endless()) }
        runCurrent()
        calls.change { it.copy(output = CallOutput.Speaker) }
        runCurrent()
        assertEquals(InjectResult.Interrupted, result.await())
        assertEquals(AudioFailure.RouteChanged, failure.value)
        assertTrue(audio.speeches.single().closed)
    }

    @Test
    fun stopsWhenAudioFocusIsLost() = runTest {
        val result = async { injector().play(CALL, endless()) }
        runCurrent()
        focus.lose()
        runCurrent()
        assertEquals(InjectResult.Interrupted, result.await())
    }

    @Test
    fun aRefusedFocusDoesNotStopSpeech() = runTest {
        focus.grant = false
        assertEquals(InjectResult.Played, injector().play(CALL, flowOf(words())))
    }

    @Test
    fun cancellingStopsTheSound() = runTest {
        val job = launch { injector().play(CALL, endless()) }
        runCurrent()
        job.cancelAndJoin()
        assertTrue(audio.speeches.single().closed)
        assertEquals(false, mute.muted)
    }

    @Test
    fun oneSpeechAtATime() = runTest {
        val first = launch { injector().play(CALL, endless()) }
        runCurrent()
        assertEquals(InjectResult.Failed, injector().play(CALL, flowOf(words())))
        assertEquals(AudioFailure.Busy, failure.value)
        first.cancel()
    }

    @Test
    fun waitsForPlaybackAndACallEndingDuringItInterrupts() = runTest {
        audio.prepareSpeech = { it.hold = CompletableDeferred() }
        val result = async { injector().play(CALL, flowOf(words())) }
        runCurrent()
        assertTrue(result.isActive)
        calls.endAll()
        runCurrent()
        assertEquals(InjectResult.Interrupted, result.await())
    }

    @Test
    fun aRouteThatIsNotTheCallEndsTheProof() = runTest {
        audio.prepareSpeech = { it.ending = AudioFailure.RouteNotTelephony }
        assertEquals(InjectResult.Unavailable, injector().play(CALL, flowOf(words())))
        assertTrue(store.all.value.single { it.ability == AudioAbility.SpeakToCaller }.works.not())
        assertEquals(false, capabilities(store, calls = calls).canSpeakNotice(CallOutput.Earpiece))
    }

    @Test
    fun noSoundOrABrokenVoiceIsAFailure() = runTest {
        assertEquals(InjectResult.Failed, injector().play(CALL, emptyFlow()))
        assertEquals(InjectResult.Failed, injector().play(CALL, flow { error("No voice.") }))
        assertEquals(AudioFailure.BadAudio, failure.value)
        assertTrue(audio.speeches.isEmpty())
    }

    @Test
    fun noShizukuIsUnavailable() = runTest {
        audio.unavailable = AudioFailure.ShizukuUnavailable
        assertEquals(InjectResult.Unavailable, injector().play(CALL, flowOf(words())))
        assertEquals(false, mute.muted)
    }
}

class SpeechAudioTest {
    @Test
    fun mixesChannelsAndChangesTheRate() {
        // Two frames of stereo: (100, 300) and (500, 700).
        val stereo = CallAudioChunk(byteArrayOf(100, 0, 44, 1, -12, 1, -68, 2), 8_000, channels = 2)
        assertArrayEquals(byteArrayOf(-56, 0, 88, 2), monoPcm(stereo, 8_000))
        assertEquals(8, monoPcm(stereo, 16_000).size)
    }

    @Test
    fun keepsRatesACallTakes() {
        assertEquals(24_000, playableRate(24_000))
        assertEquals(48_000, playableRate(96_000))
        assertEquals(8_000, playableRate(4_000))
    }

    @Test
    fun convertsToAndFromTheEnginesSamples() = runTest {
        val call = flowOf(AudioChunk(floatArrayOf(0.5f, -2f, Float.NaN), 16_000)).asCallAudio().first()
        assertEquals(6, call.pcm.size)
        val back = flowOf(call).asSpeechAudio().toList().single()
        assertArrayEquals(floatArrayOf(0.5f, -1f, 0f), back.samples, 0.001f)
    }
}

class InterruptibleTest {
    @Test
    fun cancellationInterruptsABlockedThread() = runBlocking {
        val blocked = CountDownLatch(1)
        val release = CountDownLatch(1)
        val job = launch {
            interruptible(Dispatchers.IO, { release.countDown() }) {
                blocked.countDown()
                release.await(10, TimeUnit.SECONDS)
            }
        }
        launch(Dispatchers.IO) { blocked.await() }.join()
        withTimeout(2_000) { job.cancelAndJoin() }
        assertEquals(0L, release.count)
    }

    @Test
    fun anOrdinaryEndInterruptsNothing() = runBlocking {
        var interrupted = false
        assertEquals(1, interruptible(Dispatchers.IO, { interrupted = true }) { 1 })
        runCatching { interruptible(Dispatchers.IO, { interrupted = true }) { error("broken") } }
        assertEquals(false, interrupted)
    }
}
