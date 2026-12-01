package dev.smartdialer.phone

import android.telecom.Call
import dev.smartdialer.platform.telecom.screening.EmergencyStanding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallAlertsTest {
    @Test
    fun destructiveButtonsCannotFollowAReusedKeyAndAreConsumedOnce() {
        val key = 7
        var serial = 0
        val before = mapOf(key to NotificationActionTickets { "old-${++serial}" })
        val after = mapOf(key to NotificationActionTickets { "new-${++serial}" })
        val tests = listOf(
            NotificationAction.Decline to Call.STATE_RINGING,
            NotificationAction.HangUp to Call.STATE_ACTIVE,
        )
        for ((action, state) in tests) {
            val stale = before.getValue(key).ticketFor(action)
            val current = after.getValue(key)
            val expired = current.ticketFor(action)

            assertFalse(current.redeem(action, stale, state))
            assertFalse(current.redeem(action, null, state))
            assertFalse(current.redeem(action, expired, Call.STATE_DISCONNECTED))
            assertFalse(current.redeem(action, expired, state))
            val fresh = current.ticketFor(action)
            assertTrue(current.redeem(action, fresh, state))
            assertFalse(current.redeem(action, fresh, state))
        }
    }

    private val inUse = ScreenSituation(callScreenShown = false, interactive = true, locked = false)
    private val asleep = ScreenSituation(callScreenShown = false, interactive = false, locked = true)
    private val lockedButAwake = ScreenSituation(callScreenShown = false, interactive = true, locked = true)
    private val onCallScreen = ScreenSituation(callScreenShown = true, interactive = true, locked = false)

    private fun call(key: Int, state: Int) = CallSnapshot(key, state, "5550134")

    private val ringing = call(1, Call.STATE_RINGING)

    private fun plan(
        calls: List<CallSnapshot>,
        screen: ScreenSituation,
        previous: AlertPlan? = null,
        canAlert: Boolean = true,
    ) = planAlerts(calls, screen, previous, canAlert)

    private fun opens(screen: ScreenSituation, canAlert: Boolean = true) =
        mustOpenScreen(null, plan(listOf(ringing), screen, canAlert = canAlert), screen, canAlert)

    @Test
    fun onAPhoneInUseTheBannerAloneAnnouncesACall() {
        val plan = plan(listOf(ringing), inUse)
        assertEquals(IncomingAlert(ringing, loud = true), plan.incoming)
        assertNull(plan.ongoing)
        assertFalse(opens(inUse))
    }

    @Test
    fun aLockedOrSleepingPhoneAlwaysGetsTheCallScreen() {
        // Whatever the notification is allowed to do, since Do Not Disturb can still stop it.
        for (screen in listOf(asleep, lockedButAwake, inUse.copy(interactive = false))) {
            assertTrue(opens(screen))
            assertTrue(opens(screen, canAlert = false))
        }
        assertTrue(plan(listOf(ringing), asleep).incoming!!.loud)
    }

    @Test
    fun aCallerDoNotDisturbKeepsOutDoesNotOpenTheScreen() {
        val held = ringing.copy(held = true)
        for (screen in listOf(asleep, lockedButAwake, inUse)) {
            for (canAlert in listOf(true, false)) {
                val plan = plan(listOf(held), screen, canAlert = canAlert)
                assertFalse(mustOpenScreen(null, plan, screen, canAlert))
            }
        }
    }

    @Test
    fun theScreenOpensOnceACallTurnsOutToBeAPossibleEmergencyCallback() {
        val before = plan(listOf(ringing.copy(held = true)), asleep)
        val after = plan(listOf(ringing), asleep, before)
        assertTrue(mustOpenScreen(before, after, asleep, canAlert = true))
        assertFalse(mustOpenScreen(after, after, asleep, canAlert = true))
    }

    @Test
    fun onlyAnAnswerOfNoEmergencyOrNoneYetHoldsASuppressedCall() {
        assertTrue(heldByDoNotDisturb(true, EmergencyStanding.RuledOut))
        assertTrue(heldByDoNotDisturb(true, EmergencyStanding.Undecided))
        assertFalse(heldByDoNotDisturb(true, EmergencyStanding.Possible))
        for (standing in EmergencyStanding.entries) {
            // A caller let through, or a phone that does not say, opens the screen as ever.
            assertFalse(heldByDoNotDisturb(false, standing))
            assertFalse(heldByDoNotDisturb(null, standing))
        }
    }

    @Test
    fun aPortraitThatAsksForTheScreenOpensItOnAPhoneInUseOnceItIsKnown() {
        val before = plan(listOf(ringing), inUse)
        val known = plan(listOf(ringing.copy(fillsScreen = true)), inUse, before)
        assertTrue(mustOpenScreen(before, known, inUse, canAlert = true))
        // Once only: not again for the picture, and not after the user has left the screen.
        val again = plan(listOf(ringing.copy(fillsScreen = true, name = "Ada")), inUse, known)
        assertFalse(mustOpenScreen(known, again, inUse, canAlert = true))
        assertFalse(mustOpenScreen(known, known, onCallScreen, canAlert = true))
    }

    @Test
    fun aPortraitKnownFromTheStartOpensTheScreenAtOnce() {
        val first = plan(listOf(ringing.copy(fillsScreen = true)), inUse)
        assertTrue(mustOpenScreen(null, first, inUse, canAlert = true))
    }

    @Test
    fun doNotDisturbKeepsAPortraitFromTakingTheScreen() {
        val quiet = inUse.copy(doNotDisturb = true)
        val first = plan(listOf(ringing.copy(fillsScreen = true)), quiet)
        assertFalse(mustOpenScreen(null, first, quiet, canAlert = true))
        // A locked phone gets the call screen as ever.
        assertTrue(mustOpenScreen(null, first, asleep.copy(doNotDisturb = true), canAlert = true))
    }

    @Test
    fun theScreenIsOpenedOnlyOnceForACall() {
        val first = plan(listOf(ringing), asleep)
        assertFalse(mustOpenScreen(first, first, asleep, canAlert = true))
    }

    @Test
    fun noBannerDropsOverTheCallScreen() {
        assertFalse(plan(listOf(ringing), onCallScreen).incoming!!.loud)
        assertFalse(opens(onCallScreen, canAlert = false))
    }

    @Test
    fun theBannerGivesWayToTheScreenAndReturnsWhenTheUserLeavesIt() {
        val first = plan(listOf(ringing), inUse)
        val opened = plan(listOf(ringing), onCallScreen, first)
        assertFalse(opened.incoming!!.loud)
        assertTrue(plan(listOf(ringing), inUse, opened).incoming!!.loud)
    }

    @Test
    fun thePowerButtonDoesNotWakeThePhoneAgain() {
        val opened = plan(listOf(ringing), onCallScreen)
        val off = plan(listOf(ringing), asleep, opened)
        assertFalse(off.incoming!!.loud)
        assertFalse(plan(listOf(ringing), lockedButAwake, off).incoming!!.loud)
        assertFalse(mustOpenScreen(off, off, asleep, canAlert = true))
    }

    @Test
    fun unlockingAfterLeavingALockedRingingScreenBringsTheBannerBack() {
        val opened = plan(listOf(ringing), onCallScreen)
        val left = plan(listOf(ringing), lockedButAwake, opened)
        assertFalse(left.incoming!!.loud)
        val unlocked = plan(listOf(ringing), inUse, left)
        assertTrue(unlocked.incoming!!.loud)
        assertFalse(mustOpenScreen(left, unlocked, inUse, canAlert = true))
    }

    @Test
    fun aChannelThatCannotAlertIsNeverUsed() {
        val first = plan(listOf(ringing), inUse, canAlert = false)
        assertFalse(first.incoming!!.loud)
        assertTrue(opens(inUse, canAlert = false))
        // Leaving the screen on an unlocked phone keeps the notification on the quiet channel.
        val opened = plan(listOf(ringing), onCallScreen, first, canAlert = false)
        assertFalse(plan(listOf(ringing), inUse, opened, canAlert = false).incoming!!.loud)
    }

    @Test
    fun aChannelTurnedOffMidCallMovesTheNotification() {
        val first = plan(listOf(ringing), inUse)
        assertFalse(plan(listOf(ringing), inUse, first, canAlert = false).incoming!!.loud)
    }

    @Test
    fun aNewCallerIsAnnouncedAfresh() {
        val quiet = plan(listOf(ringing), onCallScreen)
        val next = call(2, Call.STATE_RINGING)
        assertTrue(plan(listOf(next), asleep, quiet).incoming!!.loud)
    }

    @Test
    fun aSecondCallRingsBesideTheOngoingOne() {
        val active = call(1, Call.STATE_ACTIVE)
        val waiting = call(2, Call.STATE_RINGING)
        val plan = plan(listOf(active, waiting), inUse)
        assertEquals(2, plan.incoming!!.call.key)
        assertEquals(OngoingAlert(active, OngoingStatus.Active), plan.ongoing)
    }

    @Test
    fun theOngoingNotificationFollowsTheCall() {
        fun status(state: Int) = plan(listOf(call(1, state)), inUse).ongoing?.status
        assertEquals(OngoingStatus.ChooseSim, status(Call.STATE_SELECT_PHONE_ACCOUNT))
        assertEquals(OngoingStatus.Calling, status(Call.STATE_DIALING))
        assertEquals(OngoingStatus.Calling, status(Call.STATE_CONNECTING))
        assertEquals(OngoingStatus.Active, status(Call.STATE_ACTIVE))
        assertEquals(OngoingStatus.OnHold, status(Call.STATE_HOLDING))
        assertNull(status(Call.STATE_DISCONNECTING))
        assertNull(status(Call.STATE_DISCONNECTED))
        val two = listOf(call(1, Call.STATE_HOLDING), call(2, Call.STATE_ACTIVE))
        assertEquals(2, plan(two, inUse).ongoing!!.call.key)
    }

    @Test
    fun nothingStaysUpWithoutCalls() {
        assertEquals(AlertPlan(), plan(emptyList(), inUse, plan(listOf(ringing), inUse)))
    }

    @Test
    fun aLateDeclineNeverEndsAnAnsweredCall() {
        assertTrue(stillApplies(NotificationAction.Decline, Call.STATE_RINGING))
        assertFalse(stillApplies(NotificationAction.Decline, Call.STATE_ACTIVE))
        assertTrue(stillApplies(NotificationAction.HangUp, Call.STATE_ACTIVE))
        assertTrue(stillApplies(NotificationAction.HangUp, Call.STATE_DIALING))
        assertFalse(stillApplies(NotificationAction.HangUp, Call.STATE_RINGING))
        assertFalse(stillApplies(NotificationAction.HangUp, Call.STATE_DISCONNECTED))
    }
}
