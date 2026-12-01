package dev.smartdialer.platform.audio.privileged

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Runs the blocking [block] on [dispatcher]. Cancelling a coroutine does not unblock a thread, so
 * [interrupt] is called to do that, on the cancelling thread. It must be quick and safe to repeat.
 */
internal suspend fun <T> interruptible(dispatcher: CoroutineDispatcher, interrupt: () -> Unit, block: () -> T): T =
    coroutineScope {
        val done = AtomicBoolean(false)
        // Waiting before the block starts, so that no cancellation is missed, and resumed in place,
        // so that busy threads cannot delay it.
        val guard = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                if (!done.get()) interrupt()
            }
        }
        try {
            withContext(dispatcher) { block().also { done.set(true) } }
        } finally {
            // A failure of the block itself is no reason to interrupt.
            if (isActive) done.set(true)
            guard.cancel()
        }
    }
