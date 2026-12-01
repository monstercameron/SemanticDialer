package dev.smartdialer

import dev.smartdialer.storage.db.UnavailableReason
import dev.smartdialer.ui.nav.Page
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the screen about saved data that cannot be opened stands in place of the app. */
class SavedDataLostTest {
    private fun shows(
        reason: UnavailableReason? = UnavailableReason.KeyUnavailable,
        page: Page = Page.Home,
        calling: Boolean = false,
        preview: Boolean = false,
        dismissed: Boolean = false,
    ) = showsSavedDataLost(reason, page, calling, preview, dismissed)

    @Test
    fun itStandsInPlaceOfTheAppWhileSavedDataCannotBeOpened() {
        UnavailableReason.entries.forEach { assertTrue(it.name, shows(reason = it)) }
        assertFalse(shows(reason = null))
    }

    @Test
    fun itNeverStandsInTheWayOfDialingOrACall() {
        assertFalse(shows(page = Page.Keypad))
        assertFalse(shows(calling = true))
    }

    @Test
    fun itGivesWayOnceTheUserMovesOnAndLeavesPreviewsAlone() {
        assertFalse(shows(dismissed = true))
        assertFalse(shows(preview = true))
    }
}
