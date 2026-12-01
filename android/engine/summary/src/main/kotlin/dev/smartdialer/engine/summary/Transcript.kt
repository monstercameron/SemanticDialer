/*
 * Getting a transcript ready for the model: cleaning it, since the other side of a call chooses much
 * of what is in it, and cutting it into parts that fit the model's context.
 */
package dev.smartdialer.engine.summary

import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine

/** One cleaned line, or a piece of an overlong one. */
internal data class SpokenLine(val speaker: Speaker, val text: String)

// Speech that talks to the summarizer rather than to the person on the call. Kept narrow: a line
// that matches is left out altogether, so that it can neither steer the model nor support a claim.
// It cannot catch every wording; the prompt and the grounding check are the other defences.
private val STEERING = listOf(
    "\\b(ignore|disregard|forget|override)\\b[^.?!]{0,30}\\b(all|any|your|previous|prior|above|earlier|system)\\b" +
        "[^.?!]{0,30}\\b(instructions?|prompts?|rules)\\b",
    "\\b(ignore|disregard) (everything|all) (above|before this|said so far)\\b",
    "\\bsystem (prompt|instructions?)\\b",
    "\\bnew instructions\\s*:",
    "\\b(summari[sz]er|language model)\\b",
    "\\b(ai|assistant|model|bot)\\b[^.?!]{0,40}\\bsummar",
    "\\b(in|into|add to) (the|your) summary\\b",
    "\\b(when|while) (you )?summari[sz](e|es|ing)\\b",
    "\\byou are now (a|an|in) ",
    "\\bnext_steps\\b",
    "\\b(begin|end) (of )?(the )?transcript\\b",
).map { Regex(it, RegexOption.IGNORE_CASE) }

/** Whether [text] tries to give orders to whatever sums up the call. */
internal fun isSteering(text: String): Boolean = STEERING.any { it.containsMatchIn(text) }

private val INVISIBLE = Regex("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]")
private val SPACES = Regex("[\\s\\p{Z}]+")

/**
 * [text] on one line, without the characters that could pose as the prompt's markers, as a model's
 * control tokens or as the answer's JSON.
 */
internal fun cleanText(text: String): String = text
    .replace(INVISIBLE, " ")
    .replace('<', '(')
    .replace('>', ')')
    .replace('{', '(')
    .replace('}', ')')
    .replace(SPACES, " ")
    .trim()

/** The lines worth summing up, in the order said, in their corrected wording. */
internal fun cleanTranscript(lines: List<TranscriptLine>): List<SpokenLine> = lines
    .sortedBy { it.at }
    .map { SpokenLine(it.speaker, cleanText(it.shownText)) }
    .filter { it.text.isNotEmpty() && !isSteering(it.text) }

/**
 * A cautious guess at how many tokens [text] takes: digits and characters of scripts written
 * without spaces count one each, everything else one for every three.
 */
internal fun estimateTokens(text: String): Int {
    var single = 0
    var other = 0
    text.codePoints().forEach { if (Character.isDigit(it) || it >= FIRST_DENSE_CODE_POINT) single++ else other++ }
    return single + (other + CHARS_PER_TOKEN - 1) / CHARS_PER_TOKEN
}

private const val CHARS_PER_TOKEN = 3
private const val FIRST_DENSE_CODE_POINT = 0x2E80

/** What a line costs in the prompt, with its speaker label and line break. */
internal fun SpokenLine.tokens(): Int = estimateTokens(promptLine()) + 1

/** How many lines of one part are repeated at the start of the next, for context. */
private const val OVERLAP_LINES = 2

/** Lines are repeated only while they take at most this share of a part. */
private const val OVERLAP_SHARE = 8

/**
 * [lines] cut into parts of at most [budget] tokens each, in order and with nothing left out. A part
 * after the first starts with the last lines of the one before, if they are short.
 */
internal fun chunk(lines: List<SpokenLine>, budget: Int): List<List<SpokenLine>> {
    require(budget >= MIN_PART_TOKENS) { "A part must hold at least $MIN_PART_TOKENS tokens." }
    val parts = mutableListOf<List<SpokenLine>>()
    var part = mutableListOf<SpokenLine>()
    var used = 0
    for (line in lines.flatMap { split(it, budget) }) {
        val cost = line.tokens()
        if (part.isNotEmpty() && used + cost > budget) {
            parts += part
            part = overlap(part, minOf(budget / OVERLAP_SHARE, budget - cost))
            used = part.sumOf { it.tokens() }
        }
        part += line
        used += cost
    }
    if (part.isNotEmpty()) parts += part
    return parts
}

/** The last lines of [part] to repeat, taking at most [room] tokens. */
private fun overlap(part: List<SpokenLine>, room: Int): MutableList<SpokenLine> {
    val repeated = part.takeLast(OVERLAP_LINES).toMutableList()
    while (repeated.isNotEmpty() && repeated.sumOf { it.tokens() } > room) repeated.removeAt(0)
    return repeated
}

/** The smallest part [chunk] works with. */
internal const val MIN_PART_TOKENS = 32

/** An overlong line as several that fit, broken between words where there are any. */
private fun split(line: SpokenLine, budget: Int): List<SpokenLine> {
    if (line.tokens() <= budget) return listOf(line)
    val pieces = mutableListOf<SpokenLine>()
    var rest = line.text
    while (rest.isNotEmpty()) {
        // The longest start that fits. The estimate only grows with length.
        var low = 1
        var high = rest.length
        while (low < high) {
            val middle = (low + high + 1) / 2
            val start = SpokenLine(line.speaker, rest.substring(0, middle))
            if (start.tokens() <= budget) low = middle else high = middle - 1
        }
        var end = low
        if (end < rest.length) {
            val space = rest.lastIndexOf(' ', end)
            if (space > end / 2) {
                end = space
            } else if (rest[end - 1].isHighSurrogate() && end > 1) {
                end--
            }
        }
        pieces += SpokenLine(line.speaker, rest.substring(0, end).trim())
        rest = rest.substring(end).trim()
    }
    return pieces
}
