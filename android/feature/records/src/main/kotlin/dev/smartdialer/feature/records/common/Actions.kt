package dev.smartdialer.feature.records.common

import dev.smartdialer.domain.telecom.PlaceBlocker
import dev.smartdialer.domain.telecom.PlaceResult
import dev.smartdialer.domain.telecom.VoicemailResult
import dev.smartdialer.model.PhoneNumber
import kotlin.coroutines.cancellation.CancellationException

/** What became of something handed to Android. */
internal enum class ActionOutcome {
    Done,

    /** Nothing happened, because the page shows sample data. */
    Simulated,

    /** No app could take it, or Android refused. */
    Unavailable,
}

/** What the records pages ask of other apps. None of it sends or saves anything by itself. */
internal interface SystemActions {
    /** Puts [text] on the clipboard. */
    fun copy(label: String, text: String): ActionOutcome

    /** Offers [text] to the app the user picks. */
    fun share(title: String, text: String): ActionOutcome

    /** Opens a new calendar entry, filled in, for the user to save. */
    fun addToCalendar(title: String, description: String): ActionOutcome

    /** Opens the messaging app with a new text to [number]. */
    fun text(number: PhoneNumber): ActionOutcome
}

/** What a page tells the user after something they asked for. The UI words it. */
internal sealed interface Notice {
    data class CalendarPreview(val title: String) : Notice

    data object TextPreview : Notice

    data object VoicemailPreview : Notice

    data object NoMessagingApp : Notice

    data object NoCalendarApp : Notice

    data object ShareFailed : Notice

    data object NotDefaultDialer : Notice

    /** The call went out, but with the phone's choice of SIM, as the saved one could not be read. */
    data object SimUnknown : Notice

    data object NoCallPermission : Notice

    data object CallFailed : Notice

    data class VoicemailNotSetUp(val settingsOpened: Boolean) : Notice

    data object SaveFailed : Notice

    /** A voicemail's sound has been asked for from the app that provides it. */
    data object VoicemailFetching : Notice

    data object VoicemailNotDownloaded : Notice

    data object VoicemailGone : Notice

    data object VoicemailUnavailable : Notice

    data object VoicemailNotDeleted : Notice
}

/** The notice for a call that was not made, or null when it was. */
internal fun PlaceResult.notice(): Notice? = when (this) {
    is PlaceResult.Placed, PlaceResult.HandedToSystemDialer -> null
    is PlaceResult.NotAllowed -> blocker.notice()
    is PlaceResult.Failed -> Notice.CallFailed
}

internal fun VoicemailResult.notice(): Notice? = when (this) {
    VoicemailResult.Calling -> null
    is VoicemailResult.NotSetUp -> Notice.VoicemailNotSetUp(settingsOpened)
    is VoicemailResult.NotAllowed -> blocker.notice()
    VoicemailResult.Failed -> Notice.CallFailed
}

private fun PlaceBlocker.notice(): Notice = when (this) {
    PlaceBlocker.NotDefaultDialer -> Notice.NotDefaultDialer
    PlaceBlocker.NoPhonePermission -> Notice.NoCallPermission
}

/**
 * Runs a write. False when it threw, as one does when the data cannot be kept; nothing is then
 * saved, and the page must say so.
 */
internal suspend fun attempt(write: suspend () -> Unit): Boolean = try {
    write()
    true
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failed: Exception) {
    false
}
