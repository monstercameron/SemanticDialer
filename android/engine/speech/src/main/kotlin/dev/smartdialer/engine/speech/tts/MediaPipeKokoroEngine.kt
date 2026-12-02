/*
 * GPU-accelerated Kokoro-82M (.litertlm) via MediaPipe TextToSpeech. Tries Delegate.GPU first
 * (Adreno FP16 vocoder) and falls back to Delegate.CPU.
 */
package dev.smartdialer.engine.speech.tts

import android.content.Context
import com.google.mediapipe.tasks.audio.texttospeech.SynthesisOptions
import com.google.mediapipe.tasks.audio.texttospeech.TextToSpeech
import com.google.mediapipe.tasks.audio.texttospeech.TextToSpeechOptions
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import dev.smartdialer.domain.speech.AudioChunk
import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.model.ModelKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

internal const val KOKORO_LITERTLM = "kokoro_int8_gpu_fp16.litertlm"

internal class MediaPipeKokoroEngine private constructor(
    private val tts: TextToSpeech,
    private val thread: kotlinx.coroutines.ExecutorCoroutineDispatcher,
) : KokoroEngine {
    private val closed = AtomicBoolean()

    override suspend fun synthesize(text: String, speaker: Int, onAudio: (AudioChunk) -> Boolean) {
        val voiceName = KokoroSpeakers.name(speaker) ?: "af_heart"
        withContext(thread) {
            check(!closed.get()) { "Kokoro TTS is closed." }
            try {
                val result = tts.synthesize(text, SynthesisOptions(voiceId = voiceName))
                if (result.samples.isNotEmpty()) {
                    onAudio(AudioChunk(result.samples, result.sampleRateHz))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failed: Throwable) {
                throw EngineException(EngineProblem.Failed, failed)
            }
        }
    }

    override suspend fun close() {
        if (!closed.compareAndSet(false, true)) return
        try {
            withContext(NonCancellable + thread) { tts.close() }
        } finally {
            thread.close()
        }
    }

    companion object {
        suspend fun load(context: Context, directory: File): MediaPipeKokoroEngine {
            val app = context.applicationContext
            val modelFile = File(directory, KOKORO_LITERTLM)
            val cacheDir = File(app.cacheDir, "mediapipe_tts_cache").apply { mkdirs() }
            val thread = Executors.newSingleThreadExecutor { Thread(it, "tts-litert") }.asCoroutineDispatcher()
            return try {
                val tts = withContext(thread) {
                    fun openWith(delegate: Delegate): TextToSpeech {
                        val options = TextToSpeechOptions(
                            baseOptions = BaseOptions.builder()
                                .setModelAssetPath(modelFile.absolutePath)
                                .setDelegate(delegate)
                                .build(),
                            defaultVoiceId = "af_heart",
                            speakingRate = 1.0f,
                            cacheDirectory = cacheDir.absolutePath,
                        )
                        return TextToSpeech.create(options)
                    }
                    try {
                        openWith(Delegate.GPU)
                    } catch (_: Throwable) {
                        openWith(Delegate.CPU)
                    }
                }
                MediaPipeKokoroEngine(tts, thread)
            } catch (failed: Throwable) {
                thread.close()
                throw EngineException(EngineProblem.LoadFailed(ModelKind.Voice), failed)
            }
        }
    }
}
