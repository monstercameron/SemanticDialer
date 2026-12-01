/*
 * Kokoro on the sherpa-onnx runtime, version 2, which holds no espeak-ng code. No data folder is
 * ever given to it: the archive's espeak-ng-data is under the GPL, and is neither shipped nor
 * imported.
 */
package dev.smartdialer.engine.speech.tts

import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import dev.smartdialer.domain.speech.AudioChunk
import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.model.ModelKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

/** The few things used of the native speech object. All of them block, and none is thread-safe. */
internal interface NativeTts {
    val sampleRate: Int

    /** Says [text] and returns all its sound. [callback] is given each piece first; 0 from it stops. */
    fun generate(text: String, speaker: Int, callback: (FloatArray) -> Int): FloatArray

    fun release()
}

/**
 * The native code looks for a method `invoke(float[])` returning an Integer on the object it is
 * given. A Kotlin lambda has none, and its pieces would be lost, so this is a class.
 */
internal class SamplesCallback(private val onSamples: (FloatArray) -> Boolean) : (FloatArray) -> Int {
    /** What [onSamples] threw. An exception must not pass into the native code. */
    var failure: Throwable? = null
        private set

    override fun invoke(samples: FloatArray): Int = try {
        if (onSamples(samples)) CONTINUE else STOP
    } catch (failed: Throwable) {
        failure = failed
        STOP
    }

    private companion object {
        const val STOP = 0
        const val CONTINUE = 1
    }
}

/** A loaded model, used and closed on one thread of its own. */
internal class SherpaKokoroEngine private constructor(
    private val tts: NativeTts,
    private val thread: ExecutorCoroutineDispatcher,
) : KokoroEngine {
    @Volatile
    private var closed = false

    override suspend fun synthesize(text: String, speaker: Int, onAudio: (AudioChunk) -> Boolean) {
        // A closed model's thread takes no more work.
        if (closed) throw failed()
        withContext(thread) {
            var delivered = false
            val callback = SamplesCallback { samples ->
                delivered = true
                // Copied, since the samples handed on may not change.
                samples.isEmpty() || onAudio(AudioChunk(samples.copyOf(), tts.sampleRate))
            }
            val all = try {
                tts.generate(text, speaker, callback)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failed: Exception) {
                throw failed(failed)
            } catch (failed: OutOfMemoryError) {
                throw failed(failed)
            }
            callback.failure?.let { throw failed(it) }
            if (!delivered) {
                // Should the pieces not arrive, the whole sound is still there.
                if (all.isEmpty()) throw failed()
                onAudio(AudioChunk(all, tts.sampleRate))
            }
        }
    }

    override suspend fun close() {
        if (closed) return
        withContext(NonCancellable) {
            withContext(thread) {
                if (!closed) {
                    closed = true
                    tts.release()
                }
            }
        }
        thread.close()
    }

    private fun failed(cause: Throwable? = null) = EngineException(EngineProblem.Failed, cause)

    companion object {
        /**
         * Loads the model in [directory], with the second dictionary written into [workDirectory].
         * [create] makes the native object.
         */
        suspend fun load(
            directory: File,
            workDirectory: File,
            create: (OfflineTtsConfig) -> NativeTts = ::sherpaTts,
        ): SherpaKokoroEngine {
            val thread = Executors.newSingleThreadExecutor { Thread(it, "kokoro") }.asCoroutineDispatcher()
            var engine: SherpaKokoroEngine? = null
            try {
                withContext(thread) {
                    // The native code ends the whole process over a file that is not there.
                    check(MODEL_FILES.all { File(directory, it).isFile }) { "A model file is missing." }
                    val config = kokoroConfig(directory, writeSupplement(directory, workDirectory))
                    val tts = create(config)
                    if (tts.sampleRate <= 0) {
                        tts.release()
                        error("The model gives no sample rate.")
                    }
                    engine = SherpaKokoroEngine(tts, thread)
                }
                return engine!!
            } catch (failed: Throwable) {
                // Cancelling after the model was made must still free it.
                engine?.close() ?: thread.close()
                if (failed is CancellationException) throw failed
                throw EngineException(EngineProblem.LoadFailed(ModelKind.Voice), failed)
            }
        }

        private fun writeSupplement(directory: File, workDirectory: File): File? {
            val lines = KokoroLexicon(File(directory, KOKORO_LEXICON)).supplement()
            if (lines.isEmpty()) return null
            workDirectory.mkdirs()
            val file = File(workDirectory, SUPPLEMENT)
            file.writeText(lines.joinToString("") { "$it\n" })
            return file
        }

        private const val SUPPLEMENT = "lexicon-supplement.txt"
        private val MODEL_FILES = listOf("model.onnx", "voices.bin", "tokens.txt", KOKORO_LEXICON)
    }
}

/** What the runtime is told: the imported files, and no data folder. */
internal fun kokoroConfig(directory: File, supplement: File?): OfflineTtsConfig {
    fun path(name: String) = File(directory, name).absolutePath
    val dictionaries = listOfNotNull(path(KOKORO_LEXICON), supplement?.absolutePath)
    return OfflineTtsConfig(
        model = OfflineTtsModelConfig(
            kokoro = OfflineTtsKokoroModelConfig(
                model = path("model.onnx"),
                voices = path("voices.bin"),
                tokens = path("tokens.txt"),
                dataDir = "",
                lexicon = dictionaries.joinToString(","),
            ),
            numThreads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4),
            debug = false,
            provider = "cpu",
        ),
    )
}

private fun sherpaTts(config: OfflineTtsConfig): NativeTts {
    val tts = OfflineTts(config = config)
    return object : NativeTts {
        override val sampleRate = tts.sampleRate()

        override fun generate(text: String, speaker: Int, callback: (FloatArray) -> Int): FloatArray =
            tts.generateWithCallback(text, sid = speaker, speed = 1f, callback = callback).samples

        override fun release() = tts.release()
    }
}
