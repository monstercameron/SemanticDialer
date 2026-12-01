package dev.smartdialer.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Only a fresh press of Answer on a notification of this process answers a call. */
class AnswerRequestsTest {
    private var made = 0
    private val tickets = CallButtonTickets { "ticket-${++made}" }

    private fun pressed(key: Int, ticket: String?) = ScreenRequest(
        action = CallActivity.ACTION_ANSWER,
        key = key,
        ticket = ticket,
        fromHistory = false,
        recreated = false,
    )

    @Test
    fun aPressAnswersItsCallOnceOnly() {
        val press = pressed(7, tickets.ticketFor(7))

        assertEquals(7, callToAnswer(press, tickets))
        // The same intent again: delivered twice, replayed, or read again.
        assertNull(callToAnswer(press, tickets))
    }

    @Test
    fun aRecreatedScreenAndOneFromTheRecentsListNeverAnswer() {
        val press = pressed(7, tickets.ticketFor(7))

        assertNull(callToAnswer(press.copy(recreated = true), tickets))
        assertNull(callToAnswer(press.copy(fromHistory = true), tickets))
        // Neither used the button up.
        assertEquals(7, callToAnswer(press, tickets))
    }

    @Test
    fun openingTheScreenNeverAnswers() {
        // The full-screen intent, the notification's body and the app's own openings carry no action,
        // whatever extras an earlier intent left behind.
        val opened = pressed(7, tickets.ticketFor(7)).copy(action = null)

        assertNull(callToAnswer(opened, tickets))
        assertNull(callToAnswer(opened.copy(action = "android.intent.action.MAIN"), tickets))
    }

    @Test
    fun anIntentWithoutThisProcesssTicketIsStale() {
        // A button left over from an earlier process, which made its own tickets.
        assertNull(callToAnswer(pressed(7, "from-before"), tickets))
        tickets.ticketFor(7)
        assertNull(callToAnswer(pressed(7, "from-before"), tickets))
        assertNull(callToAnswer(pressed(7, null), tickets))
    }

    @Test
    fun aTicketBelongsToOneCall() {
        val first = tickets.ticketFor(1)
        val second = tickets.ticketFor(2)

        assertNotEquals(first, second)
        assertNull(callToAnswer(pressed(2, first), tickets))
        assertEquals(1, callToAnswer(pressed(1, first), tickets))
    }

    @Test
    fun screenRequiresItsOwnFreshTicketForTheSameCall() {
        val answer = tickets.ticketFor(1)
        val screens = CallButtonTickets { "screen-${++made}" }
        val press = pressed(1, screens.ticketFor(1)).copy(action = CallActivity.ACTION_SCREEN)

        assertNull(callToScreen(press.copy(ticket = answer), screens))
        assertNull(callToScreen(press.copy(key = 2), screens))
        assertNull(callToScreen(press.copy(fromHistory = true), screens))
        assertNull(callToScreen(press.copy(recreated = true), screens))
        assertNull(callToAnswer(press.copy(action = CallActivity.ACTION_ANSWER), tickets))
        assertEquals(1, callToScreen(press, screens))
        assertNull(callToScreen(press, screens))
    }

    @Test
    fun aRepostedNotificationKeepsItsButtonAndAGoneCallLosesIt() {
        val ticket = tickets.ticketFor(1)
        assertEquals(ticket, tickets.ticketFor(1))

        tickets.revoke(1)
        assertNull(callToAnswer(pressed(1, ticket), tickets))

        val again = tickets.ticketFor(1)
        tickets.clear()
        assertNull(callToAnswer(pressed(1, again), tickets))
    }
}
