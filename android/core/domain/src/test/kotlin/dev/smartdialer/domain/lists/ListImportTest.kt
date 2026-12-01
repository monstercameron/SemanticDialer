package dev.smartdialer.domain.lists

import dev.smartdialer.domain.rules.DiallingPlan
import dev.smartdialer.model.NumberListKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.InputStream

class ListImportTest {
    private class Kept : ListStaging {
        val rows = LinkedHashMap<NumberKey, String?>()
        var largestBatch = 0

        override fun add(rows: List<ListRow>): BooleanArray {
            largestBatch = maxOf(largestBatch, rows.size)
            return BooleanArray(rows.size) { index ->
                val row = rows[index]
                (row.key !in this.rows).also { if (it) this.rows[row.key] = row.label }
            }
        }

        fun values() = rows.keys.map { it.value + if (it.isPrefix) "*" else "" }
    }

    private class Result(val read: ListRead, val kept: Kept) {
        val report get() = read.report
    }

    private fun read(
        input: InputStream,
        kind: NumberListKind = NumberListKind.Spam,
        limits: ImportLimits = ImportLimits(),
    ): Result {
        val kept = Kept()
        val read = runBlocking { readList(input, kind, DiallingPlan.NorthAmerica, kept, limits) }
        return Result(read, kept)
    }

    private fun read(text: String, kind: NumberListKind = NumberListKind.Spam, limits: ImportLimits = ImportLimits()) =
        read(text.toByteArray().inputStream(), kind, limits)

    private fun failure(result: Result) = (result.read as ListRead.Failed).reason

    @Test
    fun readsOnePerLineWithAnyLineEnding() {
        val result = read("# my list\r\n4155550112\r\n\n+1 (212) 555-0100\r2125550101\n  \n2125550102")

        assertTrue(result.read is ListRead.Complete)
        assertEquals(
            listOf("+14155550112", "+12125550100", "+12125550101", "+12125550102"),
            result.kept.values(),
        )
        assertEquals(0, result.report.invalid)
    }

    @Test
    fun readsDelimitedAndQuotedFields() {
        val result = read(
            "4155550112,Robocall\n" +
                "\"+1 212 555 0100\",\"Smith, \"\"Annie\"\"\",extra\n" +
                "2125550101;Semi, colon\n" +
                "2125550102\tTab\n" +
                "2125550103|Pipe\n" +
                "'2125550104 , spaced \n" +
                "2125550105,\n",
            NumberListKind.Spam,
        )

        assertEquals(
            listOf("Robocall", "Smith, \"Annie\"", "Semi, colon", "Tab", "Pipe", "spaced", null),
            result.kept.rows.values.toList(),
        )
    }

    @Test
    fun aHeadingChoosesTheColumns() {
        val result = read(
            "Created,Company Name,Phone_Number\n2026-01-02,Acme,4155550112\n2026-01-03,Beta,2125550100\n",
            NumberListKind.CallerNames,
        )

        assertEquals(listOf("+14155550112", "+12125550100"), result.kept.values())
        assertEquals(listOf("Acme", "Beta"), result.kept.rows.values.toList())
        assertEquals(0, result.report.invalid)

        val swapped = read("name;number\nAnn;4155550112", NumberListKind.CallerNames)
        assertEquals("Ann", swapped.kept.rows.values.single())

        val plain = read("who,what\n4155550112,Ann", NumberListKind.CallerNames)
        assertEquals("Ann", plain.kept.rows.values.single())
    }

    @Test
    fun aFirstRowThatSpeaksOfNumbersIsNotAHeading() {
        val result = read("4155550112,Wrong number\n2125550100,Phone scam\n", NumberListKind.CallerNames)

        assertEquals(listOf("Wrong number", "Phone scam"), result.kept.rows.values.toList())

        val prefix = read("+1900*,Premium number", NumberListKind.CallerNames)
        assertEquals(listOf("+1900*"), prefix.kept.values())
    }

