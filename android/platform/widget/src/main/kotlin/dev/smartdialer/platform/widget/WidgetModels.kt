// What the widgets show, worked out from what the phone holds. Plain code, tested on the computer.

package dev.smartdialer.platform.widget

import java.security.MessageDigest

/** The most favorites one widget holds; their pictures travel to the home screen together. */
internal const val MAX_FAVORITES = 24

/** The most lines the recent calls widget holds. */
internal const val MAX_RECENTS = 20

/** Which list of the phone an entry comes from. */
internal enum class EntrySource { Favorite, Recent }

/**
 * Points at one entry without holding its number: the [row] it is in, and a [check] that the row
 * still holds the number that was shown.
 */
internal data class EntryRef(val source: EntrySource, val row: Long, val check: String)

/** The length of a [numberCheck]. */
internal const val CHECK_LENGTH = 32

internal fun numberCheck(number: String): String = MessageDigest.getInstance("SHA-256")
    .digest(number.toByteArray())
    .take(CHECK_LENGTH / 2)
    .joinToString("") { "%02x".format(it.toInt() and 0xFF) }

/**
 * Whether one tap may call [number]. A caller's number can be faked, and codes with * or # can
 * change phone settings, so only an ordinary number qualifies; the others go to the keypad.
 */
internal fun safeToCallFromOneTap(number: String): Boolean =
    number.any { it in '0'..'9' } && number.all { it in '0'..'9' || it in "+-() ." }

/** What a tap on an entry will do, so that it can be said before it is done. */
internal enum class TapAction { Call, Keypad, None }

internal fun tapAction(number: String?, canCall: Boolean): TapAction = when {
    number == null -> TapAction.None
    canCall && safeToCallFromOneTap(number) -> TapAction.Call
    else -> TapAction.Keypad
}

/** One phone number of a favorite contact, as the contacts list it. */
internal data class FavoriteNumber(
    val row: Long,
    val contact: Long,
    val name: String?,
    val number: String,
    val superPrimary: Boolean = false,
    val primary: Boolean = false,
    val photo: String? = null,
)

internal data class FavoriteTile(
    val ref: EntryRef,
    val name: String,
    val number: String,
    val initial: String,
    val photo: String?,
)

/**
 * One tile for each contact in [numbers], keeping their order. A tap calls the contact's default
 * number, or else the first one listed, as the app's own favorites do.
 */
internal fun favoriteTiles(numbers: List<FavoriteNumber>): List<FavoriteTile> = numbers
    .filter { it.number.isNotBlank() }
    .groupBy { it.contact }
    .values
    .take(MAX_FAVORITES)
    .map { own ->
        val chosen = own.firstOrNull { it.superPrimary } ?: own.firstOrNull { it.primary } ?: own.first()
        val name = chosen.name?.takeIf { it.isNotBlank() }
        FavoriteTile(
            ref = EntryRef(EntrySource.Favorite, chosen.row, numberCheck(chosen.number)),
            name = name ?: chosen.number,
            number = chosen.number,
            initial = initialOf(name),
            photo = chosen.photo,
        )
    }

/** The first letter of [name], or # for someone without a name that starts with one. */
internal fun initialOf(name: String?): String {
    val text = name?.trim().orEmpty()
    if (text.isEmpty() || !Character.isLetter(text.codePointAt(0))) return "#"
    return String(Character.toChars(text.codePointAt(0))).uppercase()
}

internal enum class RecentKind { Incoming, Outgoing, Missed, Rejected, Blocked }

/** One row of the call log. [number] is null when it is withheld or unknown. */
internal data class LoggedCall(val row: Long, val number: String?, val kind: RecentKind, val time: Long)

/** One line of the recent calls: [count] calls in a row of one kind with one caller. */
internal data class RecentEntry(
    val row: Long,
    val name: String?,
    val number: String?,
    val kind: RecentKind,
    val time: Long,
    val count: Int,
) {
    /** Null for a hidden number, which cannot be called back. */
    val ref: EntryRef? get() = number?.let { EntryRef(EntrySource.Recent, row, numberCheck(it)) }
}

/**
 * The lines for [calls], which list the newest first. Calls that follow each other with the same
 * caller and kind share a line, which carries the newest one's row and time. [nameOf] is asked
 * once for each number.
 */
internal fun recentEntries(calls: List<LoggedCall>, nameOf: (String) -> String?): List<RecentEntry> {
    val runs = mutableListOf<MutableList<LoggedCall>>()
    for (call in calls) {
        val last = runs.lastOrNull()?.first()
        if (last != null && last.number == call.number && last.kind == call.kind) {
            runs.last().add(call)
        } else {
            if (runs.size == MAX_RECENTS) break
            runs.add(mutableListOf(call))
        }
    }
    val names = HashMap<String, String?>()
    return runs.map { run ->
        val newest = run.first()
        val name = newest.number?.let { number -> names.getOrPut(number) { nameOf(number) } }
        RecentEntry(newest.row, name, newest.number, newest.kind, newest.time, run.size)
    }
}

/** What a widget as a whole shows. */
internal sealed interface WidgetContent<out T> {
    /** On a lock screen: nothing about anyone. */
    data object Locked : WidgetContent<Nothing>

    data object NeedsPermission : WidgetContent<Nothing>

    /** The phone did not give the list. */
    data object Unavailable : WidgetContent<Nothing>

    data object Empty : WidgetContent<Nothing>

    data class Items<T>(val items: List<T>) : WidgetContent<T>
}

/**
 * [read] is only called when its answer may be shown. It gives null, or throws, when the phone does
 * not give the list.
 */
internal fun <T> widgetContent(onLockScreen: Boolean, permitted: Boolean, read: () -> List<T>?): WidgetContent<T> {
    if (onLockScreen) return WidgetContent.Locked
    if (!permitted) return WidgetContent.NeedsPermission
    val items = try {
        read()
    } catch (refused: SecurityException) {
        return WidgetContent.NeedsPermission
    } catch (failed: RuntimeException) {
        null
    }
    return when {
        items == null -> WidgetContent.Unavailable
        items.isEmpty() -> WidgetContent.Empty
        else -> WidgetContent.Items(items)
    }
}
