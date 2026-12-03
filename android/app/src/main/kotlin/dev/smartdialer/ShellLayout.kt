package dev.smartdialer

import androidx.compose.ui.unit.IntRect
import dev.smartdialer.ui.fold.FoldSplit
import dev.smartdialer.ui.nav.Area
import dev.smartdialer.ui.nav.Page

/** A top-level destination of the bottom bar and the side rail. */
internal enum class Tab(val page: Page) {
    Home(Page.Home),
    Keypad(Page.Keypad),
    Messages(Page.Messages),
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

/** Call pages that place their own parts around a hinge. The shell keeps every other page on one side. */
private val hingePages = setOf(
    Page.Incoming,
    Page.IncomingPortrait,
    Page.InCall,
    Page.InCallKeypad,
    Page.TwoCalls,
    Page.LiveTranscript,
)

internal val Page.arrangesAroundHinge: Boolean get() = this in hingePages

/**
 * Where one or two panes go in an area of [width] by [height] pixels, counted from its left and top.
 * Without a hinge across the area, one pane fills it, and of two the list is [listWidth] wide at the
 * start with [gap] before the detail. With a hinge ([split]), two panes go on its two sides, and a
 * single pane on the larger one unless it [ownsHinge]. When a side is narrower or lower than
 * [smallest], both panes share the larger side.
 */
internal fun paneBounds(
    width: Int,
    height: Int,
    panes: Int,
    listWidth: Int,
    gap: Int,
    rightToLeft: Boolean = false,
    split: FoldSplit? = null,
    smallest: Int = 0,
    ownsHinge: Boolean = false,
): List<IntRect> {
    val whole = IntRect(0, 0, width, height)
    if (panes == 1) return listOf(if (split == null || ownsHinge) whole else split.larger)
    if (split != null && split.fits(smallest)) return listOf(split.start, split.end)
    val area = split?.larger ?: whole
    val list = (if (split == null) listWidth else (area.width - gap) / 2).coerceIn(0, area.width)
    val detail = (area.width - list - gap).coerceAtLeast(0)
    fun fromStart(offset: Int, size: Int): IntRect {
        val left = if (rightToLeft) area.right - offset - size else area.left + offset
        return IntRect(left, area.top, left + size, area.bottom)
    }
    return listOf(fromStart(0, list), fromStart(area.width - detail, detail))
}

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

    Page.CallNotes -> Page.Messages to Page.CallNotes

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

    Page.Keypad, Page.Incoming, Page.IncomingPortrait,
    Page.Screening, Page.InCallKeypad, Page.TwoCalls,
    -> null
}

internal fun layoutFor(page: Page, widthDp: Float, heightDp: Float, endedCallHasNotes: Boolean): ShellLayout {
    val calling = page.area == Area.Calls
    // A call that left nothing behind has no notes to put beside it.
    val alone = page == Page.AfterCall && !endedCallHasNotes
    val short = heightDp < MEDIUM_HEIGHT
    val wideLandscape = widthDp >= MEDIUM_WIDTH && widthDp > heightDp
    // Use a side rail on medium/expanded windows AND wide landscape phones so vertical space stays free.
    val rail = !calling && (widthDp >= MEDIUM_WIDTH && (!short || wideLandscape))
    // Show dual-pane on expanded screens and wide landscape phones (e.g. car-mounted landscape).
    val dualPane = widthDp >= EXPANDED_WIDTH || wideLandscape
    // Call screens need height for two panes; on short windows they use two columns instead.
    val pair = if (dualPane && !(calling && short) && !alone) pairOf(page) else null
    return ShellLayout(
        panes = pair?.toList() ?: listOf(page),
        rail = rail,
        bar = !calling && !rail && page in barPages,
        tab = tabOf(page),
        short = short,
    )
}