    @Test
    fun aDoNotCallRegistryListsWholeNumbersOnly() {
        val result = read("4155550112\n+1 900*\n911\n2125550100,2024-01-31\n", NumberListKind.DoNotCall)

        assertTrue(result.read is ListRead.Complete)
        assertEquals(listOf("+14155550112", "+12125550100"), result.kept.values())
        assertEquals(
            mapOf(RowProblem.PrefixNotRegistrable to 1, RowProblem.ShortOrEmergency to 1),
            result.report.problems,
        )
    }

    @Test
    fun readsPrefixEntries() {
        val result = read("+1 900*\n1-473-*,Costly\n+4470 *\n4155550112*\n")

        assertEquals(listOf("+1900*", "+1473*", "+4470*", "+14155550112*"), result.kept.values())
        assertEquals(4, result.report.prefixes)
        assertEquals(0, result.report.numbers)
    }

    @Test
    fun reportsDuplicatesAndKeepsTheFirst() {
        val result = read("4155550112,First\n+1 415 555 0112,Second\n1415555*\n+1415555*\n(415) 555-0112\n")

        assertEquals(3, result.report.duplicates)
        assertEquals(1, result.report.numbers)
        assertEquals(1, result.report.prefixes)
        assertEquals("First", result.kept.rows.values.first())
        assertEquals(listOf(2L, 4L, 5L), result.report.examples.map { it.line })
    }

    @Test
    fun countsEveryKindOfBadLineByItsLineNumber() {
        val result = read(
            "4155550112,Fine\n" +
                "hello,there\n" +
                "911,Emergency\n" +
                "72727,Short code\n" +
                "+1*,Everyone\n" +
                "911*,Emergency\n" +
                "\"4155550113,unterminated\n" +
                "\"4155550113\"x,after quote\n" +
                "2125550100,\n" +
                "4155550114**,two stars\n" +
                "*,star\n" +
                "123456789012345678901,long\n",
            NumberListKind.CallerNames,
        )

        assertEquals(1, result.report.accepted)
        assertEquals(
            mapOf(
                RowProblem.NotANumber to 4,
                RowProblem.ShortOrEmergency to 3,
                RowProblem.PrefixTooBroad to 1,
                RowProblem.Malformed to 2,
                RowProblem.MissingName to 1,
            ),
            result.report.problems,
        )
        assertEquals((2L..12L).toList(), result.report.examples.map { it.line })
    }

    @Test
    fun formulasStayHarmlessText() {
        val result = read(
            "4155550112,\"=cmd|' /C calc'!A0\"\n" +
                "4155550113,@SUM(1+1)\n" +
                "4155550114,  +-=@=HYPERLINK(\"http://example.invalid\")\n" +
                "4155550115,===\n" +
                "=4155550116,Number as formula\n" +
                "=1+1,x\n" +
                "4155550117,'; DROP TABLE entry; --\n",
        )

        assertEquals(
            listOf(
                "cmd|' /C calc'!A0",
                "SUM(1+1)",
                "HYPERLINK(\"http://example.invalid\")",
                null,
                "'; DROP TABLE entry; --",
            ),
            result.kept.rows.values.toList(),
        )
        assertEquals(2, result.report.problems[RowProblem.NotANumber])
    }

    @Test
    fun namesLoseHiddenCharactersAndAreCut() {
        assertEquals("knaB", cleanLabel("‮kn​a\u0007B\uFEFF"))
        assertEquals("a b", cleanLabel("  a    b  "))
        assertEquals("می‌خواهم", cleanLabel("می‌خواهم"))
        assertEquals("x".repeat(LONGEST_LIST_LABEL), cleanLabel("x".repeat(500)))
        val emoji = "😀".repeat(300)
        assertEquals("😀".repeat(LONGEST_LIST_LABEL), cleanLabel(emoji))
        assertEquals("x".repeat(99), cleanLabel("x".repeat(99) + " y"))
        assertNull(cleanLabel("\u0001‮ "))
        assertEquals("a", cleanLabel("a\uD800"))
    }

