/*
 * Reads a list file a piece at a time, so that memory use does not grow with the file: it holds one
 * line of limited length, one batch of rows and a few example problems. Duplicates are found by
 * whoever stores the rows.
 */
package dev.smartdialer.domain.lists

import dev.smartdialer.domain.rules.DiallingPlan
import dev.smartdialer.model.NumberListKind
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.FilterInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.PushbackInputStream
import java.io.Reader
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import kotlin.coroutines.cancellation.CancellationException

/** How much of a file is accepted. */
data class ImportLimits(
    val maxBytes: Long = 256L * 1024 * 1024,
    /** Numbers and prefixes, each counted once. */
    val maxEntries: Int = 5_000_000,
    val maxLineChars: Int = 1_000,
    /** The most rows held and stored at one time, and the most lines between progress reports. */
    val batchRows: Int = 5_000,
    /** The most problem lines described in a report. All are counted. */
    val maxExamples: Int = 20,
) {
    init {
        require(maxBytes > 0 && maxEntries > 0 && maxLineChars > 0 && batchRows > 0 && maxExamples >= 0)
    }
}

/** How far an import has come. [totalBytes] is null when the size of the file is not known. */
data class ImportProgress(
    val bytesRead: Long,
    val totalBytes: Long?,
    val accepted: Int,
    val duplicates: Int,
    val invalid: Int,
)

/** A line that was skipped. [line] counts from 1. A null [problem] means it repeats an earlier one. */
data class SkippedLine(val line: Long, val problem: RowProblem?)

/** What was found in a file. */
data class ImportReport(
    /** Whole numbers kept. */
    val numbers: Int = 0,
    /** Prefixes kept. */
    val prefixes: Int = 0,
    /** Lines repeating an earlier number or prefix. The first one is kept. */
    val duplicates: Int = 0,
    val problems: Map<RowProblem, Int> = emptyMap(),
    /** A few of the first skipped lines, in order. */
    val examples: List<SkippedLine> = emptyList(),
) {
    val accepted: Int get() = numbers + prefixes
    val invalid: Int get() = problems.values.sum()
}

/** Why a file was not imported. Whatever list there was before is unchanged. */
enum class ImportFailure {
    CannotOpen,

    /** The file stopped being readable part of the way through. */
    ReadError,

    /** The file is not text, such as a spreadsheet or an archive. */
    NotText,
    TooLarge,
    TooManyEntries,

    /** Not one line could be used. */
    NoNumbers,

    /** The list to be replaced no longer exists. */
    ListGone,

    /** The rows could not be saved, for example because the phone is full. */
    Storage,
}

/** Takes the rows of a file as they are read. */
fun interface ListStaging {
    /**
     * Keeps the [rows] whose key it does not have yet. For each row, true when it was kept. Of two
     * rows with one key the first is kept.
     */
    fun add(rows: List<ListRow>): BooleanArray
}

/** What came of reading a file. */
sealed interface ListRead {
    val report: ImportReport

    data class Complete(override val report: ImportReport) : ListRead

    data class Failed(val reason: ImportFailure, override val report: ImportReport) : ListRead
}

private class Stop(val reason: ImportFailure) : RuntimeException()

/**
 * Reads [input] as a list of [kind] into [staging]. The text is UTF-8, or UTF-16 when it starts with
 * a byte order mark. Cancelling the calling coroutine stops it between pieces of the file. What
 * [staging] and [onProgress] throw is passed on. Neither [input] is closed nor a dispatcher chosen:
 * both are the caller's, and the calls block.
 */
suspend fun readList(
    input: InputStream,
    kind: NumberListKind,
    home: DiallingPlan?,
    staging: ListStaging,
    limits: ImportLimits = ImportLimits(),
    totalBytes: Long? = null,
    onProgress: (ImportProgress) -> Unit = {},
): ListRead {
    val context = currentCoroutineContext()
    val counted = Counted(input, limits.maxBytes)
    val tally = Tally(limits)
    val batch = ArrayList<ListRow>()
    val batchLines = ArrayList<Long>()

    fun flush() {
        context.ensureActive()
        if (batch.isNotEmpty()) {
            val kept = staging.add(batch.toList())
            check(kept.size == batch.size) { "Every row needs an answer." }
            kept.forEachIndexed { index, new ->
                if (new) tally.kept(batch[index].key) else tally.repeated(batchLines[index])
            }
            batch.clear()
            batchLines.clear()
            if (tally.accepted > limits.maxEntries) throw Stop(ImportFailure.TooManyEntries)
        }
        onProgress(tally.progress(counted.count, totalBytes))
    }

    return try {
        val lines = reading { Lines(decoded(counted), limits.maxLineChars) { context.ensureActive() } }
        var number = 0L
        var columns: Columns? = null
        while (true) {
            // Every row comes from one line, so a batch never grows past this either.
            if (number > 0 && number % limits.batchRows == 0L) flush()
            val line = reading(lines::next) ?: break
            number++
            if (!lines.tooLong && (line.isBlank() || line.trimStart().startsWith("#"))) continue
            val fields = if (lines.tooLong || '�' in line) null else splitFields(line)
            if (columns == null) {
                val header = fields?.let(::headerColumns)
                columns = header ?: Columns()
                if (header != null) continue
            }
            val read = when {
                lines.tooLong -> ListLine.Unusable(RowProblem.LineTooLong)
                '�' in line -> ListLine.Unusable(RowProblem.BadEncoding)
                fields == null -> ListLine.Unusable(RowProblem.Malformed)
                else -> readRow(fields, columns, kind, home)
            }
            when (read) {
                is ListLine.Unusable -> tally.skipped(number, read.problem)

                is ListLine.Usable -> {
                    batch.add(read.row)
                    batchLines.add(number)
                }
            }
        }
        flush()
        val report = tally.report()
        if (report.accepted == 0) ListRead.Failed(ImportFailure.NoNumbers, report) else ListRead.Complete(report)
    } catch (stop: Stop) {
        ListRead.Failed(stop.reason, tally.report())
    }
}

