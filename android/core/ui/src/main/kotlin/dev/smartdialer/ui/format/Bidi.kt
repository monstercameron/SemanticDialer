package dev.smartdialer.ui.format

// Unicode directional isolates. They are invisible and keep a piece of text from being reordered
// by the sentence around it. They are for display only: never dial, store, compare, copy or search
// text that has been through these functions.

private const val LEFT_TO_RIGHT_ISOLATE = '⁦'
private const val FIRST_STRONG_ISOLATE = '⁨'
private const val POP_ISOLATE = '⁩'

/** Marks, embeddings, overrides and isolates. */
internal fun isDirectionControl(char: Char): Boolean =
    char == '؜' || char in '‎'..'‏' || char in '‪'..'‮' || char in '⁦'..'⁩'

/**
 * [text] as one left-to-right piece, also inside right-to-left text. For phone numbers, clock
 * lengths and codes. Direction controls already in [text] are removed. Empty text stays empty.
 */
fun isolateLtr(text: String): String {
    val plain = text.filterNot(::isDirectionControl)
    return if (plain.isEmpty()) "" else "$LEFT_TO_RIGHT_ISOLATE$plain$POP_ISOLATE"
}

/**
 * [text] as one piece that keeps its own direction. For names and other text from the user or the
 * phone that is put inside a sentence. Isolates already in [text] are removed, so that it cannot
 * end this one early. Empty text stays empty.
 */
fun isolate(text: String): String {
    val plain = text.filterNot { it in '⁦'..'⁩' }
    return if (plain.isEmpty()) "" else "$FIRST_STRONG_ISOLATE$plain$POP_ISOLATE"
}
