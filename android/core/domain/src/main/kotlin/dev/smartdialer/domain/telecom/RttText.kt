// The characters of real-time text (ITU-T T.140), as plain functions over the model.

package dev.smartdialer.domain.telecom

import dev.smartdialer.model.RttLine

/** Erases the character before it. */
const val RTT_ERASE = '\b'

/** Ends a line, as this app sends it. */
const val RTT_NEW_LINE = '\n'

/** The most lines kept of one conversation, and the most characters in one line. */
const val RTT_MOST_LINES = 500
const val RTT_LONGEST_LINE = 2_000

private const val LINE_SEPARATOR = ' '
private const val PARAGRAPH_SEPARATOR = ' '
private const val BYTE_ORDER_MARK = '﻿'

/**
 * What to send so that the other side's copy of the line being typed changes from [before] to
 * [after]: an erase for each character taken away from the end, then the new characters.
 */
fun rttEdit(before: String, after: String): String {
    var same = 0
    while (same < before.length && same < after.length && before[same] == after[same]) same++
    // Never between the two halves of one character.
    if (same > 0 && before[same - 1].isHighSurrogate()) same--
    val erased = before.codePointCount(same, before.length)
    return RTT_ERASE.toString().repeat(erased) + after.substring(same)
}

/**
 * [lines] after one side, [mine] or the other, sent [chunk]. A chunk is any run of characters, even
 * half of one. Characters that only control a terminal are left out.
 */
fun appendRtt(lines: List<RttLine>, mine: Boolean, chunk: String): List<RttLine> {
    if (chunk.isEmpty()) return lines
    val out = lines.toMutableList()
    var nextId = (out.maxOfOrNull { it.id } ?: 0) + 1
    for (char in chunk) {
        val open = out.indexOfLast { it.mine == mine && it.open }
        when {
            char == RTT_ERASE -> out.erase(mine, open)

            char == RTT_NEW_LINE || char == LINE_SEPARATOR || char == PARAGRAPH_SEPARATOR -> out.end(open)

            char == BYTE_ORDER_MARK || char.isISOControl() -> Unit

            // The second half of a character stays with the first.
            open >= 0 && (out[open].text.length < RTT_LONGEST_LINE || char.isLowSurrogate()) ->
                out[open] = out[open].copy(text = out[open].text + char)

            else -> {
                out.end(open)
                out.add(RttLine(nextId++, mine, char.toString()))
            }
        }
    }
    return if (out.size > RTT_MOST_LINES) out.takeLast(RTT_MOST_LINES) else out
}

/** Ends the line at [open], if there is one. An empty line is dropped. */
private fun MutableList<RttLine>.end(open: Int) {
    if (open < 0) return
    if (this[open].text.isEmpty()) removeAt(open) else this[open] = this[open].copy(open = false)
}

/** Takes back one character. Past the start of a line, that is the end of the line before. */
private fun MutableList<RttLine>.erase(mine: Boolean, open: Int) {
    if (open >= 0 && this[open].text.isNotEmpty()) {
        val text = this[open].text
        this[open] = this[open].copy(text = text.substring(0, text.offsetByCodePoints(text.length, -1)))
        return
    }
    if (open >= 0) removeAt(open)
    val before = indexOfLast { it.mine == mine }
    if (before >= 0) this[before] = this[before].copy(open = true)
}
