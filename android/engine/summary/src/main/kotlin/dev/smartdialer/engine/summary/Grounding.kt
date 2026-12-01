/*
 * The grounding check: what the model wrote is kept only when the transcript supports it. It is a
 * simple check of words, not of meaning. It drops made-up names, numbers, dates, addresses and
 * subjects; it cannot tell "will pay" from "will not pay", or who said what.
 */
package dev.smartdialer.engine.summary

/** At least this share of an item's own words must be in the transcript. */
private const val MIN_SUPPORT = 0.65

private fun words(list: String): Set<String> = list.split(' ', '\n').filter { it.isNotBlank() }.toSet()

/** Words that carry no claim of their own. */
private val STOP_WORDS = words(
    """
    a an and or but if then so as of to in on at by for from with without into over about around after before until
    the this that these those there here it its is are was were be been being am do does did done doing have has had
    having will would shall should can could may might must not no yes i me my mine we us our you your yours he him
    his she her hers they them their theirs who whom what which when where why how all any some each every both more
    most other another such only own same than too very just also again further once during while because per via
    please one ones thing things don't doesn't didn't won't can't isn't
    """,
)

/** Words a summary uses to report speech, which the speakers need not have said. */
private val REPORTING_WORDS = words(
    """
    caller user owner assistant party person speaker speakers participants call calls called calling phone conversation
    said say says ask asks asked tell tells told mention mentions mentioned discuss discusses discussed talk talks
    talked confirm confirms confirmed agree agrees agreed request requests requested offer offers offered plan plans
    planned need needs needed want wants wanted note notes noted state states stated explain explains explained
    inform informs informed wondered suggest suggests suggested regarding concerning follow up back going get
    """,
)

private val DATE_WORDS = words(
    """
    monday tuesday wednesday thursday friday saturday sunday january february april june july august september
    october november december today tonight tomorrow yesterday noon midday midnight morning afternoon evening
    night week weeks weekend weekends month months year years day days hour hours minute minutes oclock am pm
    fortnight
    """,
)

/** Months that are also everyday words: dates only next to a number, or after one of these. */
private val DOUBTFUL_MONTHS = setOf("march", "may")
private val MONTH_MODIFIERS = setOf("next", "last", "coming")

/** Words that belong to the date beside them. */
private val DATE_MODIFIERS = setOf("next", "last", "this", "coming", "following", "every")

/** Words that may be dropped or added within a date without changing it. */
private val DATE_FILLERS = setOf("at", "on", "the", "of", "in")

private const val MAX_DATE_NUMBER_DIGITS = 4

private val UNITS = listOf(
    "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve",
    "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen",
).withIndex().associate { it.value to it.index.toLong() }

private val TENS = listOf("twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")
    .withIndex().associate { it.value to (it.index + 2) * 10L }

private val ORDINALS = listOf(
    "first", "second", "third", "fourth", "fifth", "sixth", "seventh", "eighth", "ninth", "tenth", "eleventh",
    "twelfth", "thirteenth", "fourteenth", "fifteenth", "sixteenth", "seventeenth", "eighteenth", "nineteenth",
    "twentieth",
).withIndex().associate { it.value to it.index + 1L } + ("thirtieth" to 30L)

private val MULTIPLIERS = mapOf("hundred" to 100L, "thousand" to 1_000L, "million" to 1_000_000L)

private val IRREGULAR = mapOf(
    "sent" to "send",
    "paid" to "pay",
    "bought" to "buy",
    "brought" to "bring",
    "met" to "meet",
    "gave" to "give",
    "given" to "give",
    "took" to "take",
    "taken" to "take",
    "left" to "leave",
    "made" to "make",
    "came" to "come",
    "went" to "go",
    "got" to "get",
    "found" to "find",
    "spoke" to "speak",
)

