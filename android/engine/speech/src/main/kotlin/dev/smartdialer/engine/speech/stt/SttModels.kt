/*
 * The two speech models as the engine sees them, and what loading either takes. The runtimes behind
 * them are in MoonshineModel.kt and ParakeetModel.kt.
 */
package dev.smartdialer.engine.speech.stt

import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.domain.speech.LoadedModel
import dev.smartdialer.engine.speech.models.InstalledModels
import dev.smartdialer.engine.speech.models.ModelCatalog
import dev.smartdialer.model.ModelKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Why a speech model could not do its work: the cause of an [EngineException], whose problem is
 * [EngineProblem.LoadFailed] or, for memory that ran out while working, [EngineProblem.Failed]. A
 * model that was never imported is [EngineProblem.ModelMissing].
 */
sealed class SttFailure(message: String, cause: Throwable?) : Exception(message, cause) {
    /** The model's files are incomplete, or the runtime cannot read them. Importing again may help. */
    class CorruptModel(cause: Throwable? = null) : SttFailure("The speech model is damaged.", cause)

    /** The phone has too little free memory. */
    class OutOfMemory(cause: Throwable? = null) : SttFailure("Not enough memory for speech recognition.", cause)
}

/** The live recognizer. */
internal interface LiveModel : LoadedModel {
    /** Starts one stream of sound. Not cancellable, so that no stream is lost. */
    suspend fun open(): LiveSession
}

/** One stream of 16 kHz sound. */
internal interface LiveSession {
    /** Takes in [samples], and reports the lines that changed if it worked on them. */
    suspend fun accept(samples: FloatArray): List<Heard>

    /** Works through what is left. */
    suspend fun finish(): List<Heard>

    /** Frees the stream, even when cancelled. */
    suspend fun close()
}

/**
 * The recognizer that takes whole pieces of sound, with its voice activity detector. It writes down
 * recordings, and live speech in the languages the live recognizer does not know.
 */
internal interface RecordedModel : LoadedModel {
    /** Where somebody speaks. */
    suspend fun findSpeech(audio: SpeechAudio): List<Span>

    /** Starts cutting one live stream of sound into speech. Not cancellable, so that none is lost. */
    suspend fun openCutter(): LiveCutter

    /** The words in a piece of 16 kHz sound. It cannot be stopped halfway. */
    suspend fun recognize(samples: FloatArray): Recognized
}

/** The folder of the imported model of [kind], or an [EngineException] saying why there is none. */
internal fun modelFolder(installed: InstalledModels, kind: ModelKind, catalog: ModelCatalog): File {
    installed.directory(kind)?.let { return it }
    val model = catalog.forKind(kind)
    // A folder that is there but does not pass was damaged after its import.
    if (model != null && installed.folder(model).exists()) {
        throw EngineException(EngineProblem.LoadFailed(kind), SttFailure.CorruptModel())
    }
    throw EngineException(EngineProblem.ModelMissing(kind))
}

/** Gives up before loading when [available] memory is less than the model's [needed] bytes. */
internal fun requireMemory(kind: ModelKind, needed: Long, available: Long) {
    if (available < needed) throw EngineException(EngineProblem.LoadFailed(kind), SttFailure.OutOfMemory())
}

/** A thread for one loaded model. */
internal fun modelThread(name: String): ExecutorCoroutineDispatcher =
    Executors.newSingleThreadExecutor { Thread(it, name) }.asCoroutineDispatcher()

/**
 * A native object that is made, used and freed on its own thread, as the runtimes want it. The
 * thread ends with it.
 */
internal class OnOwnThread<T : Any> private constructor(
    private val handle: T,
    private val thread: ExecutorCoroutineDispatcher,
    private val release: (T) -> Unit,
) {
    private val closed = AtomicBoolean()

    suspend fun <R> run(work: suspend CoroutineScope.(T) -> R): R = withContext(thread) {
        check(!closed.get()) { "The model is closed." }
        work(handle)
    }

    /** Like [run], but finishes even if the caller is cancelled: for freeing and for taking. */
    suspend fun <R> runToEnd(work: (T) -> R): R = withContext(NonCancellable + thread) {
        check(!closed.get()) { "The model is closed." }
        work(handle)
    }

    /** Safe to call twice. */
    suspend fun close() {
        if (!closed.compareAndSet(false, true)) return
        try {
            withContext(NonCancellable + thread) { release(handle) }
        } finally {
            thread.close()
        }
    }

    companion object {
        /**
         * Makes the object on [thread]. A failure becomes an [EngineException] for [kind]. When the
         * caller is cancelled meanwhile, the object is freed again.
         */
        suspend fun <T : Any> load(
            kind: ModelKind,
            thread: ExecutorCoroutineDispatcher,
            create: () -> T,
            release: (T) -> Unit,
        ): OnOwnThread<T> {
            var made: T? = null
            var loaded = false
            try {
                withContext(thread) { made = create() }
                loaded = true
                return OnOwnThread(checkNotNull(made), thread, release)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (problem: EngineException) {
                throw problem
            } catch (out: OutOfMemoryError) {
                throw EngineException(EngineProblem.LoadFailed(kind), SttFailure.OutOfMemory(out))
            } catch (missing: LinkageError) {
                // The runtime itself did not load; the model is not to blame.
                throw EngineException(EngineProblem.LoadFailed(kind), missing)
            } catch (failed: Exception) {
                throw EngineException(EngineProblem.LoadFailed(kind), SttFailure.CorruptModel(failed))
            } finally {
                if (!loaded) {
                    try {
                        withContext(NonCancellable + thread) { made?.let(release) }
                    } finally {
                        thread.close()
                    }
                }
            }
        }
    }
}

/** Reports whatever goes wrong in [work] as an [EngineException]. Cancelling passes through. */
internal inline fun <T> engineWork(work: () -> T): T = try {
    work()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (problem: EngineException) {
    throw problem
} catch (unreadable: IOException) {
    throw EngineException(EngineProblem.UnreadableAudio, unreadable)
} catch (out: OutOfMemoryError) {
    throw EngineException(EngineProblem.Failed, SttFailure.OutOfMemory(out))
} catch (failed: Exception) {
    throw EngineException(EngineProblem.Failed, failed)
}
