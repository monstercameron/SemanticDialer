package dev.smartdialer.storage.db

import dev.smartdialer.domain.lists.listNumberKey
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.PhoneNumber
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException

/*
 * An imported list is UTF-8 text with one number on each line, optionally followed by a comma,
 * semicolon or tab and a name.
 */

private const val LARGEST_FILE = 20 * 1024 * 1024
private const val LONGEST_LINE = 1_000
private const val LONGEST_NAME = 200
private val listNumber = Regex("\\+?[0-9]{3,20}")
private val separators = charArrayOf(',', ';', '\t')

/** The usable rows, each number once, and how many rows could not be used. */
internal class ParsedList(val entries: Map<String, String?>, val rejected: Int)

/** The file's list, or null when the file cannot be opened, is not such text or has no numbers. */
internal fun readNumberList(source: ImportSource, file: FileRef): ParsedList? {
    val bytes = try {
        source.open(file)?.use(::readLimited)
    } catch (_: Exception) {
        null
    } ?: return null
    val text = try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: CharacterCodingException) {
        return null
    }
    // A NUL character means this is not a text file.
    if ('\u0000' in text) return null
    val entries = LinkedHashMap<String, String?>()
    var rejected = 0
    text.removePrefix("\uFEFF").lineSequence().filter { it.isNotBlank() }.forEach { line ->
        val end = line.indexOfAny(separators).takeIf { it >= 0 } ?: line.length
        val number = PhoneNumber(unquoted(line.substring(0, end))).normalized().raw
        // Emergency numbers and short codes are never listed.
        val usable = listNumber.matches(number) && listNumberKey(PhoneNumber(number), home = null) != null
        if (line.length > LONGEST_LINE || !usable) {
            rejected++
        } else {
            entries[number] = unquoted(line.drop(end + 1)).take(LONGEST_NAME).ifEmpty { null }
        }
    }
    return if (entries.isEmpty()) null else ParsedList(entries, rejected)
}

private fun unquoted(text: String) = text.trim().removeSurrounding("\"").trim()

private fun readLimited(input: InputStream): ByteArray? {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val read = input.read(buffer)
        if (read < 0) return out.toByteArray()
        out.write(buffer, 0, read)
        if (out.size() > LARGEST_FILE) return null
    }
}

/** The ways [number] may be written in a list. */
internal fun writtenForms(number: PhoneNumber, northAmerican: Boolean): List<String> {
    val text = number.normalized().raw
    if (!northAmerican) return listOf(text)
    val national = when {
        text.length == 12 && text.startsWith("+1") -> text.drop(2)
        text.length == 11 && text.startsWith("1") -> text.drop(1)
        text.length == 10 && text.first() !in "+01" -> text
        else -> return listOf(text)
    }
    return listOf(text, "+1$national", "1$national", national).distinct()
}
