package dev.smartdialer.ui.format

import dev.smartdialer.model.PhoneNumber

/**
 * Groups the digits of [format]'s number as is usual in the country [format] is given (two letters,
 * such as "US"), or returns null when it cannot.
 */
fun interface NumberGrouping {
    fun format(number: String, countryIso: String): String?
}

/** Phone numbers as the user reads them. Screens get one from `rememberPhoneNumberFormat()`. */
class PhoneNumberFormat(private val countryIso: String, private val grouping: NumberGrouping) {
    /**
     * [number] grouped for reading and isolated, so that it stays left to right inside right-to-left
     * text. Codes, internet addresses and anything else that is not a plain number are shown as
     * received. The digits are never changed: a grouping that would add, drop or alter one is
     * ignored.
     *
     * For display only. Dial and compare with [PhoneNumber] itself.
     */
    fun display(number: PhoneNumber): String {
        val received = number.raw.trim()
        val plain = PhoneNumber(received).normalized()
        if (!plain.raw.isPlainNumber()) return isolateLtr(received)
        val grouped = grouping.format(plain.raw, countryIso)?.takeIf { PhoneNumber(it).normalized() == plain }
        return isolateLtr(grouped ?: received)
    }

    private fun String.isPlainNumber(): Boolean {
        val digits = removePrefix("+")
        return digits.isNotEmpty() && digits.all { it in '0'..'9' }
    }
}
