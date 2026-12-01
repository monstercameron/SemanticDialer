package dev.smartdialer.platform.widget

import dev.smartdialer.domain.telecom.EmergencyNumbers
import dev.smartdialer.domain.telecom.OutgoingCallRouter
import dev.smartdialer.domain.telecom.OutgoingCallSystem
import dev.smartdialer.domain.telecom.PlaceBlocker
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.SimId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Nothing here dials: the phone is made up. */
class WidgetTapTest {
    private class FakePhone(var blocked: PlaceBlocker? = null, var accepts: Boolean = true) : OutgoingCallSystem {
        val called = mutableListOf<String>()
        val handed = mutableListOf<String>()

        override fun blocker() = blocked

        override fun sims() = emptySet<SimId>()

        override fun request(number: PhoneNumber, sim: SimId?): Boolean {
            if (accepts) called += number.raw
            return accepts
        }

        override fun openSystemDialer(number: PhoneNumber): Boolean {
            handed += number.raw
            return true
        }
    }

    private val phone = FakePhone()
    private val rows = mutableMapOf(1L to "5550100", 2L to "911", 3L to "*21*5550100#")
    private var locked = false
    private val router = OutgoingCallRouter(phone, EmergencyNumbers { it.raw == "911" })
    private val tap = WidgetTap({ locked }, { _, row -> rows[row] }, { router.place(it) })

    private fun entry(row: Long, number: String = rows.getValue(row)) =
        EntryRef(EntrySource.Recent, row, numberCheck(number))

    private val check = numberCheck("5550100")

    @Test
    fun aWellFormedRequestNamesAnEntry() {
        assertEquals(
            EntryRef(EntrySource.Favorite, 4, check),
            requestedEntry(ACTION_CALL_ENTRY, "Favorite", 4, check),
        )
    }

    @Test
    fun anythingElseIsNoRequest() {
        assertNull(requestedEntry(null, "Favorite", 4, check))
        assertNull(requestedEntry("android.intent.action.CALL", "Favorite", 4, check))
        assertNull(requestedEntry(ACTION_CALL_ENTRY, null, 4, check))
        assertNull(requestedEntry(ACTION_CALL_ENTRY, "Number", 4, check))
        assertNull(requestedEntry(ACTION_CALL_ENTRY, "Favorite", -1, check))
        assertNull(requestedEntry(ACTION_CALL_ENTRY, "Favorite", 4, null))
        assertNull(requestedEntry(ACTION_CALL_ENTRY, "Favorite", 4, "5550100"))
        assertNull(requestedEntry(ACTION_CALL_ENTRY, "Favorite", 4, "x".repeat(CHECK_LENGTH)))
    }

    @Test
    fun anEntryIsCalledThroughTheRouter() {
        assertEquals(TapOutcome.Done, tap.handle(entry(1)))
        assertEquals(listOf("5550100"), phone.called)
    }

    @Test
    fun noRequestAndALockedPhoneDoNothing() {
        assertEquals(TapOutcome.Ignored, tap.handle(null))
        locked = true
        assertEquals(TapOutcome.Ignored, tap.handle(entry(1)))
        assertTrue(phone.called.isEmpty() && phone.handed.isEmpty())
    }

    @Test
    fun onlyTheNumberThatWasShownIsCalled() {
        // The row now holds someone else, is gone, or the request was made up.
        assertEquals(TapOutcome.Changed, tap.handle(entry(1, "5550199")))
        assertEquals(TapOutcome.Changed, tap.handle(entry(9, "5550100")))
        assertTrue(phone.called.isEmpty())
    }

    @Test
    fun anUnreadableEntryIsNotCalled() {
        val broken = WidgetTap({ false }, { _, _ -> throw SecurityException() }, { router.place(it) })

        assertEquals(TapOutcome.Changed, broken.handle(entry(1)))
        assertTrue(phone.called.isEmpty())
    }

    @Test
    fun aCodeGoesToTheKeypadAndIsNotCalled() {
        assertEquals(TapOutcome.Keypad("*21*5550100#", KeypadReason.CheckFirst), tap.handle(entry(3)))
        assertTrue(phone.called.isEmpty())
    }

    @Test
    fun withoutTheRoleOrPermissionTheKeypadOpens() {
        phone.blocked = PlaceBlocker.NotDefaultDialer
        assertEquals(TapOutcome.Keypad("5550100", KeypadReason.NotDefaultDialer), tap.handle(entry(1)))
        phone.blocked = PlaceBlocker.NoPhonePermission
        assertEquals(TapOutcome.Keypad("5550100", KeypadReason.NoPhonePermission), tap.handle(entry(1)))
        assertTrue(phone.called.isEmpty())
    }

    @Test
    fun aRefusedCallIsSaid() {
        phone.accepts = false

        assertEquals(TapOutcome.Keypad("5550100", KeypadReason.Failed), tap.handle(entry(1)))
    }

    @Test
    fun anEmergencyNumberStillReachesAPhone() {
        phone.blocked = PlaceBlocker.NotDefaultDialer

        assertEquals(TapOutcome.Done, tap.handle(entry(2)))
        assertEquals(listOf("911"), phone.handed)
    }
}
