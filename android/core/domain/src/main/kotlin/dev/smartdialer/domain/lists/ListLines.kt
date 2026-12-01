/*
 * One line of an imported list.
 *
 * A line is a number, or a number and a name separated by a comma, semicolon, tab or `|`. Fields may
 * be quoted as in CSV, with `""` for a quote; a field cannot run over two lines. A number ending in
 * `*` is a prefix: `+1 900*` covers every number that starts so, though a do-not-call registry
 * takes whole numbers only. A first line naming the columns
 * ("Phone number,Name") says which are used; without one they are the first and second. Blank lines
 * and lines starting with `#` are ignored.
 *
 * All text is data. Nothing in a file is ever run or read as a formula.
 */
package dev.smartdialer.domain.lists

import dev.smartdialer.domain.rules.DiallingPlan
import dev.smartdialer.domain.rules.isWellKnownEmergencyNumber
import dev.smartdialer.model.NumberListKind
import dev.smartdialer.model.PhoneNumber

/** The longest name kept, in characters. A longer one is cut. */
const val LONGEST_LIST_LABEL = 100

/** Why a line could not be used. */
enum class RowProblem {
    LineTooLong,

    /** The line is not valid text in the file's encoding. */
    BadEncoding,

    /** A quoted field does not end properly. */
    Malformed,

    NotANumber,

    /** An emergency number or short code, which no list may match. */
    ShortOrEmergency,

    /** A prefix so short that it would cover too many callers. */
    PrefixTooBroad,

    /** A line of a caller-name list without a name. */
    MissingName,

    /** A prefix in a do-not-call registry, which lists only whole numbers. */
    PrefixNotRegistrable,
}

/** A usable line. */
data class ListRow(val key: NumberKey, val label: String?)

internal sealed interface ListLine {
    data class Usable(val row: ListRow) : ListLine

    data class Unusable(val problem: RowProblem) : ListLine
}

/** Which fields hold the number and the name. */
internal data class Columns(val number: Int = 0, val label: Int = 1)

private val delimiters = charArrayOf(',', ';', '\t', '|')

/**
 * The fields of [line], split at the first kind of delimiter found outside quotes, or null when a
 * quoted field does not end properly.
 */
internal fun splitFields(line: String): List<String>? {
    val fields = mutableListOf<String>()
    val field = StringBuilder()
    var delimiter: Char? = null
    var quoted = false
    var closed = false
    var index = 0
    while (index < line.length) {
        val char = line[index]
        val splits = if (delimiter == null) char in delimiters else char == delimiter
        when {
            quoted && char == '"' && line.getOrNull(index + 1) == '"' -> {
                field.append('"')
                index++
            }

            quoted && char == '"' -> {
                quoted = false
                closed = true
            }

            quoted -> field.append(char)

            splits -> {
                delimiter = char
                fields.add(field.toString().trim())
                field.setLength(0)
                closed = false
            }

            // Only spaces may follow a closing quote.
            closed -> if (!char.isWhitespace()) return null

            char == '"' && field.isBlank() -> {
                field.setLength(0)
                quoted = true
            }

            else -> field.append(char)
        }
        index++
    }
    if (quoted) return null
    fields.add(field.toString().trim())
    return fields
}

private val labelHeadings = listOf("name", "label", "description", "category", "company")

/** The columns a first line names, or null when it is not a line of headings. */
internal fun headerColumns(fields: List<String>): Columns? {
    // A line holding a number is a row, whatever else it says.
    if (fields.any { isWrittenNumber(PhoneNumber(it.removeSuffix("*")).normalized().raw) }) return null
    val headings = fields.map { field -> field.lowercase().filter { it in 'a'..'z' } }
    val number = headings.indexOfFirst { "number" in it || "phone" in it || it == "tel" || it == "msisdn" }
    if (number >= 0) {
        // Digits where the number belongs make this a badly written row.
        if (fields[number].any { it in '0'..'9' }) return null
        val label = labelHeadings.firstNotNullOfOrNull { wanted ->
            headings.indices.firstOrNull { it != number && wanted in headings[it] }
        }
        return Columns(number, label ?: if (number == 1) 0 else 1)
    }
    return if (fields.none { field -> field.any { it in '0'..'9' } }) Columns() else null
}

internal fun readRow(fields: List<String>, columns: Columns, kind: NumberListKind, home: DiallingPlan?): ListLine {
    // Spreadsheets sometimes mark a number as text with a leading apostrophe.
    val field = fields.getOrNull(columns.number)?.removePrefix("'")?.trim().orEmpty()
    val isPrefix = field.endsWith("*")
    val text = PhoneNumber((if (isPrefix) field.dropLast(1) else field).trim()).normalized().raw
    if (!isWrittenNumber(text) || digitCount(text) > LONGEST_LISTED_NUMBER) {
        return ListLine.Unusable(RowProblem.NotANumber)
    }
    val key = if (isPrefix) listPrefixKey(text, home) else listNumberKey(PhoneNumber(text), home)
    if (key == null) {
        val broad = isPrefix && !isWellKnownEmergencyNumber(PhoneNumber(text))
        return ListLine.Unusable(if (broad) RowProblem.PrefixTooBroad else RowProblem.ShortOrEmergency)
    }
    if (kind == NumberListKind.DoNotCall && isPrefix) return ListLine.Unusable(RowProblem.PrefixNotRegistrable)
    val label = fields.getOrNull(columns.label)?.let(::cleanLabel)
    if (kind == NumberListKind.CallerNames && label == null) return ListLine.Unusable(RowProblem.MissingName)
    return ListLine.Usable(ListRow(key, label))
}

private const val ZERO_WIDTH_NON_JOINER = 0x200C
private const val ZERO_WIDTH_JOINER = 0x200D

/** What spreadsheets read as the start of a formula. */
private val formulaStarts = charArrayOf('=', '+', '-', '@', ' ')

private val hiddenTypes = setOf(
    Character.CONTROL.toInt(),
    // Includes the marks that reverse the direction of text, which can disguise a name.
    Character.FORMAT.toInt(),
    Character.SURROGATE.toInt(),
    Character.PRIVATE_USE.toInt(),
    Character.UNASSIGNED.toInt(),
)

/**
 * A name from a file, made safe to show and to pass on: invisible and control characters are
 * removed, runs of spaces become one, the start of a spreadsheet formula is dropped and the length
 * is limited. Null when nothing is left.
 */
fun cleanLabel(text: String): String? {
    val out = StringBuilder()
    var space = false
    var length = 0
    var index = 0
    while (index < text.length && length < LONGEST_LIST_LABEL) {
        val point = text.codePointAt(index)
        index += Character.charCount(point)
        val joiner = point == ZERO_WIDTH_JOINER || point == ZERO_WIDTH_NON_JOINER
        if (Character.isWhitespace(point) || Character.isSpaceChar(point)) {
            space = out.isNotEmpty()
        } else if (joiner || Character.getType(point) !in hiddenTypes) {
            if (out.isEmpty() && point <= Char.MAX_VALUE.code && point.toChar() in formulaStarts) continue
            if (space) {
                // No room for the space and the character after it.
                if (length + 2 > LONGEST_LIST_LABEL) break
                out.append(' ')
                length++
                space = false
            }
            out.appendCodePoint(point)
            length++
        }
    }
    return out.toString().ifEmpty { null }
}
