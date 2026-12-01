// Carrying Android's call history through an export or import a batch at a time, so that no copy of
// a whole history is ever in memory. While an import waits for the user's choice, its calls are in a
// file of their own, which is removed with the import's other new files.

package dev.smartdialer.storage.export

import dev.smartdialer.domain.export.CallHistoryStore
import dev.smartdialer.domain.export.ExportMedia
import dev.smartdialer.domain.export.HISTORY_BATCH
import dev.smartdialer.domain.export.HistoryCall
import dev.smartdialer.domain.export.HistoryLine
import dev.smartdialer.domain.export.HistoryRestore
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.storage.db.Codec
import kotlinx.coroutines.CancellationException
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.OutputStream

/**
 * Drops entries of a history read newest first that are the same call as an earlier one: the same
 * start, to the millisecond, and number. Only the numbers of the latest start are held.
 */
internal class RepeatedCalls {
    private var start: Long? = null
    private val numbers = HashSet<PhoneNumber>()

    fun isNew(call: HistoryCall): Boolean {
        val at = call.startedAt.toEpochMilli()
        if (at != start) {
            start = at
            numbers.clear()
        }
        return numbers.add(PhoneNumber(call.number).normalized())
    }
}

/** The calls of an import, written to [file] as they are read. Close it before [restore]. */
internal class CallsPutAside(private val file: FileRef, output: OutputStream) : Closeable {
    private val out = DataOutputStream(output.buffered())
    private val lines = HashSet<HistoryLine>()
    private var closed = false

    var count = 0
        private set

    fun add(call: HistoryCall) {
        val bytes = Codec.write(historyLayout.write(call))
        out.writeInt(bytes.size)
        out.write(bytes)
        call.line?.let(lines::add)
        count++
    }

    override fun close() {
        if (!closed) {
            closed = true
            out.close()
        }
    }

    /** Adds the calls to [history], a batch at a time. Those that cannot be are counted as failed. */
    suspend fun restore(media: ExportMedia, history: CallHistoryStore): HistoryRestore {
        var result = HistoryRestore()
        var taken = 0

        suspend fun give(batch: List<HistoryCall>) {
            result += quietly { history.add(batch, lines) } ?: HistoryRestore(failed = batch.size)
            taken += batch.size
        }

        quietly {
            checkNotNull(media.read(file)) { "The calls put aside are gone." }.use { stream ->
                val input = DataInputStream(stream.buffered())
                val batch = ArrayList<HistoryCall>(minOf(count, HISTORY_BATCH))
                repeat(count) {
                    val bytes = ByteArray(input.readInt()).also(input::readFully)
                    batch.add(historyLayout.read(Codec.read(bytes)))
                    if (batch.size == HISTORY_BATCH) {
                        give(batch.toList())
                        batch.clear()
                    }
                }
                if (batch.isNotEmpty()) give(batch.toList())
            }
        }
        return result + HistoryRestore(failed = count - taken)
    }

    /** What [block] answers, or null when it fails in any way. */
    private suspend fun <T> quietly(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}
