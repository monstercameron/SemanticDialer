package dev.smartdialer.storage.db

import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.domain.platform.IdSource
import dev.smartdialer.model.FileRef
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** Removes a file this app stored, such as a recording. True when it is gone. */
fun interface MediaFiles {
    fun delete(file: FileRef): Boolean
}

/** Remembers which tables were written, so that only the flows reading them run again. */
private class TrackedDatabase(private val inner: Database) : Database by inner {
    val written: MutableSet<String> = ConcurrentHashMap.newKeySet()

    override fun insert(table: String, values: Map<String, Any?>): Long =
        inner.insert(table, values).also { written.add(table) }

    override fun update(table: String, values: Map<String, Any?>, where: Map<String, Any?>): Int =
        inner.update(table, values, where).also { written.add(table) }

    override fun delete(table: String, where: Map<String, Any?>): Int =
        inner.delete(table, where).also { written.add(table) }
}

/**
 * What every repository shares: the database, the data key and the order of writes. Writes happen
 * one at a time, each in one transaction, so a change built on a read cannot lose another.
 */
internal class Core(
    database: Database,
    val cipher: ColumnCipher,
    val problems: Problems,
    val dispatchers: AppDispatchers,
    val ids: IdSource,
    private val media: MediaFiles,
) {
    private val tracked = TrackedDatabase(database)
    val db: Database get() = tracked

    private val writing = Mutex()
    private val versions = MutableStateFlow<Map<String, Long>>(emptyMap())
    private val listeners = mutableListOf<(Set<String>) -> Unit>()

    private val files = Table(this, Tables.FILE_DELETE, fileLayout, { cipher.hash("file", it.value) })

    /** Runs [listener] after each write with the tables it changed, off the main thread. */
    fun afterWrites(listener: (Set<String>) -> Unit) {
        listeners.add(listener)
    }

    /** Reads off the main thread, all from one moment. */
    suspend fun <T> read(block: () -> T): T = withContext(dispatchers.io) { db.transaction(block) }

    /** Like [read], but also waits for any write in progress and holds off the next. */
    suspend fun <T> readBetweenWrites(block: () -> T): T = writing.withLock { read(block) }

    /** [block]'s result now, and again after a change to one of [tables] makes it differ. */
    fun <T> watch(vararg tables: String, block: () -> T): Flow<T> = versions
        .map { now -> tables.map { now[it] ?: 0L } }
        .distinctUntilChanged()
        .conflate()
        .map { db.transaction(block) }
        .distinctUntilChanged()
        .flowOn(dispatchers.io)

    /**
     * Saves what [block] does, all or nothing. Once begun it runs to the end even if the caller is
     * cancelled, so that what is shown never falls behind what is saved.
     */
    suspend fun <T> write(block: () -> T): T = writing.withLock {
        withContext(NonCancellable + dispatchers.io) {
            tracked.written.clear()
            val result = db.transaction(block)
            tellOfWrite()
            result
        }
    }

    /**
     * [write] for what a permission allows. [check], which throws once the permission is gone, is
     * asked after the write is saved: a withdrawal that came between the last look inside [block]
     * and the commit is caught there. Then what [block] returned beside its result takes the write
     * back, before any other write and before anyone is told, and the failure is thrown on.
     */
    suspend fun <T> writeThenCheck(check: () -> Unit, block: () -> Pair<T, () -> Unit>): T = writing.withLock {
        withContext(NonCancellable + dispatchers.io) {
            tracked.written.clear()
            val (result, undo) = db.transaction(block)
            var kept = false
            try {
                check()
                kept = true
            } finally {
                try {
                    if (!kept) db.transaction(undo)
                } finally {
                    tellOfWrite()
                }
            }
            result
        }
    }

    private fun tellOfWrite() {
        val changed = tracked.written.toSet()
        listeners.forEach { it(changed) }
        versions.update { now -> now + changed.map { it to (now[it] ?: 0L) + 1 } }
    }

    /**
     * Files marked for removal that an import is still filling. [removeFiles] leaves them; after
     * the app is stopped nothing holds them, so they are removed when the database is next opened.
     */
    val heldFiles: MutableSet<FileRef> = ConcurrentHashMap.newKeySet()

    /** Inside a write: marks a file to be removed once the write is saved. */
    fun deleteLater(file: FileRef) {
        files.put(file)
    }

    /** Inside a write: takes the removal mark off a file that now has an owner. */
    fun keepFile(file: FileRef) {
        files.erase(mapOf("item" to cipher.hash("file", file.value)))
    }

    /**
     * Removes the files marked for removal. One that cannot be removed now stays marked and is
     * tried again, also the next time the database is opened.
     */
    suspend fun removeFiles() {
        withContext(NonCancellable + dispatchers.io) {
            // Looked at inside the transaction, so that a file cannot be given an owner and let go in between.
            val waiting = db.transaction { files.list().filterNot { it in heldFiles } }
            val gone = waiting.filter { file -> runCatching { media.delete(file) }.getOrDefault(false) }
            if (gone.isNotEmpty()) {
                write { gone.forEach { files.erase(mapOf("item" to cipher.hash("file", it.value))) } }
            }
        }
    }
}
