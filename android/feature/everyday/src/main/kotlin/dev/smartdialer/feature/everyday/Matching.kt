package dev.smartdialer.feature.everyday

import dev.smartdialer.ui.data.Contact
import java.text.Normalizer

internal data class DialKey(val digit: Char, val letters: String)

internal val DialKeys = listOf(
    DialKey('1', ""), DialKey('2', "ABC"), DialKey('3', "DEF"),
    DialKey('4', "GHI"), DialKey('5', "JKL"), DialKey('6', "MNO"),
    DialKey('7', "PQRS"), DialKey('8', "TUV"), DialKey('9', "WXYZ"),
    DialKey('*', ""), DialKey('0', "+"), DialKey('#', ""),
)

/** The digits that spell [word] on a phone keypad. Accents are ignored. */
private fun toDigits(word: String): String = buildString {
    Normalizer.normalize(word, Normalizer.Form.NFD).uppercase().forEach { c ->
        if (c.isDigit()) {
            append(c)
        } else if (c.isLetter()) {
            DialKeys.firstOrNull { c in it.letters }?.let { append(it.digit) }
        }
    }
}

/** T9 matching: the start of any word in the name, or any part of the number. */
internal fun matchContacts(typed: String, contacts: List<Contact>): List<Contact> {
    if (typed.isEmpty()) return emptyList()
    return contacts.filter { contact ->
        contact.name.split(' ', '-').any { toDigits(it).startsWith(typed) } ||
            contact.number.filter(Char::isDigit).contains(typed)
    }
}

/** The contact whose whole number was typed, with or without its leading country code. */
internal fun contactWithNumber(typed: String, contacts: List<Contact>): Contact? {
    val digits = typed.removePrefix("+").removePrefix("1")
    return contacts.firstOrNull { it.number.filter(Char::isDigit) == digits }
}
