package dev.smartdialer

import dev.smartdialer.ui.nav.Area
import dev.smartdialer.ui.nav.Page

/** A top-level destination of the bottom bar and the side rail. */
internal enum class Tab(val page: Page, val label: String) {
    Home(Page.Home, "Home"),
    Keypad(Page.Keypad, "Keypad"),
    Messages(Page.Messages, "Messages"),
}

/** What surrounds the current page in a window of a given size. */
internal data class ShellLayout(
    /** One page, or a list page followed by its detail page. */
    val panes: List<Page>,
    val rail: Boolean,
    val bar: Boolean,
    /** The highlighted destination, if the page belongs to one. */
    val tab: Tab?,
    /** Less than 480dp high. */
    val short: Boolean,
)

// Android window size class breakpoints, in dp.
private const val MEDIUM_WIDTH = 600
private const val EXPANDED_WIDTH = 840
private const val MEDIUM_HEIGHT = 480

private val barPages = setOf(Page.Home, Page.Keypad, Page.Messages, Page.Recordings)

private fun tabOf(page: Page): Tab? = when (page) {
    Page.Home, Page.Search, Page.Contacts, Page.Contact, Page.History,
    Page.Portraits, Page.PortraitEditor, Page.ContactSound,
    -> Tab.Home

    Page.Keypad -> Tab.Keypad

    Page.Messages, Page.Message, Page.Recordings, Page.CallNotes -> Tab.Messages

    else -> null
}

/** List and detail pages shown side by side on expanded windows, as in the mockup. */
private fun pairOf(page: Page): Pair<Page, Page>? = when (page) {
    Page.Home, Page.History -> Page.Home to Page.History

    Page.Search -> Page.Search to Page.Contact

    Page.Contacts, Page.Contact -> Page.Contacts to Page.Contact

    Page.Portraits, Page.PortraitEditor -> Page.Portraits to Page.PortraitEditor

    Page.Messages, Page.Message -> Page.Messages to Page.Message

    Page.Recordings -> Page.Recordings to Page.CallNotes

    Page.Settings, Page.ScreeningSettings -> Page.Settings to Page.ScreeningSettings

    Page.Setup -> Page.Settings to Page.Setup

    Page.Blocking -> Page.Settings to Page.Blocking

    Page.Rule -> Page.Blocking to Page.Rule

    Page.TakeMessage -> Page.Settings to Page.TakeMessage

    Page.RecordingSettings -> Page.Settings to Page.RecordingSettings

    Page.OfflineData -> Page.Settings to Page.OfflineData

    Page.Gestures -> Page.Settings to Page.Gestures

    Page.Appearance -> Page.Settings to Page.Appearance

    Page.Sounds -> Page.Settings to Page.Sounds

    Page.Ringtones -> Page.Sounds to Page.Ringtones

    Page.Vibration -> Page.Sounds to Page.Vibration

    Page.VibrationEditor -> Page.Vibration to Page.VibrationEditor

    Page.ContactSound -> Page.Contact to Page.ContactSound

    Page.Places -> Page.Settings to Page.Places

    Page.PlaceEditor -> Page.Places to Page.PlaceEditor

    Page.RecordingRules -> Page.Settings to Page.RecordingRules

    Page.InCall, Page.LiveTranscript -> Page.InCall to Page.LiveTranscript

    Page.AfterCall -> Page.AfterCall to Page.CallNotes

    Page.Keypad, Page.CallNotes, Page.Incoming, Page.IncomingPortrait,
    Page.Screening, Page.InCallKeypad, Page.TwoCalls,
    -> null
}

internal fun layoutFor(page: Page, widthDp: Float, heightDp: Float, endedCallHasNotes: Boolean): ShellLayout {
    val calling = page.area == Area.Calls
    // A call that left nothing behind has no notes to put beside it.
    val alone = page == Page.AfterCall && !endedCallHasNotes
    val short = heightDp < MEDIUM_HEIGHT
    // Android's default: bottom bar when width or height is compact, otherwise a rail.
    val rail = !calling && widthDp >= MEDIUM_WIDTH && !short
    // Call screens need height for two panes; on short windows they use two columns instead.
    val pair = if (widthDp >= EXPANDED_WIDTH && !(calling && short) && !alone) pairOf(page) else null
    return ShellLayout(
        panes = pair?.toList() ?: listOf(page),
        rail = rail,
        bar = !calling && !rail && page in barPages,
        tab = tabOf(page),
        short = short,
    )
}
