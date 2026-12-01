/*
 * Between the voice engine's sound and the sound of a call: for the recording notice, the
 * assistant's replies (Take a Message) and type-to-speak.
 */
package dev.smartdialer.platform.audio.speech

import dev.smartdialer.domain.recording.AudioSide
import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.domain.recording.NoticeAudio
import dev.smartdialer.domain.speech.AudioChunk
import dev.smartdialer.domain.speech.Voice
import dev.smartdialer.model.CallId
import dev.smartdialer.model.NoticeOccasion
import dev.smartdialer.model.VoiceId
import dev.smartdialer.platform.audio.service.SAMPLE_RATES
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlin.math.roundToInt

private const val FULL = 32_767f

/** The rate speech at [rate] is played at: its own where a call route takes it. */
internal fun playableRate(rate: Int): Int = rate.coerceIn(SAMPLE_RATES.first, SAMPLE_RATES.last)

/** [chunk] as 16-bit mono PCM at [rate]. Channels are averaged; rates are joined by straight lines. */
internal fun monoPcm(chunk: CallAudioChunk, rate: Int): ByteArray {
    if (chunk.channels == 1 && chunk.sampleRateHz == rate && chunk.pcm.size % 2 == 0) return chunk.pcm
    val frames = chunk.pcm.size / (2 * chunk.channels)
    val mono = IntArray(frames) { frame ->
        var sum = 0
        repeat(chunk.channels) { channel -> sum += sampleAt(chunk.pcm, frame * chunk.channels + channel) }
        sum / chunk.channels
    }
    val count = (frames.toLong() * rate / chunk.sampleRateHz).toInt()
    val out = ByteArray(count * 2)
    for (index in 0 until count) {
        val position = index.toDouble() * chunk.sampleRateHz / rate
        val before = position.toInt().coerceAtMost(frames - 1)
        val after = (before + 1).coerceAtMost(frames - 1)
        val share = position - before
        putSample(out, index, (mono[before] * (1 - share) + mono[after] * share).roundToInt())
    }
    return out
}

/** The 16-bit little-endian sample at [index]. */
internal fun sampleAt(pcm: ByteArray, index: Int): Int =
    (pcm[2 * index + 1].toInt() shl 8) or (pcm[2 * index].toInt() and 0xFF)

internal fun putSample(pcm: ByteArray, index: Int, value: Int) {
    pcm[2 * index] = value.toByte()
    pcm[2 * index + 1] = (value shr 8).toByte()
}

/** The engine's samples from -1 to 1 as the user's side of a call. */
fun Flow<AudioChunk>.asCallAudio(): Flow<CallAudioChunk> = map { chunk ->
    val pcm = ByteArray(chunk.samples.size * 2)
    chunk.samples.forEachIndexed { index, sample ->
        val safe = if (sample.isFinite()) sample.coerceIn(-1f, 1f) else 0f
        putSample(pcm, index, (safe * FULL).roundToInt())
    }
    CallAudioChunk(pcm, chunk.sampleRate, side = AudioSide.Me)
}

/** Call audio as the engine takes it, for live transcription. Use one side at a time. */
fun Flow<CallAudioChunk>.asSpeechAudio(): Flow<AudioChunk> = map { chunk ->
    val mono = monoPcm(chunk, chunk.sampleRateHz)
    AudioChunk(FloatArray(mono.size / 2) { sampleAt(mono, it) / 32_768f }, chunk.sampleRateHz)
}

/**
 * The spoken notice, made by the app's [voice]. A [greeting] for the occasion is said before it,
 * never in place of it.
 */
class SpokenNotice(
    private val voice: Voice,
    private val voiceId: () -> VoiceId?,
    private val greeting: (CallId, NoticeOccasion) -> String? = { _, _ -> null },
) : NoticeAudio {
    override fun audio(call: CallId, occasion: NoticeOccasion, notice: String): Flow<CallAudioChunk> = flow {
        val words = listOfNotNull(greeting(call, occasion)?.trim()?.ifEmpty { null }, notice).joinToString(" ")
        emitAll(voice.speak(words, voiceId()).asCallAudio())
    }
}
