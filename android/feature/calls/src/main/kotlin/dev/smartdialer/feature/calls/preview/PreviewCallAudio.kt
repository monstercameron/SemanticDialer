package dev.smartdialer.feature.calls.preview

import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.domain.recording.CallAudioInjector
import dev.smartdialer.domain.recording.InjectResult
import dev.smartdialer.domain.recording.NoticeAudio
import dev.smartdialer.model.CallId
import dev.smartdialer.model.NoticeOccasion
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flowOf
import java.time.Duration

/** How long the preview takes to act out the notice. */
internal val NOTICE_PREVIEW: Duration = Duration.ofSeconds(4)

private const val SAMPLE_RATE_HZ = 8_000
private const val BYTES_PER_SAMPLE = 2

/**
 * Acts out the recording notice for sample calls: nothing is spoken or heard, a short wait stands in
 * for it. It exists only behind a [PretendPhone]. Real calls have no recorder at all, so a notice
 * can never be faked on one.
 */
internal class PreviewCallAudio :
    CallAudioInjector,
    NoticeAudio {
    override fun audio(call: CallId, occasion: NoticeOccasion, notice: String): Flow<CallAudioChunk> {
        val bytes = (NOTICE_PREVIEW.seconds * SAMPLE_RATE_HZ * BYTES_PER_SAMPLE).toInt()
        return flowOf(CallAudioChunk(ByteArray(bytes), SAMPLE_RATE_HZ))
    }

    override suspend fun play(call: CallId, audio: Flow<CallAudioChunk>): InjectResult {
        audio.collect()
        delay(NOTICE_PREVIEW.toMillis())
        return InjectResult.Played
    }
}
