package dev.smartdialer.phone

import android.telecom.Call
import android.telecom.CallAudioState
import dev.smartdialer.feature.sound.ring.Ringer
import dev.smartdialer.feature.sound.ring.RingingCall
import dev.smartdialer.model.CallId
import dev.smartdialer.ringing.CallRinging
import dev.smartdialer.ringing.RingingFacts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import org.w3c.dom.NodeList
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * What a watch, a car or a headset does to a call reaches the app only as a new state of the call or
 * of its audio. These follow such changes through what the app does with them.
 */
@Suppress("DEPRECATION")
@OptIn(ExperimentalCoroutinesApi::class)
class OutsideControlTest {
    private val inUse = ScreenSituation(callScreenShown = false, interactive = true, locked = false)

    private fun call(state: Int) = CallSnapshot(1, state, "5550134")

    private fun after(before: AlertPlan?, vararg states: Int) =
        planAlerts(states.map(::call), inUse, before, canAlert = true)

    @Test
    fun theNotificationsFollowACallAnsweredHeldAndEndedElsewhere() {
        val ringing = after(null, Call.STATE_RINGING)
        assertEquals(Foreground.Incoming, foregroundOf(ringing))

        val answered = after(ringing, Call.STATE_ACTIVE)
        assertNull(answered.incoming)
        assertEquals(OngoingStatus.Active, answered.ongoing?.status)

        val held = after(answered, Call.STATE_HOLDING)
        assertEquals(OngoingStatus.OnHold, held.ongoing?.status)

        assertEquals(AlertPlan(), after(held, Call.STATE_DISCONNECTED))
        // Declined elsewhere while it rang.
        assertEquals(AlertPlan(), after(ringing, Call.STATE_DISCONNECTED))
    }

    private class NotedRinger : Ringer {
        val done = mutableListOf<String>()

        override fun ring(call: RingingCall) {
            done += "ring"
        }

        override fun silence() {
            done += "silence"
        }

        override fun stop(call: CallId?) {
            done += "stop"
        }
    }

    private fun TestScope.ringing(ringer: Ringer) = CallRinging(
        ringer = { ringer },
        backup = { NotedRinger() },
        ready = {},
        scope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)),
        log = {},
    )

    private fun facts(state: Int) = RingingFacts(CallId("a"), state, emergencyCallback = { false })

    @Test
    fun ringingStopsWhenACallIsAnsweredOrDeclinedElsewhere() = runTest {
        listOf(Call.STATE_ACTIVE, Call.STATE_DISCONNECTING, Call.STATE_DISCONNECTED).forEach { state ->
            val ringer = NotedRinger()
            val ringing = ringing(ringer)
            ringing.update(listOf(facts(Call.STATE_RINGING)))
            ringing.update(listOf(facts(state)))
            assertEquals(listOf("ring", "stop"), ringer.done)
        }
    }

    @Test
    fun aCallSilencedElsewhereStaysQuiet() = runTest {
        val ringer = NotedRinger()
        val ringing = ringing(ringer)
        ringing.update(listOf(facts(Call.STATE_RINGING)))
        // As the service does when Android asks it to be quiet.
        ringing.silence()
        ringing.update(listOf(facts(Call.STATE_RINGING)))
        assertEquals(listOf("ring", "silence"), ringer.done)
    }

    @Test
    fun theScreenStaysOnWhileTheCarHasTheSoundAndGoesDarkAtTheEarAgain() {
        val lock = object : ScreenOffLock {
            override var held = false

            override fun hold() {
                held = true
            }

            override fun release(waitUntilAway: Boolean) {
                held = false
            }
        }
        val guard = ProximityGuard(lock)
        val talking = listOf(Call.STATE_ACTIVE)
        guard.update(talking, CallAudioState.ROUTE_EARPIECE)
        assertTrue(lock.held)
        guard.update(talking, CallAudioState.ROUTE_BLUETOOTH)
        assertFalse(lock.held)
        guard.update(talking, CallAudioState.ROUTE_EARPIECE)
        assertTrue(lock.held)
    }

    @Test
    fun theMicrophoneIsGivenBackOnlyWhenTheAssistantHasItAndACallGoesOn() {
        assertTrue(mustReturnMicrophone(listOf(Call.STATE_ACTIVE), assistantHoldsIt = true))
        assertTrue(mustReturnMicrophone(listOf(Call.STATE_DISCONNECTED, Call.STATE_HOLDING), assistantHoldsIt = true))
        // The user's own mute stays as it is.
        assertFalse(mustReturnMicrophone(listOf(Call.STATE_ACTIVE), assistantHoldsIt = false))
        // The ordinary end: no call, or only ones that are over.
        assertFalse(mustReturnMicrophone(emptyList(), assistantHoldsIt = true))
        assertFalse(mustReturnMicrophone(listOf(Call.STATE_DISCONNECTED), assistantHoldsIt = true))
    }

    /** Unit tests run in the module's directory. */
    private fun callServiceSettings(): Map<String, String> {
        val manifest = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File("src/main/AndroidManifest.xml"))
        fun NodeList.elements() = (0 until length).map { item(it) as Element }
        val service = manifest.getElementsByTagName("service").elements()
            .single { it.getAttribute("android:name") == ".phone.DialerInCallService" }
        return service.getElementsByTagName("meta-data").elements()
            .associate { it.getAttribute("android:name") to it.getAttribute("android:value") }
    }

    @Test
    fun theCallServiceClaimsNoCarScreenAndNoCallsOfOtherDevices() {
        // The phone app role forbids IN_CALL_SERVICE_CAR_MODE_UI.
        assertEquals(
            mapOf(
                "android.telecom.IN_CALL_SERVICE_UI" to "true",
                "android.telecom.IN_CALL_SERVICE_RINGING" to "true",
            ),
            callServiceSettings(),
        )
    }
}
