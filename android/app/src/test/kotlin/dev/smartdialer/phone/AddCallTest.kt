package dev.smartdialer.phone

import dev.smartdialer.model.CallDirection
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneCall
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AddCallTest {
    private fun call(id: String, state: CallState) = PhoneCall(CallId(id), Party.Hidden, state, CallDirection.Incoming)

    private val asked = CallId("a")

    @Test
    fun aCallIsAddedToAConnectedOrHeldCall() {
        assertTrue(mayAddCallTo(listOf(call("a", CallState.Active)), asked, androidAllows = true))
        assertTrue(mayAddCallTo(listOf(call("a", CallState.Holding)), asked, androidAllows = true))
    }

    @Test
    fun notWhenAndroidAllowsNoFurtherCall() {
        assertFalse(mayAddCallTo(listOf(call("a", CallState.Active)), asked, androidAllows = false))
    }

    @Test
    fun aCallThatHasGoneOrOnlyRingsGetsNone() {
        // The button's call ended and another took its place.
        assertFalse(mayAddCallTo(listOf(call("b", CallState.Active)), asked, androidAllows = true))
        for (state in listOf(CallState.Ringing, CallState.Dialing, CallState.Disconnected)) {
            assertFalse(mayAddCallTo(listOf(call("a", state)), asked, androidAllows = true))
        }
    }
}
