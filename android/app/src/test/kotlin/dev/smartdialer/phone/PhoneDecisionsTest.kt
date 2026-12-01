package dev.smartdialer.phone

import android.telecom.DisconnectCause
import android.telecom.TelecomManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Missed calls, SIM choice, setup questions and failed calls. */
class PhoneDecisionsTest {
    @Test
    fun theMissedCallCountDecidesWhetherAnythingIsShown() {
        assertEquals(MissedAlert.Clear, missedAlert(0, "5550134"))
        assertEquals(MissedAlert.Clear, missedAlert(-1, null))
        assertEquals(MissedAlert.Show(1, null), missedAlert(1, ""))
        assertEquals(MissedAlert.Show(3, "5550134"), missedAlert(3, "5550134"))
    }

    @Test
    fun everyMissedCallerKeepsANumberAndOnlyItsOwnRows() {
        // Newest first, as the call log is read.
        val unseen = listOf(
            MissedRow(4, "5550134", 400),
            MissedRow(3, "5550177", 300),
            MissedRow(2, null, 200),
            MissedRow(1, "5550134", 100),
        )
        val callers = missedCallers(unseen, MissedAlert.Show(4, "5550134"), now = 999)
        assertEquals(
            listOf(
                MissedCaller("5550134", 2, listOf(4L, 1L), 400),
                MissedCaller("5550177", 1, listOf(3L), 300),
                MissedCaller(null, 1, listOf(2L), 200),
            ),
            callers,
        )
        assertEquals(3, callers.map { it.tag }.toSet().size)
    }

    @Test
    fun withoutTheCallLogNothingCanBeMarkedAsSeen() {
        for (unseen in listOf(null, emptyList<MissedRow>())) {
            // The count may cover other callers, so it is not given to this number.
            assertEquals(
                listOf(MissedCaller("5550134", 1, emptyList(), 999)),
                missedCallers(unseen, MissedAlert.Show(3, "5550134"), now = 999),
            )
            assertEquals(
                listOf(MissedCaller(null, 3, emptyList(), 999)),
                missedCallers(unseen, MissedAlert.Show(3, null), now = 999),
            )
        }
    }

    @Test
    fun aNotificationGoesOnlyWhenItsCallsAreSeen() {
        val shown = listOf("5550134", "5550177", "unknown")
        val waiting = listOf(MissedRow(3, "5550177", 300), MissedRow(2, null, 200))
        assertEquals(listOf("5550134"), finishedTags(shown, waiting))
        assertEquals(shown, finishedTags(shown, emptyList()))
        // With no call log to check, Android's word is taken.
        assertEquals(shown, finishedTags(shown, null))
    }

    @Test
    fun aNumberIsShownOnlyWhenItsPresentationAllows() {
        assertEquals("5550134", shownNumber("5550134", TelecomManager.PRESENTATION_ALLOWED))
        assertNull(shownNumber("5550134", TelecomManager.PRESENTATION_RESTRICTED))
        assertNull(shownNumber("5550134", TelecomManager.PRESENTATION_UNKNOWN))
        assertNull(shownNumber("", TelecomManager.PRESENTATION_ALLOWED))
        assertNull(shownNumber(null, TelecomManager.PRESENTATION_ALLOWED))
    }

    @Test
    fun onlyAnOrdinaryNumberIsCalledBackWithOneTap() {
        assertTrue(safeToCallBack("5550134"))
        assertTrue(safeToCallBack("+1 (415) 555-0112"))
        assertFalse(safeToCallBack("*21*5550134#"))
        assertFalse(safeToCallBack("#31#5550134"))
        assertFalse(safeToCallBack("someone@example.test"))
        assertFalse(safeToCallBack("+"))
        assertFalse(safeToCallBack(""))
    }

    @Test
    fun suggestedSimsComeFirstAndNoneIsListedTwice() {
        val all = { listOf("x", "y") }
        assertEquals(listOf("b", "a"), accountChoices(listOf("b"), listOf("a", "b"), all))
        assertEquals(listOf("a"), accountChoices(emptyList(), listOf("a"), all))
        assertEquals(listOf("x", "y"), accountChoices(emptyList(), emptyList(), all))
    }

    private val fresh = SetupSituation(
        defaultDialer = true,
        busy = false,
        permissionsMissing = true,
        askedPermissions = false,
        fullScreenAllowed = false,
        explainedFullScreen = false,
    )

    @Test
    fun setupAsksOnceForEachThing() {
        assertEquals(SetupStep.AskPermissions, setupStep(fresh))
        val asked = fresh.copy(askedPermissions = true)
        assertEquals(SetupStep.ExplainFullScreen, setupStep(asked))
        assertNull(setupStep(asked.copy(explainedFullScreen = true)))
        assertNull(setupStep(fresh.copy(permissionsMissing = false, fullScreenAllowed = true)))
    }

    @Test
    fun setupNeverGetsInTheWay() {
        assertNull(setupStep(fresh.copy(busy = true)))
        assertNull(setupStep(fresh.copy(defaultDialer = false)))
    }

    @Test
    fun onlyAFailedCallSaysWhy() {
        assertEquals("No service", failureMessage(DisconnectCause.ERROR, "Error", "No service"))
        assertEquals("Busy", failureMessage(DisconnectCause.BUSY, "Busy", ""))
        assertNull(failureMessage(DisconnectCause.RESTRICTED, null, null))
        assertNull(failureMessage(DisconnectCause.LOCAL, "Ended", "Ended"))
        assertNull(failureMessage(DisconnectCause.REMOTE, "Ended", "Ended"))
    }
}
