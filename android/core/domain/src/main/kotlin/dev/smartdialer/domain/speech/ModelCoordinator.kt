package dev.smartdialer.domain.speech

import dev.smartdialer.model.ModelKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** A model held in memory. */
interface LoadedModel {
    /** Frees the memory. Safe to call twice. */
    suspend fun close()
}

/**
 * One loadable model: its [kind] and how to [load] it. Keep one slot object for each model, since
 * users of the same slot share the loaded model. A slot that [servesCall] is for a user who is
 * waiting during a call, even where its kind is otherwise after-call work, as the language model is
 * for live translation.
 *
 * [load] throws [EngineException] when it cannot, and frees whatever it took if it is cancelled.
 */
class ModelSlot<M : LoadedModel>(val kind: ModelKind, val servesCall: Boolean, val load: suspend () -> M) {
    constructor(kind: ModelKind, load: suspend () -> M) : this(kind, false, load)
}

/**
 * Whether models of this kind are large ones for work after calls. The others serve a call or a
 * user who is waiting.
 */
val ModelKind.isAfterCallWork: Boolean
    get() = when (this) {
        ModelKind.Transcription, ModelKind.Summary, ModelKind.Decision -> true
        ModelKind.LiveTranscription, ModelKind.Voice -> false
    }

/**
 * The only caller of load and close. It keeps these rules:
 *
 * - At most one after-call model (see [isAfterCallWork]) is loaded at a time. Others wait.
 * - No after-call model is loaded during a call, or beside a live transcription or voice model.
 *   When a call starts or such a model is wanted, running after-call work is cancelled, its model
 *   closed, and it fails with [EngineProblem.Interrupted]. Asking again waits for a quiet moment.
 * - Live and voice models, and those of slots that [serve a call][ModelSlot.servesCall], may be
 *   loaded together. Each is shared by its users and closed when the last one is done. Loading one
 *   does not hold up the others.
 * - Every loaded model is closed, however its work ends.
 */
class ModelCoordinator(private val callActive: StateFlow<Boolean>) {
    private val liveUsers = MutableStateFlow(0)
    private val afterCallTurn = Mutex()
    private val liveLocks = ConcurrentHashMap<ModelSlot<*>, Mutex>()
    private val live = ConcurrentHashMap<ModelSlot<*>, Held>()
    private val loadedSlots = ConcurrentHashMap.newKeySet<ModelSlot<*>>()
    private val loadedKinds = MutableStateFlow<Set<ModelKind>>(emptySet())

    /** The kinds of model in memory now. A model of these kinds should not be deleted. */
    val loaded: StateFlow<Set<ModelKind>> = loadedKinds.asStateFlow()

    /**
     * Runs [work] with the model of [slot], loading it first if need be. It suspends while the
     * rules above make it wait. [work] must not keep the model after returning, and must not ask
     * this coordinator for an after-call model while it holds any model.
     */
    suspend fun <M : LoadedModel, T> use(slot: ModelSlot<M>, work: suspend (M) -> T): T =
        if (slot.kind.isAfterCallWork && !slot.servesCall) useAlone(slot, work) else useShared(slot, work)

    private suspend fun <M : LoadedModel, T> useAlone(slot: ModelSlot<M>, work: suspend (M) -> T): T {
        val needed = combine(callActive, liveUsers) { call, users -> call || users > 0 }
        while (true) {
            needed.first { !it }
            afterCallTurn.lock()
            // Something may have started while this waited for its turn.
            if (!callActive.value && liveUsers.value == 0) break
            afterCallTurn.unlock()
        }
        try {
            return coroutineScope {
                var interrupted = false
                val running = async {
                    val model = slot.load()
                    try {
                        markLoaded(slot)
                        work(model)
                    } finally {
                        close(slot, model)
                    }
                }
                val watching = launch(start = CoroutineStart.UNDISPATCHED) {
                    needed.first { it }
                    interrupted = true
                    running.cancel()
                }
                try {
                    running.await()
                } catch (cancelled: CancellationException) {
                    // The caller's own cancellation comes first.
                    ensureActive()
                    if (interrupted) throw EngineException(EngineProblem.Interrupted)
                    throw cancelled
                } finally {
                    watching.cancel()
                }
            }
        } finally {
            afterCallTurn.unlock()
        }
    }

    private suspend fun <M : LoadedModel, T> useShared(slot: ModelSlot<M>, work: suspend (M) -> T): T {
        liveUsers.update { it + 1 }
        try {
            // Wait until an after-call model has been closed.
            afterCallTurn.withLock { }
            val model = acquire(slot)
            try {
                return work(model)
            } finally {
                release(slot)
            }
        } finally {
            liveUsers.update { it - 1 }
        }
    }

    private fun lockOf(slot: ModelSlot<*>): Mutex = liveLocks.computeIfAbsent(slot) { Mutex() }

    private suspend fun <M : LoadedModel> acquire(slot: ModelSlot<M>): M = lockOf(slot).withLock {
        val held = live[slot] ?: Held(slot.load()).also {
            live[slot] = it
            markLoaded(slot)
        }
        held.users++
        // Only this slot's loader puts a model under it.
        @Suppress("UNCHECKED_CAST")
        (held.model as M)
    }

    private suspend fun release(slot: ModelSlot<*>) = withContext(NonCancellable) {
        lockOf(slot).withLock {
            val held = live.getValue(slot)
            if (--held.users == 0) {
                live.remove(slot)
                close(slot, held.model)
            }
        }
    }

    private suspend fun close(slot: ModelSlot<*>, model: LoadedModel) = withContext(NonCancellable) {
        try {
            model.close()
        } finally {
            loadedSlots.remove(slot)
            publishLoaded()
        }
    }

    private fun markLoaded(slot: ModelSlot<*>) {
        loadedSlots.add(slot)
        publishLoaded()
    }

    private fun publishLoaded() {
        loadedKinds.update { loadedSlots.map { it.kind }.toSet() }
    }

    private class Held(val model: LoadedModel) {
        var users = 0
    }
}
