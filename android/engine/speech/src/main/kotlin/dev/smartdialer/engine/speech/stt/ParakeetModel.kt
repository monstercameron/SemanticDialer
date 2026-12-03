/*
 * Recognition with Parakeet and Silero voice activity detection, both through sherpa-onnx: of
 * recordings, and of live speech a stretch at a time. Parakeet tells the language by itself.
 */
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

/** How much sound is read from storage at once: a whole number of windows. */
private const val VAD_BLOCK = 32 * VAD_WINDOW

/** Above these lengths of speech the detector looks harder for a place to cut, in seconds. */
private const val LONG_RECORDED_SPEECH = 18f
private const val LONG_LIVE_SPEECH = 8f

private class SileroDetector(private val vad: Vad) : SpeechDetector {
    override val speaking: Boolean get() = vad.isSpeechDetected()

    override fun accept(window: FloatArray) = vad.acceptWaveform(window)

    override fun ended(): List<SpeechSegment> = buildList {
        while (!vad.empty()) {
            val segment = vad.front()
            add(SpeechSegment(segment.start, segment.samples))
            vad.pop()
        }
    }

    override fun flush() = vad.flush()

    override fun reset() = vad.reset()

    override fun release() = vad.release()
}

internal class ParakeetModel private constructor(private val native: OnOwnThread<Handles>) : RecordedModel {
    private class Handles(val recognizer: OfflineRecognizer, val vad: VadModelConfig, val liveVad: VadModelConfig)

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

    override suspend fun openCutter(): LiveCutter {
        val cutter = native.runToEnd { SegmentCutter(SileroDetector(Vad(assetManager = null, config = it.liveVad))) }
        return object : LiveCutter {
            override suspend fun accept(samples: FloatArray) = native.run { cutter.accept(samples) }

            override suspend fun finish() = native.run { cutter.finish() }

            override suspend fun close() = native.runToEnd { cutter.release() }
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
            fun detector(
                longSpeech: Float,
                threshold: Float = 0.5f,
                minSilenceDuration: Float = 0.3f,
            ) = VadModelConfig(
                sileroVadModelConfig = SileroVadModelConfig(
                    model = path("silero_vad.onnx"),
                    threshold = threshold,
                    minSilenceDuration = minSilenceDuration,
                    minSpeechDuration = 0.25f,
                    windowSize = VAD_WINDOW,
                    maxSpeechDuration = longSpeech,
                ),
                sampleRate = SPEECH_RATE,
                numThreads = 1,
            )
            // After-call pass is non-realtime: use a gentler threshold and longer silence gap
            // so soft-spoken words and natural pauses aren't chopped.
            val vad = detector(LONG_RECORDED_SPEECH, threshold = 0.35f, minSilenceDuration = 0.5f)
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
            return Handles(OfflineRecognizer(assetManager = null, config = config), vad, detector(LONG_LIVE_SPEECH))
        }
    }
}
