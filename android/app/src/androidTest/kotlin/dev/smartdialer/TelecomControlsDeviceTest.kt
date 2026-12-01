package dev.smartdialer

import android.Manifest
import android.telecom.Call
import android.telecom.Connection
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.smartdialer.PhoneDevice.callOf
import dev.smartdialer.PhoneDevice.onMain
import dev.smartdialer.PhoneDevice.send
import dev.smartdialer.PhoneDevice.waitForState
import dev.smartdialer.PhoneDevice.waitUntil
import dev.smartdialer.domain.telecom.ActionResult
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.model.CallState
import dev.smartdialer.phone.LiveCalls
import dev.smartdialer.phone.callId
import dev.smartdialer.testing.TestCall
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * C-020. The same controller the call screen uses drives real Telecom. The test checks the reply
 * at the connection and skips this case where Telecom will not let the fixture handle the reply.
 * That keeps the reply inside the fixture. Carrier SMS delivery and tones are outside this test.
 */
@RunWith(AndroidJUnit4::class)
class TelecomControlsDeviceTest {
    private var network: TestNetwork? = null
    private val board get() = LiveCalls.board

    @Before
    fun connect() {
        PhoneDevice.requireTestCalls(Manifest.permission.READ_PHONE_STATE)
        network = TestNetwork(isolated = true)
    }

    @After
    fun cleanUp() {
        network?.close()
    }

    @Test
    fun decliningWithAReplyDeliversTheExactTextToTheConnection() {
        val connection = checkNotNull(network).ring(FIRST)
        waitForState(FIRST, CallState.Ringing)
        val id = callOf(FIRST).id
        onMain {
            connection.connectionCapabilities =
                connection.connectionCapabilities or Connection.CAPABILITY_RESPOND_VIA_TEXT or
                Connection.CAPABILITY_CAN_SEND_RESPONSE_VIA_CONNECTION
        }
        val raw = onMain { LiveCalls.calls.single { callId(it.key) == id }.call }
        val capable = runCatching {
            waitUntil("Telecom to offer text replies", seconds = 5) {
                onMain {
                    raw.details.can(Call.Details.CAPABILITY_RESPOND_VIA_TEXT or REPLY_THROUGH_CONNECTION)
                }
            }
        }
        assumeTrue("Telecom did not offer a text reply handled by this connection.", capable.isSuccess)

        val reply = "I’m in a meeting. Please call later."
        send(id, CallAction.RejectWithMessage(reply))

        waitUntil("the connection to receive the reply") { connection.events.any { it.startsWith("reply:") } }
        assertEquals(listOf("reply:$reply"), connection.events.toList())
        waitUntil("the declined call to end") { PhoneDevice.stateOf(FIRST) == null }
    }

    @Test
    fun theConnectionReceivesTonesAndBothPostDialDecisions() {
        val connection = answered(FIRST)
        val id = callOf(FIRST).id
        listOf('3', '#').forEach { key ->
            val previous = connection.events.count { it == "stopTone" }
            send(id, CallAction.Dtmf(key))
            waitUntil("the tone to stop") { connection.events.count { it == "stopTone" } == previous + 1 }
        }
        assertEquals(
            listOf("tone:3", "stopTone", "tone:#", "stopTone"),
            connection.events.filter { it.startsWith("tone:") || it == "stopTone" },
        )

        listOf("42#" to true, "56" to false).forEach { (remaining, proceed) ->
            onMain { connection.setPostDialWait(remaining) }
            waitUntil("Telecom to report the remaining sequence") {
                board.keypad.value[id]?.waitingToSend == remaining
            }
            send(id, CallAction.ContinuePostDial(proceed))
            waitUntil("the decision to reach the connection") { "postDial:$proceed" in connection.events }
            assertEquals(null, board.keypad.value[id]?.waitingToSend)
        }
        assertEquals(listOf("postDial:true", "postDial:false"), connection.events.filter { it.startsWith("postDial:") })
    }

    @Test
    fun muteFollowsObservedTelecomAudioAcrossASwitch() {
        val first = answered(FIRST)
        waitUntil("initial Telecom audio") { board.audio.value.available.isNotEmpty() }
        val initial = board.audio.value.muted
        try {
            setMute(!initial, first)
            answered(SECOND)
            waitForState(FIRST, CallState.Holding)
            send(callOf(SECOND).id, CallAction.Swap)
            waitForState(FIRST, CallState.Active)
            waitForState(SECOND, CallState.Holding)
            // Telecom can change the mute state during a switch. A fresh toggle still has
            // to make a round trip through Telecom on the now-active call.
            setMute(!board.audio.value.muted, first)
        } finally {
            if (PhoneDevice.calls().any { it.state == CallState.Active }) setMute(initial)
        }
    }

    private fun setMute(muted: Boolean, connection: TestCall? = null) {
        assertEquals(ActionResult.Requested, onMain { board.setMuted(muted) })
        waitUntil("Telecom to report muted=$muted") {
            board.audio.value.muted == muted && (connection == null || connection.muted == muted)
        }
    }

    private fun answered(number: String): TestCall {
        val call = checkNotNull(network).ring(number)
        waitForState(number, CallState.Ringing)
        send(callOf(number).id, CallAction.Answer)
        waitForState(number, CallState.Active)
        return call
    }

    private companion object {
        const val FIRST = "+12025550167"
        const val SECOND = "+12025550168"

        // Call.Details' framework-side bit. It differs from Connection's public capability bit.
        // Check the delivered bit so Telecom will not use its own SMS sender.
        const val REPLY_THROUGH_CONNECTION = 0x00200000
    }
}
