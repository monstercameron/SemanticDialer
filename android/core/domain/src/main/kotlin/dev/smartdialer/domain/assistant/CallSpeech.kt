// Between the speech engines' sound and the sound of a call, and the one way words are played into
// a call: bounded in time and reported honestly.

package dev.smartdialer.domain.assistant

import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.domain.recording.CallAudioInjector
import dev.smartdialer.domain.recording.InjectResult
import dev.smartdialer.domain.speech.AudioChunk
import dev.smartdialer.domain.speech.Voice
import dev.smartdialer.model.CallId
import dev.smartdialer.model.VoiceId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import kotlin.math.roundToInt
import kotlin.math.sqrt

private const val FULL = 32_767f

/** A caller's sound louder than this, on average, counts as someone saying something. */
private const val QUIET_LEVEL = 500.0

/** This engine sound as 16-bit little-endian mono call audio. */
fun AudioChunk.toCallAudio(): CallAudioChunk {
    val pcm = ByteArray(samples.size * 2)
    for (index in samples.indices) {
        val value = (samples[index].coerceIn(-1f, 1f) * FULL).roundToInt()
        pcm[index * 2] = value.toByte()
        pcm[index * 2 + 1] = (value shr 8).toByte()
    }
    return CallAudioChunk(pcm, sampleRate)
}

private fun CallAudioChunk.sample(index: Int): Int =
    (pcm[index * 2].toInt() and 0xff) or (pcm[index * 2 + 1].toInt() shl 8)

/** This call audio as engine sound, its channels averaged. */
fun CallAudioChunk.toSpeechAudio(): AudioChunk {
    val frames = pcm.size / (2 * channels)
    val samples = FloatArray(frames) { frame ->
        var sum = 0
        repeat(channels) { sum += sample(frame * channels + it) }
        sum / channels / (FULL + 1)
    }
    return AudioChunk(samples, sampleRateHz)
}

/** Whether there is more in this sound than a quiet line. */
internal fun CallAudioChunk.isAudible(): Boolean {
    val count = pcm.size / 2
    if (count == 0) return false
    var squares = 0.0
    for (index in 0 until count) {
        val value = sample(index).toDouble()
        squares += value * value
    }
    return sqrt(squares / count) > QUIET_LEVEL
}

/**
 * The sound of [text] in [chosen] voice. If that voice fails before making any sound, the phone's
 * own voice says it instead.
 */
internal fun Voice.callAudio(text: String, chosen: VoiceId?): Flow<CallAudioChunk> {
    val system = flow { emitAll(speak(text, null).map { it.toCallAudio() }) }
    if (chosen == null) return system
    return flow { emitAll(speak(text, chosen).map { it.toCallAudio() }) }.orElse(system)
}

/** This sound, or [other] if this one ends or fails without having made any. */
internal fun Flow<CallAudioChunk>.orElse(other: Flow<CallAudioChunk>): Flow<CallAudioChunk> {
    val first = this
    return flow {
        var sounded = false
        emitAll(
            first.onEach { if (it.pcm.isNotEmpty()) sounded = true }
                // Only failures of the sound itself: not of whoever is playing it.
                .catch { if (sounded) throw it },
        )
        if (!sounded) emitAll(other)
    }
}

/**
 * Lets one sound at a time into the calls. Give the recording controller, the assistant and
 * type-to-speak injectors made here, so that a notice never fails because a sentence is playing.
 */
class SpeechTurns {
    private val turn = Mutex()

    /** [injector], waiting for its turn. Cancelling gives the turn up. */
    fun taking(injector: CallAudioInjector): CallAudioInjector =
        CallAudioInjector { call, audio -> turn.withLock { injector.play(call, audio) } }
}

/**
 * Plays [audio] into [call] as a child of this scope. [InjectResult.Played] only when it played to
 * its end and held some sound; null when it did not return within [limit]. It stops the sound when
 * the caller is cancelled, and never waits for an injector that will not stop.
 */
internal suspend fun CoroutineScope.playWithin(
    limit: Duration,
    injector: CallAudioInjector,
    call: CallId,
    audio: Flow<CallAudioChunk>,
): InjectResult? {
    val playing = async {
        try {
            var length = Duration.ZERO
            val result = injector.play(call, audio.onEach { length += it.duration })
            if (result == InjectResult.Played && length.isZero) InjectResult.Failed else result
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            InjectResult.Failed
        }
    }
    return try {
        withTimeoutOrNull(limit.toMillis()) { playing.await() }
    } catch (_: CancellationException) {
        // The caller's own cancellation comes first; otherwise the injector gave up by itself.
        currentCoroutineContext().ensureActive()
        InjectResult.Failed
    } finally {
        playing.cancel()
    }
}
