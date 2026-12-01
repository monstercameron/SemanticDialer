package dev.smartdialer.platform.telecom

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration

fun interface Cancellable {
    fun cancel()
}

/** Runs a task later. Passed in so that tests control the time. */
fun interface Scheduler {
    fun schedule(delay: Duration, task: () -> Unit): Cancellable
}

/** A few small values that survive the process. Neither call may block for long. */
interface KeyValueStore {
    fun read(key: String): String?

    fun write(key: String, value: String)
}

/**
 * The result of [block], or null when it took longer than [limit]. It runs in [scope], so the limit
 * holds even for a block stuck in a call that cannot be cancelled. What [block] throws is thrown
 * here. [scope] needs a supervisor job.
 */
internal suspend fun <T : Any> within(scope: CoroutineScope, limit: Duration, block: suspend () -> T): T? {
    val work = scope.async { block() }
    return try {
        withTimeoutOrNull(limit.toMillis()) { work.await() }
    } finally {
        work.cancel()
    }
}
