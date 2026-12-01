package dev.smartdialer.engine.speech.tts

/** Numbers as English words, American style ("one hundred five"). */
internal object NumberWords {
    private val ONES = listOf(
        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
        "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen",
    )
    private val TENS = listOf("twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")
    private val SCALES = listOf(
        1_000_000_000_000L to "trillion",
        1_000_000_000L to "billion",
        1_000_000L to "million",
        1_000L to "thousand",
    )
    private val ORDINALS = mapOf(
        "one" to "first",
        "two" to "second",
        "three" to "third",
        "five" to "fifth",
        "eight" to "eighth",
        "nine" to "ninth",
        "twelve" to "twelfth",
    )

    /** The largest number [cardinal] can say. Longer ones are read digit by digit. */
    const val LARGEST = 999_999_999_999_999L

    fun cardinal(number: Long): List<String> {
        require(number in 0..LARGEST) { "Too large to say as one number." }
        if (number < 20) return listOf(ONES[number.toInt()])
        val words = mutableListOf<String>()
        var rest = number
        for ((size, name) in SCALES) {
            if (rest >= size) {
                words += cardinal(rest / size)
                words += name
                rest %= size
            }
        }
        if (rest >= 100) {
            words += ONES[(rest / 100).toInt()]
            words += "hundred"
            rest %= 100
        }
        if (rest >= 20) {
            words += TENS[(rest / 10).toInt() - 2]
            rest %= 10
        }
        if (rest > 0) words += ONES[rest.toInt()]
        return words
    }

    /** "twenty first", "one hundredth". */
    fun ordinal(number: Long): List<String> {
        val words = cardinal(number)
        val last = words.last()
        val changed = ORDINALS[last] ?: if (last.endsWith("y")) last.dropLast(1) + "ieth" else last + "th"
        return words.dropLast(1) + changed
    }

    /** One word for each of the digits in [text]; other characters are not read. */
    fun digits(text: String): List<String> = text.mapNotNull { it.digitToIntOrNull()?.let(ONES::get) }

    /** A year as people say it: "nineteen oh five", "two thousand nine", "twenty twenty six". */
    fun year(year: Int): List<String> {
        val century = year / 100
        val rest = year % 100
        return when {
            year in 2000..2009 || year % 1000 == 0 -> cardinal(year.toLong())
            rest == 0 -> cardinal(century.toLong()) + "hundred"
            rest < 10 -> cardinal(century.toLong()) + "oh" + cardinal(rest.toLong())
            else -> cardinal(century.toLong()) + cardinal(rest.toLong())
        }
    }

    /** Makes the last word plural, as in "nineteen nineties". */
    fun plural(words: List<String>): List<String> {
        val last = words.last()
        val plural = if (last.endsWith("y")) last.dropLast(1) + "ies" else last + "s"
        return words.dropLast(1) + plural
    }
}
