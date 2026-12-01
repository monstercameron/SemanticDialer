/*
 * The shared vocabulary: typed ids and immutable entities (ARCHITECTURE.md section 3).
 *
 * Pure Kotlin with no project dependencies. Times are `java.time` values, and text is formatted in
 * the UI, never stored here. Text kept here comes from the user, the phone or an imported file.
 */
package dev.smartdialer.model

/** A number as it was received or typed. Equality compares that text; see [normalized]. */
@JvmInline
value class PhoneNumber(val raw: String) {
    /**
     * This number without its formatting, so that two ways of writing the same digits compare equal.
     *
     * Only visual separators are removed: spaces, hyphens, dashes, dots, parentheses and invisible
     * direction marks. Digits and a leading `+` are kept exactly. No digit or country code is ever
     * added, removed or converted, so emergency numbers and short codes keep their meaning, and
     * `+1 415 555 0112` stays different from `415 555 0112`.
     *
     * Text containing anything else is returned unchanged: `*` and `#` codes, pauses (`,` `;`),
     * letters, internet call addresses, a slash, non-ASCII digits, or a `+` after the start. So is
     * text with no digit at all.
     */
    fun normalized(): PhoneNumber {
        val kept = StringBuilder(raw.length)
        for (char in raw) {
            when {
                char in '0'..'9' -> kept.append(char)
                char == '+' && kept.isEmpty() -> kept.append(char)
                !isSeparator(char) -> return this
            }
        }
        return if (kept.any { it != '+' }) PhoneNumber(kept.toString()) else this
    }

    private fun isSeparator(char: Char): Boolean = char in " -.()\t" ||
        // No-break, thin and narrow no-break spaces, and the minus sign.
        char in "   −" ||
        // Hyphens and dashes.
        char in '‐'..'―' ||
        // Direction marks that contact apps wrap around numbers.
        char in '‎'..'‏' ||
        char in '‪'..'‮' ||
        char in '⁦'..'⁩'
}
