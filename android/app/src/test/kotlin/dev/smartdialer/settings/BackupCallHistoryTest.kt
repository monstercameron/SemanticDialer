package dev.smartdialer.settings

import dev.smartdialer.domain.export.HistoryKind
import dev.smartdialer.domain.export.HistoryPresentation
import dev.smartdialer.domain.export.HistoryRestore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private class MemoryLog(vararg rows: LogRow) : CallLogRows {
    val rows = rows.toMutableList()
    var readable = true

    /** How many more rows Android takes. */
    var room = Int.MAX_VALUE

    override fun read(): List<LogRow>? = rows.toList().takeIf { readable }

    override fun insert(rows: List<LogRow>): Int {
        val taken = rows.take(room)
        this.rows += taken
        return taken.size
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class BackupCallHistoryTest {
    // Incoming, outgoing, missed, rejected, blocked and answered elsewhere, as Android numbers them.
    private val rows = listOf(1, 2, 3, 5, 6, 7).mapIndexed { index, type ->
        LogRow("415555010$index", presentation = 1, type = type, date = 1_000L + index, seconds = index.toLong())
    } + LogRow("", presentation = 2, type = 3, date = 2_000, seconds = 0)

    private fun history(log: CallLogRows) = BackupCallHistory(log, UnconfinedTestDispatcher())

    @Test
    fun everyKindOfCallGoesToAnotherPhoneAndBackUnchanged() = runTest {
        val calls = history(MemoryLog(*rows.toTypedArray())).read()!!
        assertEquals(HistoryKind.entries + HistoryKind.Missed, calls.map { it.kind })
        assertEquals(HistoryPresentation.Restricted, calls.last().presentation)
        val new = MemoryLog()

        assertEquals(HistoryRestore(added = rows.size), history(new).add(calls))

        assertEquals(rows, new.rows)
        assertEquals(HistoryRestore(alreadyThere = rows.size), history(new).add(calls))
        assertEquals(rows, new.rows)
    }

    @Test
    fun aLogThatCannotBeReadIsNotAddedTo() = runTest {
        val calls = history(MemoryLog(rows[0], rows[1])).read()!!
        val closed = MemoryLog().apply { readable = false }

        assertNull(history(closed).read())
        assertEquals(HistoryRestore(failed = 2), history(closed).add(calls))
        assertEquals(emptyList<LogRow>(), closed.rows)
    }

    @Test
    fun callsAndroidRefusesAreCounted() = runTest {
        val calls = history(MemoryLog(*rows.toTypedArray())).read()!!
        val new = MemoryLog(rows[0]).apply { room = 2 }

        assertEquals(HistoryRestore(added = 2, alreadyThere = 1, failed = rows.size - 3), history(new).add(calls))
    }
}