    /** A stream made as it is read, so that none of it is held in memory. */
    private class Made(private val lines: Long, private val line: (Long) -> ByteArray) : InputStream() {
        private var next = 0L
        private var current = ByteArray(0)
        private var position = 0

        override fun read(): Int {
            while (position == current.size) {
                if (next == lines) return -1
                current = line(next++)
                position = 0
            }
            return current[position++].toInt() and 0xFF
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            var count = 0
            while (count < length) {
                val byte = read()
                if (byte < 0) break
                buffer[offset + count++] = byte.toByte()
            }
            return if (count == 0 && length > 0) -1 else count
        }
    }

    private fun numbered(lines: Long) = Made(lines) { "+1${2_000_000_000 + it},Caller $it\n".toByteArray() }

    @Test
    fun readsAMillionRowsInSmallBatches() = runBlocking {
        var accepted = 0
        var largest = 0
        val reports = mutableListOf<ImportProgress>()
        // Keeps nothing, so the heap holds only what the reader itself holds.
        val staging = ListStaging { rows ->
            largest = maxOf(largest, rows.size)
            accepted += rows.size
            BooleanArray(rows.size) { true }
        }
        val started = System.nanoTime()

        val read = readList(numbered(1_000_000), NumberListKind.Spam, null, staging) { reports.add(it) }

        println("Read 1,000,000 rows in ${(System.nanoTime() - started) / 1_000_000} ms")
        assertEquals(1_000_000, read.report.accepted)
        assertEquals(1_000_000, accepted)
        assertEquals(ImportLimits().batchRows, largest)
        assertTrue(reports.size >= 1_000_000 / ImportLimits().batchRows)
        assertTrue(reports.zipWithNext().all { (a, b) -> a.bytesRead <= b.bytesRead && a.accepted <= b.accepted })
        assertEquals(1_000_000, reports.last().accepted)
    }

    @Test
    fun anEnormousLineIsSkippedWithoutBeingHeld() {
        // 200 MB without a line ending, then a good line.
        val long = 200L * 1024
        val piece = ByteArray(1024) { '7'.code.toByte() }
        val input = Made(long + 1) { if (it < long) piece else "\n4155550112".toByteArray() }

        val result = read(input)

        assertEquals(listOf("+14155550112"), result.kept.values())
        assertEquals(mapOf(RowProblem.LineTooLong to 1), result.report.problems)
    }

    @Test
    fun problemExamplesAreLimited() {
        val result = read("bad\n".repeat(10_000) + "4155550112")

        // The first line has no digits, so it is read as a heading.
        assertEquals(9_999, result.report.invalid)
        assertEquals(ImportLimits().maxExamples, result.report.examples.size)
    }

    @Test
    fun readsTextWithAByteOrderMark() {
        val text = "4155550112,Zoë\r\n2125550100,山田\r\n"
        val marked = "\uFEFF" + text
        listOf(
            text.toByteArray(),
            marked.toByteArray(),
            marked.toByteArray(Charsets.UTF_16LE),
            marked.toByteArray(Charsets.UTF_16BE),
        ).forEach {
            val result = read(it.inputStream())
            assertEquals(listOf("Zoë", "山田"), result.kept.rows.values.toList())
        }
    }

    @Test
    fun aLineInAnotherEncodingIsSkippedAlone() {
        val bytes = "4155550112,Good\n2125550100,Zo".toByteArray() + byteArrayOf(0xEB.toByte()) +
            "\n2125550101,Also good\n".toByteArray()

        val result = read(bytes.inputStream())

        assertEquals(2, result.report.accepted)
        assertEquals(listOf(SkippedLine(2, RowProblem.BadEncoding)), result.report.examples)
    }

