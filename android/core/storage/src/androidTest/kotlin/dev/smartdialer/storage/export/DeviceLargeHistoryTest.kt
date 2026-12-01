package dev.smartdialer.storage.export

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.smartdialer.domain.export.ApplyResult
import dev.smartdialer.domain.export.CallHistoryStore
import dev.smartdialer.domain.export.ExportResult
import dev.smartdialer.domain.export.HISTORY_BATCH
import dev.smartdialer.domain.export.HistoryCall
import dev.smartdialer.domain.export.HistoryKind
import dev.smartdialer.domain.export.HistoryLine
import dev.smartdialer.domain.export.HistoryPresentation
import dev.smartdialer.domain.export.HistoryRestore
import dev.smartdialer.domain.export.PhoneStores
import dev.smartdialer.domain.export.ReadResult
import dev.smartdialer.storage.db.DatabaseTest
import dev.smartdialer.storage.db.DeviceEnvironment
import dev.smartdialer.storage.db.Environment
import dev.smartdialer.storage.db.Rig
import dev.smartdialer.testing.SequentialIds
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Duration
import java.time.Instant
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

private const val CALLS = 200 * HISTORY_BATCH

/** Far less than a hundred thousand calls take when they are all held at once. */
private const val MOST_GROWTH = 16L * 1024 * 1024

/** A long history that is made as it is read and counted as it is added, so that none is kept. */
private class GeneratedHistory : CallHistoryStore {
    var added = 0
    var largest = 0
    var slowest = kotlin.time.Duration.ZERO
    private var batches = 0
    private var start = 0L
    var growth = 0L
    private var mark = TimeSource.Monotonic.markNow()

    private fun used(): Long {
        Runtime.getRuntime().gc()
        return Runtime.getRuntime().run { totalMemory() - freeMemory() }
    }

    /** Looks at the memory every so often, and at how long each batch takes. */
    private fun measure(size: Int) {
        largest = maxOf(largest, size)
        if (batches > 0) slowest = maxOf(slowest, mark.elapsedNow())
        if (batches == 2) start = used()
        if (batches > 2 && batches % 20 == 0) growth = maxOf(growth, used() - start)
        batches++
        mark = TimeSource.Monotonic.markNow()
    }

    fun restart() {
        batches = 0
        growth = 0
    }

    override suspend fun read(take: suspend (List<HistoryCall>) -> Unit): Boolean {
        val line = HistoryLine("phone/Service", "1", "4155550100", "Carrier", 0)
        (CALLS downTo 1).asSequence().chunked(HISTORY_BATCH).forEach { numbers ->
            val batch = numbers.map {
                HistoryCall(
                    "415555${1_000_000 + it}",
                    HistoryPresentation.Allowed,
                    HistoryKind.Incoming,
                    Instant.ofEpochSecond(it * 60L),
                    Duration.ofSeconds(30),
                    line,
                )
            }
            measure(batch.size)
            take(batch)
        }
        return true
    }

    override suspend fun add(calls: List<HistoryCall>, lines: Set<HistoryLine>): HistoryRestore {
        measure(calls.size)
        added += calls.size
        return HistoryRestore(added = calls.size)
    }
}

/** A hundred thousand calls out and back, on the phone's own memory. */
@RunWith(AndroidJUnit4::class)
class DeviceLargeHistoryTest : DatabaseTest() {
    override fun newEnvironment(): Environment = DeviceEnvironment()

    @Test
    fun aVeryLongHistoryStaysInBoundedBatchesAndMemory() = runTest(timeout = 10.minutes) {
        val history = GeneratedHistory()
        val stores = PhoneStores(TestContacts(), history)
        val old = Rig(this, environment(), SequentialIds("old")).open()
        val new = Rig(this, environment(), SequentialIds("new")).open()
        val oldMedia = TestMedia()
        val newMedia = TestMedia()
        val file = File.createTempFile("large-history", ".export")
        try {
            val export = StorageTransfer(old.storage.transferSource(), oldMedia, old.time, stores, TEST_ROUNDS)
            val written = file.outputStream().use { export.export(it, secret) }
            assertTrue("$written", written is ExportResult.Done)
            val exportGrowth = history.growth

            history.restart()
            val import = StorageTransfer(new.storage.transferSource(), newMedia, new.time, stores, TEST_ROUNDS)
            val read = file.inputStream().use { import.read(it, secret) }
            assertTrue("$read", read is ReadResult.Ready)
            val applied = (read as ReadResult.Ready).pending.apply()
            assertTrue("$applied", applied is ApplyResult.Applied)

            Log.i(
                "SmartDialerExport",
                "Memory grew $exportGrowth and ${history.growth} bytes; slowest batch ${history.slowest}.",
            )
            assertEquals(CALLS, history.added)
            assertTrue(history.largest <= HISTORY_BATCH)
            assertTrue("Export grew $exportGrowth", exportGrowth < MOST_GROWTH)
            assertTrue("Import grew ${history.growth}", history.growth < MOST_GROWTH)
            assertTrue("Slowest batch ${history.slowest}", history.slowest < 5.seconds)
        } finally {
            file.delete()
            oldMedia.destroy()
            newMedia.destroy()
        }
    }
}
