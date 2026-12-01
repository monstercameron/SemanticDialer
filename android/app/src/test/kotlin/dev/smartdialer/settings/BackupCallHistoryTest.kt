package dev.smartdialer.settings

import dev.smartdialer.domain.export.HISTORY_BATCH
import dev.smartdialer.domain.export.HistoryCall
import dev.smartdialer.domain.export.HistoryKind
import dev.smartdialer.domain.export.HistoryLine
import dev.smartdialer.domain.export.HistoryPresentation
import dev.smartdialer.domain.export.HistoryRestore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class MemoryLog(vararg rows: LogRow) : CallLogRows {
    val rows = mutableListOf<LogRow>()
    var readable = true

    /** How many more rows Android takes. */
    var room = Int.MAX_VALUE

    /** The size of each page given, the times asked about together and the rows added together. */
    val pages = mutableListOf<Int>()
    val asked = mutableListOf<Int>()
    val added = mutableListOf<Int>()
    private val byDate = HashMap<Long, MutableList<LogRow>>()

    init {
        rows.forEach(::keep)
    }

    private fun keep(row: LogRow) {
        val kept = row.copy(id = rows.size + 1L)
        rows.add(kept)
        byDate.getOrPut(kept.date) { mutableListOf() }.add(kept)
    }

    /** The rows without Android's numbers for them. */
    fun content() = rows.map { it.copy(id = 0) }.sortedBy { it.date }

    private val ordered by lazy {
        this.rows.sortedWith(compareByDescending<LogRow> { it.date }.thenByDescending { it.id })
    }

    override fun page(after: LogRow?, limit: Int): List<LogRow>? {
        if (!readable) return null
        // Row ids start at 1, so the place after a row is found by it.
        val from = if (after == null) 0 else ordered.indexOfFirst { it.id == after.id } + 1
        return ordered.subList(from, minOf(from + limit, ordered.size)).toList().also { pages.add(it.size) }
    }

    override fun at(times: List<Long>): List<LogRow>? {
        if (!readable) return null
        asked.add(times.size)
        return times.flatMap { byDate[it].orEmpty() }
    }

    override fun insert(rows: List<LogRow>): Int {
        added.add(rows.size)
        val taken = rows.take(room)
        room -= taken.size
        taken.forEach(::keep)
        return taken.size
    }
}

private const val SERVICE = "com.android.phone/TelephonyConnectionService"

@OptIn(ExperimentalCoroutinesApi::class)
class BackupCallHistoryTest {
    // Incoming, outgoing, missed, rejected, blocked and answered elsewhere, as Android numbers them.
    private val rows = listOf(1, 2, 3, 5, 6, 7).mapIndexed { index, type ->
        LogRow("415555010$index", presentation = 1, type = type, date = 1_000L + index, seconds = index.toLong())
    } + LogRow("", presentation = 2, type = 3, date = 2_000, seconds = 0)

    private fun history(log: CallLogRows, vararg accounts: HistoryLine) =
        BackupCallHistory(log, { accounts.toList() }, UnconfinedTestDispatcher())

    private suspend fun BackupCallHistory.all(): List<HistoryCall>? {
        val calls = mutableListOf<HistoryCall>()
        return calls.takeIf { read { batch -> calls.addAll(batch) } }
    }

    private suspend fun BackupCallHistory.addAll(calls: List<HistoryCall>) =
        add(calls, calls.mapNotNull { it.line }.toSet())

    @Test
    fun everyKindOfCallGoesToAnotherPhoneAndBackUnchanged() = runTest {
        val calls = history(MemoryLog(*rows.toTypedArray())).all()!!
        // Newest first.
        assertEquals(listOf(HistoryKind.Missed) + HistoryKind.entries.reversed(), calls.map { it.kind })
        assertEquals(HistoryPresentation.Restricted, calls.first().presentation)
        val new = MemoryLog()

        assertEquals(HistoryRestore(added = rows.size), history(new).addAll(calls))

        assertEquals(rows, new.content())
        assertEquals(HistoryRestore(alreadyThere = rows.size), history(new).addAll(calls))
        assertEquals(rows, new.content())
    }

    @Test
    fun aLogThatCannotBeReadIsNotAddedTo() = runTest {
        val calls = history(MemoryLog(rows[0], rows[1])).all()!!
        val closed = MemoryLog().apply { readable = false }

        assertNull(history(closed).all())
        assertEquals(HistoryRestore(failed = 2), history(closed).addAll(calls))
        assertEquals(emptyList<LogRow>(), closed.rows)
    }

