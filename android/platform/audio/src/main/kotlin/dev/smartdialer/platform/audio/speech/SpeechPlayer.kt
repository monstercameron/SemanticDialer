package dev.smartdialer.platform.audio.speech

import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.model.CallId
import dev.smartdialer.platform.audio.AudioFailure
import dev.smartdialer.platform.audio.CallAudioException
import dev.smartdialer.platform.audio.CallAudioFocus
import dev.smartdialer.platform.audio.CallOutput
import dev.smartdialer.platform.audio.LiveAudioCalls
import dev.smartdialer.platform.audio.MicrophoneMute
import dev.smartdialer.platform.audio.audioBlocker
import dev.smartdialer.platform.audio.privileged.PrivilegedAudioProvider
import dev.smartdialer.platform.audio.privileged.SpeechRoute
import dev.smartdialer.platform.audio.privileged.SpeechSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex

/**
 * Sends sound into a call by one given way, one at a time. It stops at once when the call can no
 * longer take it, when its output changes, when audio focus is taken away or when it is cancelled.
 * It knows no loudspeaker: the only place sound can go is the user service's call route.
 */
internal class SpeechPlayer(
    private val provider: PrivilegedAudioProvider,
    private val calls: LiveAudioCalls,
    private val mute: MicrophoneMute?,
    private val focus: CallAudioFocus?,
) {
    private val speaking = Mutex()

    /** Null only when all of [audio] was played into [call]. */
    suspend fun play(
        call: CallId,
        output: CallOutput,
        route: SpeechRoute,
        audio: Flow<CallAudioChunk>,
        muteMicrophone: Boolean,
    ): AudioFailure? {
        if (!speaking.tryLock()) return AudioFailure.Busy
        return try {
            blocker(call, output) ?: speak(call, output, route, audio, muteMicrophone)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failed: CallAudioException) {
            // A call that ended is the reason, whatever it broke on the way.
            blocker(call, output) ?: failed.failure
        } catch (_: Exception) {
            blocker(call, output) ?: AudioFailure.Failed
        } finally {
            speaking.unlock()
        }
    }

    private fun blocker(call: CallId, output: CallOutput): AudioFailure? {
        val now = calls.calls.value
        return now.audioBlocker(call)
            ?: AudioFailure.RouteChanged.takeIf { now.first { it.id == call }.output != output }
    }

    private suspend fun speak(
        call: CallId,
        output: CallOutput,
        route: SpeechRoute,
        audio: Flow<CallAudioChunk>,
        muteMicrophone: Boolean,
    ): AudioFailure? {
        var session: SpeechSession? = null
        var muted = false
        var held: AutoCloseable? = null
        try {
            // So that the room is not mixed into what the other person hears.
            if (muteMicrophone && mute != null && !mute.muted) {
                mute.setMuted(true)
                muted = true
            }
            val stop = CompletableDeferred<AudioFailure>()
            held = focus?.request { stop.complete(AudioFailure.FocusLost) }
            return coroutineScope {
                val watcher = launch { stop.complete(calls.calls.mapNotNull { blocker(call, output) }.first()) }
                val work = async { send(call, output, route, audio) { session = it } }
                val result = select {
                    stop.onAwait { failure ->
                        work.cancel()
                        session?.close()
                        failure
                    }
                    work.onAwait { it }
                }
                watcher.cancel()
                result ?: blocker(call, output)
            }
        } finally {
            session?.close()
            runCatching { held?.close() }
            if (muted) mute?.setMuted(false)
        }
    }

    private suspend fun send(
        call: CallId,
        output: CallOutput,
        route: SpeechRoute,
        audio: Flow<CallAudioChunk>,
        opened: (SpeechSession) -> Unit,
    ): AudioFailure? {
        val service = provider.connect()
        var session: SpeechSession? = null
        var rate = 0
        audio.catch { throw CallAudioException(AudioFailure.BadAudio, it) }.collect { chunk ->
            if (rate == 0) rate = playableRate(chunk.sampleRateHz)
            val pcm = monoPcm(chunk, rate)
            if (pcm.isEmpty()) return@collect
            // Opened only now, so that a voice that makes nothing opens nothing.
            val open = session ?: service.openSpeech(route, rate, 1).also {
                session = it
                opened(it)
            }
            blocker(call, output)?.let { throw CallAudioException(it) }
            open.write(pcm)
        }
        return (session ?: return AudioFailure.BadAudio).finish()
    }
}