    @Test
    fun filesThatAreNotTextAreRefused() {
        val zip = byteArrayOf(0x50, 0x4B, 3, 4, 0, 0, 0, 0)
        val late = "4155550112\n".repeat(5_000).toByteArray() + byteArrayOf(0)
        val wide = "4155550112".toByteArray(Charsets.UTF_16LE)
        listOf(zip, late, wide).forEach {
            assertEquals(ImportFailure.NotText, failure(read(it.inputStream())))
        }
    }

    @Test
    fun filesWithoutNumbersAreRefused() {
        listOf("", "\n\n", "# only a comment", "number,name\n", "no numbers here", "911\n112\n", "\uFEFF").forEach {
            assertEquals(it, ImportFailure.NoNumbers, failure(read(it)))
        }
    }

    @Test
    fun filesBeyondTheLimitsAreRefused() {
        val large = read(numbered(1_000), limits = ImportLimits(maxBytes = 1_000))
        assertEquals(ImportFailure.TooLarge, failure(large))

        val many = read(numbered(1_000), limits = ImportLimits(maxEntries = 10, batchRows = 4))
        assertEquals(ImportFailure.TooManyEntries, failure(many))
        assertTrue(many.kept.rows.size <= 12)

        // Repeats do not count towards the limit.
        val repeats = read("4155550112\n".repeat(100), limits = ImportLimits(maxEntries = 1, batchRows = 4))
        assertEquals(99, repeats.report.duplicates)
        assertTrue(repeats.read is ListRead.Complete)
    }

    @Test
    fun aFileThatBreaksPartWayIsRefused() {
        val breaking = object : InputStream() {
            private val start = "4155550112\n".toByteArray().inputStream()

            override fun read(): Int = start.read().takeIf { it >= 0 } ?: throw IOException("gone")
        }

        assertEquals(ImportFailure.ReadError, failure(read(breaking)))
    }

    private fun cancelledAfter(input: InputStream, rows: Int): Int = runBlocking {
        var added = 0
        lateinit var job: Job
        var cancelled = false
        job = launch {
            try {
                val staging = ListStaging { batch ->
                    added += batch.size
                    if (added >= rows) job.cancel()
                    BooleanArray(batch.size) { true }
                }
                readList(input, NumberListKind.Spam, null, staging, ImportLimits(batchRows = 100))
            } catch (e: CancellationException) {
                cancelled = true
                throw e
            }
        }
        job.join()
        assertTrue(cancelled)
        added
    }

    @Test
    fun cancellingStopsBetweenBatches() {
        assertEquals(500, cancelledAfter(numbered(1_000_000), 500))
    }

    @Test
    fun cancellingStopsAFileOfBadLines() = runBlocking {
        lateinit var job: Job
        var reports = 0
        job = launch {
            val endless = Made(Long.MAX_VALUE) { "bad line 1\n".toByteArray() }
            readList(endless, NumberListKind.Spam, null, { BooleanArray(it.size) }, ImportLimits(batchRows = 100)) {
                if (++reports == 3) job.cancel()
            }
        }
        job.join()

        assertTrue(job.isCancelled)
        assertEquals(3, reports)
    }

    @Test
    fun randomBytesNeverCrashTheReader() {
        val random = java.util.Random(7)
        val alphabet = "0123456789+*,;|\t\"'=#@ -()\r\n�aé‮".toCharArray()
        repeat(300) {
            val text = CharArray(random.nextInt(400)) { alphabet[random.nextInt(alphabet.size)] }.concatToString()
            val result = read(text, NumberListKind.entries[it % 2], ImportLimits(maxLineChars = 40, batchRows = 3))
            result.kept.rows.keys.forEach { key ->
                assertTrue(text, digitCount(key.value) >= SHORTEST_LISTED_PREFIX)
            }

            val bytes = ByteArray(random.nextInt(400)).also(random::nextBytes)
            read(bytes.inputStream())
        }
    }
}