    @Test
    fun callsAndroidRefusesAreCounted() = runTest {
        val calls = history(MemoryLog(*rows.toTypedArray())).all()!!
        val new = MemoryLog(rows[0]).apply { room = 2 }

        assertEquals(HistoryRestore(added = 2, alreadyThere = 1, failed = rows.size - 3), history(new).addAll(calls))
    }

    @Test
    fun aLargeLogIsReadAndWrittenInBoundedBatches() = runTest {
        val total = 20 * HISTORY_BATCH + 3
        // Several calls share a moment, so that pages end between them.
        val old = MemoryLog(
            *Array(total) { LogRow("${4_150_000_000 + it}", 1, 1, date = it / 3L, seconds = 1) },
        )
        val new = MemoryLog()
        val destination = history(new)
        val sizes = mutableListOf<Int>()

        val whole = history(old).read { batch ->
            sizes.add(batch.size)
            destination.addAll(batch)
        }

        assertTrue(whole)
        assertEquals(total, new.rows.size)
        assertEquals(old.content().toSet(), new.content().toSet())
        assertEquals(21, sizes.size)
        listOf(sizes, old.pages, new.added).forEach { all -> assertTrue("$all", all.all { it <= HISTORY_BATCH }) }
        assertTrue(new.asked.all { it <= TIMES_AT_ONCE })
        assertEquals("Adding never reads the whole log", emptyList<Int>(), new.pages)
    }

    @Test
    fun aLogThatRepeatsItsRowsIsGivenUp() = runTest {
        val rows = List(HISTORY_BATCH) { LogRow("1", 1, 1, date = it.toLong(), seconds = 0, id = it + 1L) }
        val stuck = object : CallLogRows {
            override fun page(after: LogRow?, limit: Int) = rows.reversed()

            override fun at(times: List<Long>) = emptyList<LogRow>()

            override fun insert(rows: List<LogRow>) = 0
        }

        assertNull(history(stuck).all())
    }

    private fun sim(id: String, number: String, label: String, slot: Int) =
        HistoryLine(SERVICE, id, number, label, slot)

    private fun on(date: Long, account: String?) = LogRow(
        "415555019$date",
        1,
        1,
        date,
        seconds = 5,
        accountComponent = account?.let { SERVICE },
        accountId = account,
    )

    @Test
    fun callsOfTwoSimsKeepTheirLineOnAnotherPhone() = runTest {
        val old = MemoryLog(on(1, "1"), on(2, "2"), on(3, "9"), on(4, null))
        val calls = history(old, sim("1", "+14155550100", "Home", 0), sim("2", "", "Work", 1)).all()!!
        assertEquals(listOf(null, "9", "2", "1"), calls.map { it.line?.accountId })
        // The other phone numbers the same two SIMs the other way round, and has not the third.
        val here = arrayOf(sim("2", "4155550100", "Renamed", 1), sim("1", "", "work", 0))
        val new = MemoryLog()

        val result = history(new, *here).addAll(calls)

        assertEquals(HistoryRestore(added = 4, unmatchedLines = 1), result)
        val lines = new.content().map { it.accountId }
        assertEquals(listOf("2", "1"), lines.take(2))
        assertNull(lines[3])
        // The unmatched line is tied to no account here, and is not lost: a later backup has it.
        assertTrue(lines[2] !in listOf("1", "2", "9", null))
        val again = history(new, *here).all()!!
        assertEquals(HistoryLine(SERVICE, "9"), again.single { it.startedAt.toEpochMilli() == 3L }.line)
    }

    @Test
    fun anUnmatchedLineComesBackToItsSimOnALaterPhone() = runTest {
        val home = sim("1", "4155550100", "Home; 100%", 0)
        val calls = history(MemoryLog(on(1, "1")), home).all()!!
        // A phone without that SIM, where the same small id is another one.
        val between = MemoryLog()
        val other = sim("1", "4155550177", "Other", 0)
        assertEquals(HistoryRestore(added = 1, unmatchedLines = 1), history(between, other).addAll(calls))

        val carried = history(between, other).all()!!
        assertEquals(home, carried.single().line)
        val last = MemoryLog()
        history(last, other, sim("5", "4155550100", "Home", 1)).addAll(carried)

        assertEquals("5", last.rows.single().accountId)
    }
}
