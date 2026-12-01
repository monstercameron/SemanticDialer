/*
 * Which SIM or calling account a call used, told so that another phone can recognise it. Android's
 * own name for an account holds only on the phone that gave it: the same small number can stand for
 * a different SIM elsewhere. Where a line cannot be told apart for certain it is matched to nothing.
 */
package dev.smartdialer.domain.export

import dev.smartdialer.domain.data.samePhone
import dev.smartdialer.model.PhoneNumber
import java.util.Locale

/** One line, as the phone that has it describes it. */
data class HistoryLine(
    /** The part of Android that runs the account, written as `package/class`. */
    val component: String,
    /** The account's id on the phone the call was made on. */
    val accountId: String,
    /** The line's own number; empty when not known. */
    val number: String = "",
    /** The account's name, usually the carrier's; empty when not known. */
    val label: String = "",
    /** The SIM slot, from 0; null when not known or not a SIM. */
    val slot: Int? = null,
)

/** The serial number printed on a SIM, which some Android versions use as the account's id. */
private val cardNumber = Regex("89[0-9]{16,20}[Ff]?")

private fun nameKey(label: String) = label.trim().lowercase(Locale.ROOT)

/**
 * The account of [here] that [line] stands for, or null when that cannot be told. In this order:
 *
 * 1. the one account with the line's number (of several, the one run by the same part of Android);
 * 2. the same account id, where it is a SIM's serial number;
 * 3. the one account with the same name, run by the same part of Android, where [all] the lines of
 *    the file hold no second one of that name.
 *
 * Two numbers that are both known and differ are never matched. A SIM slot decides nothing.
 */
fun matchLine(line: HistoryLine, all: Collection<HistoryLine>, here: List<HistoryLine>): HistoryLine? {
    fun agrees(account: HistoryLine) = line.number.isBlank() || account.number.isBlank() ||
        samePhone(PhoneNumber(line.number), PhoneNumber(account.number))

    val owners = here.filter { line.number.isNotBlank() && it.number.isNotBlank() && agrees(it) }
    if (owners.isNotEmpty()) return owners.singleOrNull() ?: owners.singleOrNull { it.component == line.component }

    val card = here.singleOrNull {
        cardNumber.matches(line.accountId) && it.component == line.component && it.accountId == line.accountId
    }
    if (card != null) return card.takeIf(::agrees)

    val name = nameKey(line.label)
    fun namesake(other: HistoryLine) = other.component == line.component && nameKey(other.label) == name
    if (name.isEmpty() || all.filter(::namesake).map { it.accountId }.distinct().size > 1) return null
    return here.singleOrNull(::namesake)?.takeIf(::agrees)
}
