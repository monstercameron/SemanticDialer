// What came of asking the phone for something. Nothing in this module throws because a permission
// is missing: it says so with one of these.

package dev.smartdialer.androiddata

/** Why the phone's data cannot be used now. */
sealed interface UnavailableReason {
    /** [permission], by its manifest name, has not been granted. */
    data class PermissionMissing(val permission: String) : UnavailableReason

    /** Android did not answer, for example before the first unlock or on a device without telephony. */
    data object ProviderFailed : UnavailableReason
}

/** The answer to a read. */
sealed interface DataResult<out T> {
    data class Ready<out T>(val value: T) : DataResult<T>

    data class Unavailable(val reason: UnavailableReason) : DataResult<Nothing>
}

/** The value, or null when it is unavailable. */
fun <T> DataResult<T>.valueOrNull(): T? = (this as? DataResult.Ready)?.value

/** The same answer with [change] made to its value. */
inline fun <T, R> DataResult<T>.map(change: (T) -> R): DataResult<R> = when (this) {
    is DataResult.Ready -> DataResult.Ready(change(value))
    is DataResult.Unavailable -> this
}

/** The answer to a write. */
sealed interface WriteResult {
    /** It was done to [changed] rows, which is zero when there was nothing to change. */
    data class Done(val changed: Int) : WriteResult

    data class Unavailable(val reason: UnavailableReason) : WriteResult
}
