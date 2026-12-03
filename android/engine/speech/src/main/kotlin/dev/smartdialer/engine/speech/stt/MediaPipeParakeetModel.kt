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

/** Feed MediaPipe ~250 ms at a time so JNI overhead stays low while interim captions stay snappy. */
private const val STREAM_STEP_SAMPLES = SPEECH_RATE / 4

internal class MediaPipeParakeetModel private constructor(
    private val native: OnOwnThread<Pool>,
) : LiveModel {
    private class Pool(
        val primary: AudioTranscriber,
        val createExtra: () -> AudioTranscriber,
        var primaryInUse: Boolean = false,
    )

    override suspend fun open(): LiveSession {
        val (transcriber, isExtra) = native.run { pool ->
            if (!pool.primaryInUse) {
                pool.primaryInUse = true
                pool.primary to false
            } else {
                // Never share one stateful AudioTranscriber between concurrent speakers.
                pool.createExtra() to true
            }
        }
        return Session(transcriber, isExtra)
    }

    override suspend fun close() = native.close()

    private inner class Session(
        private val transcriber: AudioTranscriber,
        private val isExtra: Boolean,
    ) : LiveSession {
        private var closed = false
        private var nextId = 1L
        private var currentInterimId: Long? = null
        private var pending = FloatArray(STREAM_STEP_SAMPLES * 2)
        private var pendingSize = 0

        private fun appendPending(samples: FloatArray) {
            val needed = pendingSize + samples.size
            if (needed > pending.size) {
                pending = pending.copyOf(maxOf(needed, pending.size * 2))
            }
            samples.copyInto(pending, pendingSize)
            pendingSize = needed
        }

        private fun takePending(): FloatArray {
            val chunk = pending.copyOf(pendingSize)
            pendingSize = 0
            return chunk
        }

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

        override suspend fun accept(samples: FloatArray): List<Heard> = native.run {
            if (samples.isEmpty()) return@run emptyList()
            appendPending(samples)
            if (pendingSize < STREAM_STEP_SAMPLES) return@run emptyList()
            mapResult(transcriber.transcribe(takePending(), /* endOfStream = */ false))
        }

        override suspend fun finish(): List<Heard> = native.run {
            val out = mutableListOf<Heard>()
            if (pendingSize > 0) {
                out += mapResult(transcriber.transcribe(takePending(), /* endOfStream = */ false))
            }
            out += mapResult(transcriber.finishStream())
            out
        }

        override suspend fun close() {
            if (closed) return
            closed = true
            native.runToEnd { pool ->
                if (isExtra) {
                    runCatching { transcriber.close() }
                } else {
                    runCatching { transcriber.finishStream() }
                    pool.primaryInUse = false
                }
            }
        }
    }

    companion object {
        suspend fun load(context: Context, folder: File): MediaPipeParakeetModel {
            val app = context.applicationContext
            val modelFile = File(folder, PARAKEET_LITERTLM)
            val cacheDir = File(app.cacheDir, "mediapipe_asr_cache").apply { mkdirs() }
            fun buildTranscriber(): AudioTranscriber {
                // Parakeet INT8 is fastest on XNNPACK CPU (SDOT/I8MM, ~12x real-time)
                // with no OpenCL shader warmup stall; Kokoro and Gemma stay on Adreno GPU.
                val options = AudioTranscriberOptions.builder()
                    .setBaseOptions(
                        BaseOptions.builder()
                            .setModelAssetPath(modelFile.absolutePath)
                            .setDelegate(Delegate.CPU)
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
            return MediaPipeParakeetModel(
                OnOwnThread.load(
                    ModelKind.LiveTranscription,
                    modelThread("stt-litert"),
                    create = { Pool(buildTranscriber(), ::buildTranscriber) },
                    release = { it.primary.close() },
                ),
            )
        }
    }
}
