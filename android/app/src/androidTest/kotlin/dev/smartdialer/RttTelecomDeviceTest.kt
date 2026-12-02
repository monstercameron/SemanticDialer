package dev.smartdialer

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ContextWrapper
import android.content.Intent
import android.telecom.Call
import android.telecom.Connection
import android.telecom.PhoneAccount
import android.telecom.TelecomManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.smartdialer.PhoneDevice.callOf
import dev.smartdialer.PhoneDevice.onMain
import dev.smartdialer.PhoneDevice.send
import dev.smartdialer.PhoneDevice.waitForState
import dev.smartdialer.PhoneDevice.waitUntil
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.feature.settings.home.HearingScreen
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.RttProblem
import dev.smartdialer.phone.LiveCalls
import dev.smartdialer.phone.callId
import dev.smartdialer.settings.AndroidHearingPhone
import dev.smartdialer.testing.TestCall
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * C-023. Telecom negotiates and supplies both ends of the text channel. An image that strips
 * the account or remote-party RTT capability skips negotiation. TTY checks the settings handoff
 * and missing-handler path with a recording context since the external settings UI is device-owned.
 */
@RunWith(AndroidJUnit4::class)
class RttTelecomDeviceTest {
    private var network: TestNetwork? = null

    @After
    fun cleanUp() {
        network?.close()
    }

    @Test
    fun aDeclinedUpgradeCanBeRetriedAndTextSurvivesSwitchingCalls() {
        val (connection, id) = rttCall()
        onMain { connection.refuseRtt = true }
        send(id, CallAction.RequestRtt)
        waitUntil("the remote refusal") { session(id)?.problem == RttProblem.Declined }
        assertFalse(checkNotNull(session(id)).active)
        onMain { connection.refuseRtt = false }

        send(id, CallAction.RequestRtt)
        // Publishing PROPERTY_IS_RTT can make Telecom deliver the pipes again through onStartRtt.
        awaitChannel(connection, id)
        exchange(connection, id, "hello from dialer", "hello from remote")
        val beforeSwap = checkNotNull(session(id)).lines

        answered(SECOND)
        waitForState(FIRST, CallState.Holding)
        send(callOf(SECOND).id, CallAction.Swap)
        waitForState(FIRST, CallState.Active)
        waitUntil("the original RTT session to be active") { session(id)?.active == true }
        assertEquals(beforeSwap, checkNotNull(session(id)).lines)
        exchange(connection, id, "dialer again", "remote again")
    }

    @Test
    fun anIncomingUpgradeCanBeDeclinedAndThenAccepted() {
        val (connection, id) = rttCall()
        onMain { connection.sendRemoteRttRequest() }
        waitUntil("the remote upgrade offer") { session(id)?.request != null }
        send(id, CallAction.AnswerRttRequest(false))
        waitUntil("the refusal to reach the connection") { "respondRtt:false" in connection.events }
        assertFalse(checkNotNull(session(id)).active)

        onMain { connection.sendRemoteRttRequest() }
        waitUntil("the new remote upgrade offer") { session(id)?.request != null }
        send(id, CallAction.AnswerRttRequest(true))
        waitUntil("the acceptance to reach the connection") { "respondRtt:true" in connection.events }
        awaitChannel(connection, id)
        exchange(connection, id, "accepted here", "accepted there")
    }

    @Test
    fun ttySettingsFallsBackAndReportsWhenNeitherScreenCanOpen() {
        PhoneDevice.requireDialer()
        val actions = mutableListOf<String?>()
        var bothMissing = false
        val context = object : ContextWrapper(PhoneDevice.context) {
            override fun startActivity(intent: Intent) {
                actions += intent.action
                if (bothMissing || intent.action == TelecomManager.ACTION_SHOW_CALL_ACCESSIBILITY_SETTINGS) {
                    throw ActivityNotFoundException()
                }
                assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
            }
        }
        val hearing = AndroidHearingPhone(context)
        val expected = listOf(
            TelecomManager.ACTION_SHOW_CALL_ACCESSIBILITY_SETTINGS,
            TelecomManager.ACTION_SHOW_CALL_SETTINGS,
        )

        assertTrue(hearing.open(HearingScreen.CallAccessibility))
        assertEquals(expected, actions.toList())
        bothMissing = true
        actions.clear()
        assertFalse(hearing.open(HearingScreen.CallAccessibility))
        assertEquals(expected, actions.toList())
    }

    private fun rttCall(): Pair<TestCall, CallId> {
        PhoneDevice.requireTestCalls(Manifest.permission.READ_PHONE_STATE)
        val fixture = TestNetwork(rtt = true, isolated = true).also { network = it }
        val telecom = checkNotNull(PhoneDevice.context.getSystemService(TelecomManager::class.java))
        assumeTrue(
            "Telecom did not grant RTT on the fixture account.",
            telecom.getPhoneAccount(fixture.account)?.hasCapabilities(PhoneAccount.CAPABILITY_RTT) == true,
        )
        val connection = answered(FIRST)
        val id = callOf(FIRST).id
        val rawRtt = onMain {
            LiveCalls.calls.single { callId(it.key) == id }.details.can(
                Call.Details.CAPABILITY_REMOTE_PARTY_SUPPORTS_RTT,
            )
        }
        assumeTrue("Telecom withheld the connection's remote-party RTT capability.", rawRtt)
        assertTrue("The app must offer RTT on this active call.", checkNotNull(session(id)).canRequest)
        return connection to id
    }

    private fun answered(number: String): TestCall {
        val connection = checkNotNull(network).ring(number)
        waitForState(number, CallState.Ringing)
        send(callOf(number).id, CallAction.Answer)
        waitForState(number, CallState.Active)
        return connection
    }

    private fun awaitChannel(connection: TestCall, id: CallId) {
        waitUntil("the ConnectionService to accept RTT") { connection.rttStream != null }
        assertTrue(
            "The fixture must publish the active RTT property to Telecom.",
            onMain { connection.connectionProperties and Connection.PROPERTY_IS_RTT != 0 },
        )
        waitUntil("Telecom to open the app's real-time text channel") { session(id)?.active == true }
    }

    private fun session(id: CallId) = LiveCalls.board.rtt.value[id]

    private fun exchange(connection: TestCall, id: CallId, mine: String, theirs: String) {
        val stream = checkNotNull(connection.rttStream)
        send(id, CallAction.TypeRtt("$mine\n"))
        val read = StringBuilder()
        waitUntil("the other side to read the dialer's text") {
            stream.readImmediately()?.let(read::append)
            read.endsWith("\n")
        }
        assertEquals("$mine\n", read.toString())
        stream.write("$theirs\n")
        waitUntil("the dialer to read the other side's text") {
            session(id)?.lines?.any { !it.mine && it.text == theirs } == true
        }
        assertTrue(checkNotNull(session(id)).lines.any { it.mine && it.text == mine })
    }

    private companion object {
        const val FIRST = "+12025550169"
        const val SECOND = "+12025550160"
    }
}