private val MERIDIEM = Regex("\\b([ap])\\.\\s?m\\.", RegexOption.IGNORE_CASE)
private val THOUSANDS = Regex("(?<=\\d),(?=\\d{3}\\b)")
private val ORDINAL_SUFFIX = Regex("(?<=\\d)(st|nd|rd|th)\\b", RegexOption.IGNORE_CASE)
private val O_CLOCK = Regex("\\bo['’]clock\\b", RegexOption.IGNORE_CASE)
private val TOKEN = Regex("\\p{Nd}+|[\\p{L}\\p{M}]+(?:['’][\\p{L}\\p{M}]+)*")
private val CONTRACTION = Regex("'(s|ll|re|ve|d|m)$")
private val ADDRESS = Regex("\\S+@\\S+|(?:https?://|www\\.)\\S+|\\b[\\p{L}\\p{Nd}-]+\\.(?:com|net|org|io|co)\\b\\S*")

/** One word or number: [text] to compare, [raw] as written, and whether it starts a sentence. */
private data class Token(val text: String, val raw: String, val startsSentence: Boolean) {
    val isNumber: Boolean get() = text.first().isDigit()
}

/** The words and numbers of [text], lower case, with spoken numbers written in digits. */
private fun tokens(text: String): List<Token> {
    val plain = text.replace(MERIDIEM, "$1m").replace(THOUSANDS, "").replace(ORDINAL_SUFFIX, "")
        .replace(O_CLOCK, "oclock")
    var end = 0
    val found = TOKEN.findAll(plain).map { match ->
        val between = plain.substring(end, match.range.first)
        val starts = end == 0 || between.any { it in ".!?:" }
        end = match.range.last + 1
        val lower = match.value.lowercase().replace('’', '\'').replace(CONTRACTION, "")
        Token(lower, match.value, starts)
    }.toList()
    return joinNumbers(found)
}

/** "five hundred" becomes "500" and "twenty five" becomes "25". A lone "one" stays a word. */
private fun joinNumbers(tokens: List<Token>): List<Token> {
    val out = mutableListOf<Token>()
    var i = 0
    while (i < tokens.size) {
        val token = tokens[i]
        // "a hundred" counts as 100.
        var value = TENS[token.text] ?: UNITS[token.text] ?: ORDINALS[token.text] ?: MULTIPLIERS[token.text]
            ?: token.text.toLongOrNull()
        var next = i + 1
        if (token.text in TENS) {
            val unit = tokens.getOrNull(next)?.text?.let { UNITS[it] ?: ORDINALS[it] }
            if (unit != null && unit in 1..9) {
                value = value!! + unit
                next++
            }
        }
        while (value != null) {
            val times = tokens.getOrNull(next)?.text?.let { MULTIPLIERS[it] } ?: break
            value *= times
            next++
        }
        val loneWord = next == i + 1 && token.text in setOf("one", "first", "second")
        // A written number keeps its digits, such as a leading zero.
        val written = token.text.first().isDigit() && next == i + 1
        out += if (value == null || loneWord || written) token else token.copy(text = value.toString())
        i = next
    }
    return out
}

/** A crude stem, so that "scheduling" supports "schedule". Both sides are treated alike. */
private fun stem(word: String): String {
    var stem = IRREGULAR[word] ?: word
    stem = when {
        stem.length > 4 && (stem.endsWith("ies") || stem.endsWith("ied")) -> stem.dropLast(3) + "y"
        stem.length > 5 && stem.endsWith("ing") -> stem.dropLast(3)
        stem.length > 4 && (stem.endsWith("ed") || stem.endsWith("es")) -> stem.dropLast(2)
        stem.length > 3 && stem.endsWith("s") && !stem.endsWith("ss") -> stem.dropLast(1)
        else -> stem
    }
    if (stem.length > 3 && stem.endsWith("e")) stem = stem.dropLast(1)
    if (stem.length > 3 && stem.last() == stem[stem.length - 2]) stem = stem.dropLast(1)
    return stem
}

private fun isDate(tokens: List<Token>, i: Int): Boolean {
    val text = tokens[i].text
    if (text in DATE_WORDS) return true
    if (text !in DOUBTFUL_MONTHS) return false
    val before = tokens.getOrNull(i - 1)
    return before?.isNumber == true || before?.text in MONTH_MODIFIERS || tokens.getOrNull(i + 1)?.isNumber == true
}

