/*
 * Gemma 4 E2B through LiteRT-LM (inference.md sections 2.3 and 7). The runtime's types stay in this
 * file. Each loaded model has one thread of its own, on which it is loaded, asked and closed.
 */
package dev.smartdialer.engine.summary

import android.app.ActivityManager
import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.LogSeverity
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.domain.speech.LabelRefiner
import dev.smartdialer.domain.speech.ModelCoordinator
import dev.smartdialer.domain.speech.ModelSlot
import dev.smartdialer.model.ModelKind
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.Executors

/** The model file's name in its folder, as in the app's model catalog. */
const val GEMMA_FILE = "gemma-4-E2B-it.litertlm"

/** With less free memory than this, loading is not tried. An estimate, to be measured on the phones. */
private const val MIN_FREE_BYTES = 1L shl 30
private const val CPU_THREADS = 4

/** How long a cancelled answer is given to stop before its conversation is closed regardless. */
private const val STOP_MILLIS = 30_000L

/**
 * The app's summarizer. [modelDirectory] gives the folder of the imported summary model, or null
 * when there is none; the app passes `InstalledModels.directory(ModelKind.Summary)`. The model runs
 * on the CPU unless [useGpu] says otherwise when it is loaded; if the GPU cannot load it, the CPU
 * does. Make one for the app, since the model is shared through its slot.
 */
fun gemmaSummarizer(
    context: Context,
    coordinator: ModelCoordinator,
    modelDirectory: () -> File?,
    useGpu: () -> Boolean = { true },
    limits: SummaryLimits = SummaryLimits(),
): TranscriptSummarizer {
    val app = context.applicationContext
    fun file() = modelDirectory()?.resolve(GEMMA_FILE)?.takeIf { it.isFile }
    return TranscriptSummarizer(
        coordinator = coordinator,
        slot = ModelSlot<TextModel>(ModelKind.Summary) {
            val model = file() ?: throw EngineException(EngineProblem.ModelMissing(ModelKind.Summary))
            loadGemma(app, model, useGpu(), limits.contextTokens)
        },
        isInstalled = { file() != null },
        limits = limits,
    )
}

/**
 * The app's translator for live calls, with the same model and the same [modelDirectory] as
 * [gemmaSummarizer]. It has a slot of its own that serves calls, so [coordinator] loads it during
 * one, and never beside a summary. Make one for the app.
 */
fun gemmaTranslator(
    context: Context,
    coordinator: ModelCoordinator,
    modelDirectory: () -> File?,
    useGpu: () -> Boolean = { true },
): TextTranslator {
    val app = context.applicationContext
    fun file() = modelDirectory()?.resolve(GEMMA_FILE)?.takeIf { it.isFile }
    return TextTranslator(
        coordinator = coordinator,
        slot = ModelSlot<TextModel>(ModelKind.Summary, servesCall = true) {
            val model = file() ?: throw EngineException(EngineProblem.ModelMissing(ModelKind.Summary))
            loadGemma(app, model, useGpu(), TRANSLATION_CONTEXT_TOKENS)
        },
        isInstalled = { file() != null },
    )
}

/**
 * The app's System-2 triage label refiner, reusing the imported Gemma summary model through
 * [coordinator] whenever System-1 (Jev-Style-2B) is uncertain.
 */
fun gemmaLabelRefiner(
    context: Context,
    coordinator: ModelCoordinator,
    modelDirectory: () -> File?,
    useGpu: () -> Boolean = { true },
): LabelRefiner {
    val app = context.applicationContext
    fun file() = modelDirectory()?.resolve(GEMMA_FILE)?.takeIf { it.isFile }
    return TextLabelRefiner(
        coordinator = coordinator,
        slot = ModelSlot<TextModel>(ModelKind.Summary) {
            val model = file() ?: throw EngineException(EngineProblem.ModelMissing(ModelKind.Summary))
            loadGemma(app, model, useGpu(), REFINEMENT_CONTEXT_TOKENS)
        },
        isInstalled = { file() != null },
    )
}

