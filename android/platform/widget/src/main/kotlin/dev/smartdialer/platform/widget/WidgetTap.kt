// What a tap on a widget entry may do. The home screen holds the intent behind the tap and can add
// to it, so nothing in it is trusted: it only points at an entry, whose number is read again here.

package dev.smartdialer.platform.widget

import dev.smartdialer.domain.telecom.PlaceBlocker
import dev.smartdialer.domain.telecom.PlaceResult
import dev.smartdialer.model.PhoneNumber

internal const val ACTION_CALL_ENTRY = "dev.smartdialer.platform.widget.action.CALL_ENTRY"
internal const val EXTRA_SOURCE = "dev.smartdialer.platform.widget.extra.SOURCE"
internal const val EXTRA_ROW = "dev.smartdialer.platform.widget.extra.ROW"
internal const val EXTRA_CHECK = "dev.smartdialer.platform.widget.extra.CHECK"

/** The entry an intent with these values asks for, or null when it is not a well-formed request. */
internal fun requestedEntry(action: String?, source: String?, row: Long, check: String?): EntryRef? {
    if (action != ACTION_CALL_ENTRY || row < 0) return null
    val from = EntrySource.entries.firstOrNull { it.name == source } ?: return null
    if (check == null || check.length != CHECK_LENGTH || check.any { it !in "0123456789abcdef" }) return null
    return EntryRef(from, row, check)
}

/** The number an entry holds now, or null when it is gone or may no longer be shown. May throw. */
internal fun interface EntryNumbers {
    fun numberOf(source: EntrySource, row: Long): String?
}

/** Why the user is shown the keypad instead of a call. */
internal enum class KeypadReason { CheckFirst, NotDefaultDialer, NoPhonePermission, Failed }

internal sealed interface TapOutcome {
    /** Nothing happens: the request is not one of ours, or the phone is locked. */
    data object Ignored : TapOutcome

    /** The entry is no longer what was shown, so nothing is called. */
    data object Changed : TapOutcome

    /** Android, or the phone's own phone app, has the number. */
    data object Done : TapOutcome

    /** [number] goes in front of the user, who can then call it. */
    data class Keypad(val number: String, val reason: KeypadReason) : TapOutcome
}

/**
 * [place] is the app's normal way to place a call, which keeps the emergency number rules: see
 * [dev.smartdialer.domain.telecom.OutgoingCallRouter].
 */
internal class WidgetTap(
    private val locked: () -> Boolean,
    private val numbers: EntryNumbers,
    private val place: (PhoneNumber) -> PlaceResult,
) {
    fun handle(entry: EntryRef?): TapOutcome {
        if (entry == null || locked()) return TapOutcome.Ignored
        val number = try {
            numbers.numberOf(entry.source, entry.row)
        } catch (unreadable: RuntimeException) {
            null
        }
        if (number == null || numberCheck(number) != entry.check) return TapOutcome.Changed
        if (!safeToCallFromOneTap(number)) return TapOutcome.Keypad(number, KeypadReason.CheckFirst)
        return when (val result = place(PhoneNumber(number))) {
            is PlaceResult.Placed, PlaceResult.HandedToSystemDialer -> TapOutcome.Done

            is PlaceResult.NotAllowed -> TapOutcome.Keypad(
                number,
                when (result.blocker) {
                    PlaceBlocker.NotDefaultDialer -> KeypadReason.NotDefaultDialer
                    PlaceBlocker.NoPhonePermission -> KeypadReason.NoPhonePermission
                },
            )

            is PlaceResult.Failed -> TapOutcome.Keypad(number, KeypadReason.Failed)
        }
    }
}