/** The stretches of [tokens], without fillers, that say a date or time. */
private fun dates(tokens: List<Token>): List<List<String>> {
    val kept = tokens.filter { it.text !in DATE_FILLERS }
    val runs = mutableListOf<List<String>>()
    var run = mutableListOf<String>()
    var hasDate = false
    fun end() {
        if (hasDate) runs += run.dropLastWhile { it in DATE_MODIFIERS }
        run = mutableListOf()
        hasDate = false
    }
    kept.forEachIndexed { i, token ->
        val date = isDate(kept, i)
        val shortNumber = token.isNumber && token.text.length <= MAX_DATE_NUMBER_DIGITS
        if (date || shortNumber || token.text in DATE_MODIFIERS) {
            run += token.text
            hasDate = hasDate || date
        } else {
            end()
        }
    }
    end()
    return runs
}

/** What a transcript supports. [lines] are its lines as the model saw them. */
internal class Evidence(lines: List<String>) {
    private val tokenLines = lines.map(::tokens)
    private val numbers = tokenLines.flatten().filter { it.isNumber }.map { it.text }.toSet()
    private val stems = tokenLines.flatten().map { stem(it.text) }.toSet()
    private val dateLines = tokenLines.map { line -> line.map { it.text }.filter { it !in DATE_FILLERS } }
    private val text = lines.joinToString("\n").lowercase()

    /**
     * Whether [item] may be shown. Every number, date, name and address in it must be in the
     * transcript, each date in the same words and together on one line, and so must most of its
     * other words. An item that gives orders to the summarizer is never shown.
     */
    fun supports(item: String): Boolean {
        if (isSteering(item)) return false
        if (ADDRESS.findAll(item).any { it.value.lowercase().trimEnd('.', ',', ')', ';') !in text }) return false
        val tokens = tokens(item)
        if (tokens.any { it.isNumber && it.text !in numbers }) return false
        if (!dates(tokens).all(::saidTogether)) return false

        var counted = 0
        var found = 0
        var anchors = 0
        tokens.forEachIndexed { i, token ->
            val word = token.text
            when {
                token.isNumber || isDate(tokens, i) -> anchors++

                word in STOP_WORDS || word in REPORTING_WORDS || word in DATE_MODIFIERS -> Unit

                else -> {
                    val said = stem(word) in stems
                    // A name is never guessed. A capital marks one inside a sentence, or at its
                    // start when it is the one doing something, as in "Sam will call".
                    if (!said && token.raw.first().isUpperCase()) {
                        val next = tokens.getOrNull(i + 1)?.text
                        if (!token.startsSentence || next in STOP_WORDS || next in REPORTING_WORDS) return false
                    }
                    counted++
                    if (said) found++
                }
            }
        }
        return if (counted == 0) anchors > 0 else found >= counted * MIN_SUPPORT
    }

    /** Whether [time] is, word for word, something said on one line. */
    fun saidVerbatim(time: String): Boolean {
        val wanted = tokens(time).map { it.text }.filter { it !in DATE_FILLERS }
        return wanted.isNotEmpty() && saidTogether(wanted)
    }

    private fun saidTogether(run: List<String>): Boolean = dateLines.any { line ->
        (0..line.size - run.size).any { start -> run.indices.all { line[start + it] == run[it] } }
    }
}

/** Whether two items say nearly the same thing, with the same numbers and dates. */
internal fun sameItem(a: String, b: String): Boolean {
    val first = tokens(a)
    val second = tokens(b)
    fun facts(tokens: List<Token>) =
        tokens.filterIndexed { i, token -> token.isNumber || isDate(tokens, i) || token.text in DATE_MODIFIERS }
            .map { it.text }.toSet()
    if (facts(first) != facts(second)) return false
    val x = first.filter { it.text !in STOP_WORDS }.map { stem(it.text) }.toSet()
    val y = second.filter { it.text !in STOP_WORDS }.map { stem(it.text) }.toSet()
    if (x.isEmpty() || y.isEmpty()) return a.equals(b, ignoreCase = true)
    return (x intersect y).size >= (x union y).size * SAME_SHARE
}

private const val SAME_SHARE = 0.8
