/* After-call recognition with Parakeet and Silero voice activity detection, both through sherpa-onnx. */
package dev.smartdialer.engine.speech.stt

import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import dev.smartdialer.model.ModelKind
import kotlinx.coroutines.ensureActive
import java.io.File

private const val THREADS = 4

/** The number of samples Silero looks at, at once. */
private const val VAD_WINDOW = 512

/** How much sound is read from storage at once: a whole number of windows. */
private const val VAD_BLOCK = 32 * VAD_WINDOW

internal class ParakeetModel private constructor(private val native: OnOwnThread<Handles>) : RecordedModel {
    private class Handles(val recognizer: OfflineRecognizer, val vad: VadModelConfig)

    override suspend fun findSpeech(audio: SpeechAudio): List<Span> = native.run { handles ->
        val detector = Vad(assetManager = null, config = handles.vad)
        try {
            val speech = mutableListOf<Span>()
            fun drain() {
                while (!detector.empty()) {
                    val segment = detector.front()
                    speech += Span(segment.start, segment.start + segment.samples.size)
                    detector.pop()
                }
            }
            var position = 0L
            while (position < audio.length) {
                ensureActive()
                val block = audio.read(position, VAD_BLOCK)
                // One window at a time: the detector decides once for each call.
                for (start in block.indices step VAD_WINDOW) {
                    detector.acceptWaveform(block.copyOfRange(start, start + VAD_WINDOW))
                    drain()
                }
                position += VAD_BLOCK
            }
            detector.flush()
            drain()
            speech
        } finally {
            detector.release()
        }
    }

    override suspend fun recognize(samples: FloatArray): Recognized = native.run { handles ->
        val stream = handles.recognizer.createStream()
        try {
            stream.acceptWaveform(samples, SPEECH_RATE)
            handles.recognizer.decode(stream)
            val result = handles.recognizer.getResult(stream)
            Recognized(result.text, result.tokens.toList(), result.timestamps)
        } finally {
            stream.release()
        }
    }

    override suspend fun close() = native.close()

    companion object {
        /** Loads the model whose imported files are in [folder]. */
        suspend fun load(folder: File): ParakeetModel = ParakeetModel(
            OnOwnThread.load(
                ModelKind.Transcription,
                modelThread("stt-recorded"),
                create = { create(folder) },
                release = { it.recognizer.release() },
            ),
        )

        private fun create(folder: File): Handles {
            fun path(name: String) = File(folder, name).absolutePath
            val vad = VadModelConfig(
                sileroVadModelConfig = SileroVadModelConfig(
                    model = path("silero_vad.onnx"),
                    threshold = 0.5f,
                    minSilenceDuration = 0.3f,
                    minSpeechDuration = 0.25f,
                    windowSize = VAD_WINDOW,
                    // Above this the detector looks harder for a place to cut.
                    maxSpeechDuration = 18f,
                ),
                sampleRate = SPEECH_RATE,
                numThreads = 1,
            )
            // Fails now, not halfway through a call, if the detector's file cannot be read.
            Vad(assetManager = null, config = vad).release()
            val config = OfflineRecognizerConfig(
                featConfig = FeatureConfig(sampleRate = SPEECH_RATE, featureDim = 80),
                modelConfig = OfflineModelConfig(
                    transducer = OfflineTransducerModelConfig(
                        encoder = path("encoder.int8.onnx"),
                        decoder = path("decoder.int8.onnx"),
                        joiner = path("joiner.int8.onnx"),
                    ),
                    tokens = path("tokens.txt"),
                    modelType = "nemo_transducer",
                    numThreads = THREADS,
                ),
                decodingMethod = "greedy_search",
            )
            return Handles(OfflineRecognizer(assetManager = null, config = config), vad)
        }
    }
}