private suspend fun loadGemma(context: Context, model: File, useGpu: Boolean, contextTokens: Int): GemmaModel {
    val memory = ActivityManager.MemoryInfo()
    context.getSystemService(ActivityManager::class.java).getMemoryInfo(memory)
    if (memory.lowMemory || memory.availMem < MIN_FREE_BYTES) {
        throw loadFailed(NotEnoughMemory("Only ${memory.availMem} bytes of memory are free."))
    }
    val cache = File(context.cacheDir, "litertlm").apply { mkdirs() }
    val thread = Executors.newSingleThreadExecutor { Thread(it, "summary-model") }.asCoroutineDispatcher()
    var loaded: Engine? = null
    var handedOver = false
    try {
        // Starting cannot be interrupted, so a cancellation takes effect afterwards and the
        // engine is then closed below.
        withContext(thread) {
            // The runtime's more detailed logs could hold words of the call.
            Engine.setNativeMinLogSeverity(LogSeverity.ERROR)
            fun start(backend: Backend): Engine {
                val engine = Engine(
                    EngineConfig(
                        modelPath = model.absolutePath,
                        backend = backend,
                        maxNumTokens = contextTokens,
                        cacheDir = cache.absolutePath,
                    ),
                )
                engine.initialize()
                return engine
            }
            val cpu = { start(Backend.CPU(CPU_THREADS)) }
            loaded = if (useGpu) {
                try {
                    start(Backend.GPU())
                } catch (_: Exception) {
                    cpu()
                } catch (_: UnsatisfiedLinkError) {
                    cpu()
                }
            } else {
                cpu()
            }
        }
        currentCoroutineContext().ensureActive()
        return GemmaModel(loaded!!, thread).also { handedOver = true }
    } catch (failed: Exception) {
        currentCoroutineContext().ensureActive()
        throw loadFailed(asMemoryProblem(failed))
    } catch (full: OutOfMemoryError) {
        throw loadFailed(NotEnoughMemory("Out of memory while loading the model.", full))
    } catch (missing: UnsatisfiedLinkError) {
        throw loadFailed(missing)
    } finally {
        if (!handedOver) {
            withContext(NonCancellable) { loaded?.let { engine -> withContext(thread) { engine.close() } } }
            thread.close()
        }
    }
}

private fun loadFailed(cause: Throwable) = EngineException(EngineProblem.LoadFailed(ModelKind.Summary), cause)

private class GemmaModel(private val engine: Engine, private val thread: ExecutorCoroutineDispatcher) : TextModel {
    private var closed = false

    override suspend fun generate(
        instructions: String,
        message: String,
        maxOutputTokens: Int,
        onText: (Int) -> Unit,
    ): String = withContext(thread) {
        check(!closed) { "The model is closed." }
        val conversation = engine.createConversation(
            ConversationConfig(
                systemInstruction = Contents.of(instructions),
                // Always the likeliest word: notes should not vary or improvise.
                samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 1.0),
                maxOutputToken = maxOutputTokens,
                thinkingConfig = ThinkingConfig(enableThinking = false),
            ),
        )
        try {
            answer(conversation, message, onText)
        } finally {
            conversation.close()
        }
    }

    private suspend fun answer(conversation: Conversation, message: String, onText: (Int) -> Unit): String {
        val text = StringBuilder()
        val finished = CompletableDeferred<Unit>()
        conversation.sendMessageAsync(
            message,
            object : MessageCallback {
                override fun onMessage(message: Message) {
                    val length = synchronized(text) { text.append(message.toString()).length }
                    onText(length)
                }

                override fun onDone() {
                    finished.complete(Unit)
                }

                override fun onError(throwable: Throwable) {
                    finished.completeExceptionally(throwable)
                }
            },
        )
        try {
            finished.await()
        } finally {
            // The runtime may not be closed under a running answer: stop it and wait.
            if (!finished.isCompleted) {
                withContext(NonCancellable) {
                    conversation.cancelProcess()
                    withTimeoutOrNull(STOP_MILLIS) { runCatching { finished.await() } }
                }
            }
        }
        return synchronized(text) { text.toString() }
    }

    override suspend fun close() = withContext(NonCancellable) {
        if (!closed) {
            withContext(thread) {
                closed = true
                engine.close()
            }
            thread.close()
        }
    }
}
