/*
 * Live recognition with Parakeet-TDT-0.6B-v3 packaged as a LiteRT-LM bundle (.litertlm) via
 * MediaPipe AudioTranscriber. Tries GPU acceleration first and falls back to CPU.
 */
package dev.smartdialer.engine.speech.stt

import android.content.Context
import com.google.mediapipe.tasks.audio.audiotranscriber.AudioTranscriber
import com.google.mediapipe.tasks.audio.audiotranscriber.AudioTranscriber.AudioTranscriberOptions
import com.google.mediapipe.tasks.audio.audiotranscriber.AudioTranscriberResult
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import dev.smartdialer.model.ModelKind
import java.io.File

internal const val PARAKEET_LITERTLM = "parakeet_tdt_0.6b_v3_5s_i8_stateful.litertlm"

internal class MediaPipeParakeetModel private constructor(
    private val native: OnOwnThread<AudioTranscriber>,
) : LiveModel {
    override suspend fun open(): LiveSession = Session()

    override suspend fun close() = native.close()

    private inner class Session : LiveSession {
        private var nextId = 1L
        private var currentInterimId: Long? = null

        private fun mapResult(result: AudioTranscriberResult): List<Heard> {
            val out = mutableListOf<Heard>()
            for (segment in result.segments()) {
                val text = segment.transcript().orEmpty().trim()
                if (text.isEmpty()) continue
                val startSec = (segment.fromTimestampMs() / 1000f).coerceAtLeast(0f)
                val endSec = (segment.toTimestampMs() / 1000f).coerceAtLeast(startSec)
                val durationSec = (endSec - startSec).coerceAtLeast(0f)
                val complete = segment.isFinal()
                val id = if (complete) {
                    (currentInterimId ?: nextId++).also { currentInterimId = null }
                } else {
                    currentInterimId ?: (nextId++).also { currentInterimId = it }
                }
                out += Heard(
                    key = id,
                    startSeconds = startSec,
                    text = text,
                    isFinal = complete,
                    durationSeconds = durationSec,
                )
            }
            return out
        }

        override suspend fun accept(samples: FloatArray): List<Heard> = native.run { transcriber ->
            if (samples.isEmpty()) return@run emptyList()
            mapResult(transcriber.transcribe(samples, /* endOfStream = */ false))
        }

        override suspend fun finish(): List<Heard> = native.run { transcriber ->
            mapResult(transcriber.finishStream())
        }

        override suspend fun close() {
            // AudioTranscriber resets its stream state on finishStream(); nothing extra to free per session.
        }
    }

    companion object {
        suspend fun load(context: Context, folder: File): MediaPipeParakeetModel {
            val app = context.applicationContext
            val modelFile = File(folder, PARAKEET_LITERTLM)
            val cacheDir = File(app.cacheDir, "mediapipe_asr_cache").apply { mkdirs() }
            return MediaPipeParakeetModel(
                OnOwnThread.load(
                    ModelKind.LiveTranscription,
                    modelThread("stt-litert"),
                    create = {
                        fun openWith(delegate: Delegate): AudioTranscriber {
                            val options = AudioTranscriberOptions.builder()
                                .setBaseOptions(
                                    BaseOptions.builder()
                                        .setModelAssetPath(modelFile.absolutePath)
                                        .setDelegate(delegate)
                                        .build(),
                                )
                                .setSampleRateHz(SPEECH_RATE)
                                .setEnableInterimResults(true)
                                .setCacheDir(cacheDir.absolutePath)
                                .build()
                            return AudioTranscriber.createFromOptions(app, options).apply {
                                runCatching { prewarm() }
                            }
                        }
                        try {
                            openWith(Delegate.GPU)
                        } catch (_: Throwable) {
                            openWith(Delegate.CPU)
                        }
                    },
                    release = { it.close() },
                ),
            )
        }
    }
}
