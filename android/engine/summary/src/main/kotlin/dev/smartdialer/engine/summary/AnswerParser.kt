/*
 * Reading the model's answer. A small model does not always keep to the shape asked for, so this
 * takes the JSON out of surrounding text, accepts small mistakes and an answer cut off part way,
 * and falls back to a plain list. Nothing here trusts the content: the grounding check does that.
 */
package dev.smartdialer.engine.summary

/** A next step as the model gave it; [time] is its claim of what was said about when. */
internal data class DraftStep(val text: String, val time: String = "")

/** What the model answered, not yet checked. */
internal data class Draft(val points: List<String>, val steps: List<DraftStep> = emptyList())

/** Longer answers are cut here; no real answer comes close. */
private const val MAX_ANSWER_CHARS = 20_000

/** The notes in [answer], or null when it holds none in any shape this understands. */
internal fun parseAnswer(answer: String): Draft? {
    val text = answer.take(MAX_ANSWER_CHARS)
    var found: Draft? = null
    var from = text.indexOf('{')
    while (from >= 0) {
        val reader = JsonReader(text, from)
        val draft = (reader.value(0) as? Map<*, *>)?.let(::draft)
        // The last object with something in it: an example repeated before the answer loses.
        if (draft != null && (found == null || draft.points.isNotEmpty() || draft.steps.isNotEmpty())) found = draft
        val after = if (draft != null) reader.position else from + 1
        from = text.indexOf('{', after)
    }
    if (found != null) return found
    return if ('{' in text) null else parseList(text)
}

private fun draft(json: Map<*, *>): Draft? {
    val points = json.field("points", "summary", "bullets")
    val steps = json.field("next_steps", "nextSteps", "next steps", "actions")
    if (points == null && steps == null) return null
    return Draft(
        points = items(points).mapNotNull { item ->
            when (item) {
                is String -> item
                is Map<*, *> -> item.field("text", "point") as? String
                else -> null
            }?.let(::tidy)
        },
        steps = items(steps).mapNotNull { item ->
            when (item) {
                is String -> tidy(item)?.let { DraftStep(it) }

                is Map<*, *> -> (item.field("step", "text", "action") as? String)?.let(::tidy)?.let {
                    DraftStep(it, (item.field("when", "date", "time", "due") as? String)?.let(::tidy).orEmpty())
                }

                else -> null
            }
        },
    )
}

private fun Map<*, *>.field(vararg names: String): Any? =
    entries.firstOrNull { entry -> names.any { it.equals(entry.key as? String, ignoreCase = true) } }?.value

private fun items(value: Any?): List<Any?> = when (value) {
    is List<*> -> value
    null -> emptyList()
    else -> listOf(value)
}

private val BULLET = Regex("^\\s*(?:[-*•]|\\d{1,2}[.)])\\s+(.*)$")
private val STEPS_HEADING = Regex("^\\W*(next[ _]steps?|actions?|to[ -]?do)\\b[^a-z]*$", RegexOption.IGNORE_CASE)
private val POINTS_HEADING = Regex("^\\W*(points|summary|notes|bullets)\\b[^a-z]*$", RegexOption.IGNORE_CASE)

/** An answer written as a list with bullets, perhaps under headings. */
private fun parseList(text: String): Draft? {
    val points = mutableListOf<String>()
    val steps = mutableListOf<DraftStep>()
    var inSteps = false
    for (line in text.lineSequence()) {
        val bullet = BULLET.find(line)
        when {
            bullet != null -> tidy(bullet.groupValues[1])?.let {
                if (inSteps) steps += DraftStep(it) else points += it
            }

            STEPS_HEADING.matches(line.trim()) -> inSteps = true

            POINTS_HEADING.matches(line.trim()) -> inSteps = false
        }
    }
    return if (points.isEmpty() && steps.isEmpty()) null else Draft(points, steps)
}

private val BLANKS = Regex("\\s+")
private val EMPTY_WORDS = setOf("", "...", "…", "none", "null", "n/a", "unknown", "not specified", "not mentioned")

/** One item on one line without Markdown emphasis, or null when it says nothing. */
private fun tidy(text: String): String? = text.replace(BLANKS, " ").replace("**", "").trim()
    .takeIf { it.lowercase().trimEnd('.') !in EMPTY_WORDS && it !in EMPTY_WORDS }

private const val MAX_DEPTH = 6

/**
 * A forgiving JSON reader: maps, lists, strings and bare words. Extra or missing commas are
 * allowed. When the text ends early, what was complete is kept and a half-written string is dropped.
 * Anything else that makes no sense reads as null.
 */
private class JsonReader(private val text: String, var position: Int) {
    private var broken = false

    fun value(depth: Int): Any? {
        skip()
        if (position >= text.length || depth > MAX_DEPTH) return fail()
        return when (text[position]) {
            '{' -> map(depth)
            '[' -> list(depth)
            '"' -> string()
            else -> word()
        }
    }

    private fun map(depth: Int): Map<String, Any?>? {
        position++
        val map = LinkedHashMap<String, Any?>()
        while (true) {
            skip(',')
            if (position >= text.length) return map
            if (text[position] == '}') {
                position++
                return map
            }
            if (text[position] != '"') {
                broken = true
                return null
            }
            val key = string() ?: return map.takeUnless { broken }
            skip()
            if (position >= text.length) return map
            if (text[position] != ':') {
                broken = true
                return null
            }
            position++
            val value = value(depth + 1)
            if (broken) return null
            map[key] = value
        }
    }

    private fun list(depth: Int): List<Any?>? {
        position++
        val list = mutableListOf<Any?>()
        while (true) {
            skip(',')
            if (position >= text.length) return list
            if (text[position] == ']') {
                position++
                return list
            }
            val value = value(depth + 1)
            if (broken) return null
            if (value != null) list += value
        }
    }

    /** A string, or null when the text ends inside it. */
    private fun string(): String? {
        position++
        val out = StringBuilder()
        while (position < text.length) {
            val c = text[position++]
            when {
                c == '"' -> return out.toString()

                c != '\\' -> out.append(c)

                position < text.length -> when (val escaped = text[position++]) {
                    'n', 'r', 't', 'b', 'f' -> out.append(' ')

                    'u' -> {
                        val code = text.substring(position, minOf(position + 4, text.length)).toIntOrNull(16)
                        if (code != null) {
                            out.append(code.toChar())
                            position += 4
                        }
                    }

                    else -> out.append(escaped)
                }
            }
        }
        return null
    }

    /** A number, true, false or null: read past, since no item is one. */
    private fun word(): Nothing? {
        val start = position
        while (position < text.length && (text[position].isLetterOrDigit() || text[position] in "+-._")) position++
        return if (position == start) fail() else null
    }

    private fun skip(also: Char = ' ') {
        while (position < text.length && (text[position].isWhitespace() || text[position] == also)) position++
    }

    /** At the end of the text this is only a cut-off answer; anywhere else it is not JSON. */
    private fun fail(): Nothing? {
        if (position < text.length) broken = true
        return null
    }
}
