package dev.smartdialer.domain.recording

import dev.smartdialer.model.CallId
import dev.smartdialer.model.NoticeOccasion
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import java.time.Duration

/** Whose voice audio carries. */
enum class AudioSide { Me, Them, Both }

/** A piece of sound as 16-bit PCM, interleaved when it has more than one channel. */
class CallAudioChunk(
    val pcm: ByteArray,
    val sampleRateHz: Int,
    val channels: Int = 1,
    val side: AudioSide = AudioSide.Both,
) {
    init {
        require(sampleRateHz > 0 && channels > 0) { "Audio needs a positive rate and channel count." }
    }

    val duration: Duration
        get() = Duration.ofNanos(pcm.size / (2L * channels) * 1_000_000_000L / sampleRateHz)
}

/** Takes the sound of a call. It cannot be asked to without a [RecordingGrant]. */
interface CallAudioCapture {
    /**
     * The sound of [call] while [grant] lasts. An implementation refuses a grant made for another
     * call, completes when the grant is withdrawn, and fails rather than fall back to the microphone.
     * Callers use [captureWhileGranted].
     */
    fun capture(call: CallId, grant: RecordingGrant): Flow<CallAudioChunk>
}

/** The sound of the grant's call, cut off as soon as the grant is withdrawn. */
fun CallAudioCapture.captureWhileGranted(grant: RecordingGrant): Flow<CallAudioChunk> = channelFlow {
    if (!grant.isActive) return@channelFlow
    val reading = launch { capture(grant.call, grant).collect { send(it) } }
    val watching = launch {
        grant.active.first { !it }
        reading.cancel()
    }
    reading.join()
    watching.cancel()
    // Checked again on delivery, so that nothing buffered arrives after the withdrawal.
}.takeWhile { grant.isActive }

/** How speaking into a call went. Only [Played] means the other person was sent all of it. */
enum class InjectResult {
    /** All of the audio was played into the call, to its end. */
    Played,

    /** It stopped early, such as through hold or a route change. */
    Interrupted,

    /** This phone cannot speak into this call. */
    Unavailable,
    Failed,
}

/**
 * Speaks into a call. It takes no [RecordingGrant]: the notice has to be spoken before one can
 * exist, and the assistant also speaks on calls that are never recorded.
 */
fun interface CallAudioInjector {
    /**
     * Plays [audio] to the other side of [call] and returns when playback has ended, not when the
     * last piece was handed over. It never uses the loudspeaker. Cancelling it stops the sound.
     */
    suspend fun play(call: CallId, audio: Flow<CallAudioChunk>): InjectResult
}

/** Makes the sound of the notice. */
fun interface NoticeAudio {
    /**
     * The spoken form of [notice], which is [RECORDING_NOTICE]. An implementation may put the
     * greeting for [occasion] before it, and says [notice] in full.
     */
    fun audio(call: CallId, occasion: NoticeOccasion, notice: String): Flow<CallAudioChunk>
}