/** Runs a step that reads the file, turning its failures into a [Stop]. */
private inline fun <T> reading(step: () -> T): T = try {
    step()
} catch (e: Stop) {
    throw e
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    throw Stop(ImportFailure.ReadError)
}

private class Tally(private val limits: ImportLimits) {
    private var numbers = 0
    private var prefixes = 0
    private var duplicates = 0
    private var invalid = 0
    private val problems = HashMap<RowProblem, Int>()
    private val examples = ArrayList<SkippedLine>()

    val accepted: Int get() = numbers + prefixes

    fun kept(key: NumberKey) {
        if (key.isPrefix) prefixes++ else numbers++
    }

    fun repeated(line: Long) {
        duplicates++
        example(SkippedLine(line, null))
    }

    fun skipped(line: Long, problem: RowProblem) {
        invalid++
        problems[problem] = (problems[problem] ?: 0) + 1
        example(SkippedLine(line, problem))
    }

    private fun example(skipped: SkippedLine) {
        if (examples.size < limits.maxExamples) examples.add(skipped)
    }

    fun progress(bytes: Long, total: Long?) = ImportProgress(bytes, total, accepted, duplicates, invalid)

    fun report() = ImportReport(numbers, prefixes, duplicates, problems.toMap(), examples.sortedBy { it.line })
}

/** Counts the bytes read and stops a file that is too large. */
private class Counted(input: InputStream, private val most: Long) : FilterInputStream(input) {
    var count = 0L
        private set

    private fun add(bytes: Int) {
        count += bytes
        if (count > most) throw Stop(ImportFailure.TooLarge)
    }

    override fun read(): Int = super.read().also { if (it >= 0) add(1) }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        super.read(buffer, offset, length).also { if (it > 0) add(it) }
}

/** The text of the file, without its byte order mark. Bytes that are not text become U+FFFD. */
private fun decoded(input: InputStream): Reader {
    val stream = PushbackInputStream(input, 3)
    val start = ByteArray(3)
    var length = 0
    while (length < start.size) {
        val read = stream.read(start, length, start.size - length)
        if (read < 0) break
        length += read
    }
    fun startsWith(vararg mark: Int) = length >= mark.size && mark.indices.all { start[it] == mark[it].toByte() }
    val (charset: Charset, skipped) = when {
        startsWith(0xEF, 0xBB, 0xBF) -> Charsets.UTF_8 to 3
        startsWith(0xFF, 0xFE) -> Charsets.UTF_16LE to 2
        startsWith(0xFE, 0xFF) -> Charsets.UTF_16BE to 2
        else -> Charsets.UTF_8 to 0
    }
    if (length > skipped) stream.unread(start, skipped, length - skipped)
    val decoder = charset.newDecoder()
        .onMalformedInput(CodingErrorAction.REPLACE)
        .onUnmappableCharacter(CodingErrorAction.REPLACE)
    return InputStreamReader(stream, decoder)
}

/**
 * The lines of [reader], ending with a line feed, a carriage return or both. No more than [longest]
 * characters of a line are held; [tooLong] says that the last line had more.
 */
private class Lines(private val reader: Reader, private val longest: Int, private val onPiece: () -> Unit) {
    private val buffer = CharArray(8 * 1024)
    private var position = 0
    private var end = 0
    private var afterReturn = false

    var tooLong = false
        private set

    /** The next line, or null at the end of the text. A NUL character means this is not text. */
    fun next(): String? {
        val line = StringBuilder()
        tooLong = false
        while (true) {
            if (position == end) {
                onPiece()
                val read = reader.read(buffer)
                if (read < 0) return if (line.isEmpty()) null else line.toString()
                position = 0
                end = read
                continue
            }
            val char = buffer[position++]
            val secondOfPair = afterReturn && char == '\n'
            afterReturn = char == '\r'
            when {
                secondOfPair -> Unit
                char == '\n' || char == '\r' -> return line.toString()
                char == '\u0000' -> throw Stop(ImportFailure.NotText)
                line.length < longest -> line.append(char)
                else -> tooLong = true
            }
        }
    }
}
