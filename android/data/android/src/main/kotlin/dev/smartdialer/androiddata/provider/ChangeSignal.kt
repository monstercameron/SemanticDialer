package dev.smartdialer.androiddata.provider

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update

/**
 * Counts the changes to one table. It starts watching when first needed and keeps watching, so
 * that something read at one [version] is still true while the number stays. Without permission it
 * cannot watch; it then tries again the next time.
 */
internal class ChangeSignal(
    private val gateway: ProviderGateway,
    private val table: Table,
    private val io: CoroutineDispatcher,
) : AutoCloseable {
    private val count = MutableStateFlow(0L)
    private var watcher: AutoCloseable? = null

    val version: Long get() = count.value

    /** Whether changes are being heard about. */
    @Synchronized
    fun watch(): Boolean {
        if (watcher == null) watcher = gateway.observe(table, ::changed)
        return watcher != null
    }

    fun changed() = count.update { it + 1 }

    /** The version now and after each change, skipping those a slow collector missed. */
    fun versions(): Flow<Long> = flow {
        watch()
        emitAll(count)
    }.flowOn(io).conflate()

    /** For when a permission was granted: starts watching and makes collectors read again. */
    fun refresh() {
        watch()
        changed()
    }

    @Synchronized
    override fun close() {
        watcher?.close()
        watcher = null
    }
}
