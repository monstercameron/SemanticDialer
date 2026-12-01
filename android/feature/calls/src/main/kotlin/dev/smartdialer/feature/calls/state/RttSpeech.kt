package dev.smartdialer.feature.calls.state

import dev.smartdialer.model.RttLine

/**
 * What a screen reader should hear of the other side's real-time text, which arrives a character at
 * a time: each line when it ends, and what there is of one when the typing pauses. Nothing is said
 * twice, and a corrected word is said again from its start.
 */
class RttSpeech {
    /** What has been said of each line. */
    private val said = HashMap<Int, String>()

    /**
     * The words not yet said, or null when there are none. While typing goes on only ended lines
     * count; after a pause ([paused]) so does what is there of an open one.
     */
    fun due(lines: List<RttLine>, paused: Boolean): String? = lines
        .filter { !it.mine && (paused || !it.open) }
        .mapNotNull(::news)
        .joinToString(" ")
        .ifEmpty { null }

    private fun news(line: RttLine): String? {
        val before = said.put(line.id, line.text).orEmpty()
        val same = line.text.commonPrefixWith(before).length
        // Nothing new, or only an erasure.
        if (same == line.text.length) return null
        val inWord = same > 0 && !line.text[same - 1].isWhitespace() && !line.text[same].isWhitespace()
        val from = if (inWord) line.text.lastIndexOf(' ', same - 1) + 1 else same
        return line.text.substring(from).trim().ifEmpty { null }
    }
}
