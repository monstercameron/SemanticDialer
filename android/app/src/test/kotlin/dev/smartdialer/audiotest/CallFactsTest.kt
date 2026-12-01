// What the app tells call audio about a call's configuration.

package dev.smartdialer.audiotest

import android.telecom.Call
import android.telecom.CallAudioState
import android.telephony.TelephonyManager
import dev.smartdialer.model.AudioRoute
import dev.smartdialer.model.AudioRouteId
import dev.smartdialer.model.AudioRouteKind
import dev.smartdialer.model.CallAudio
import dev.smartdialer.model.CallBearer
import dev.smartdialer.model.CallDirection
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.SimId
import dev.smartdialer.phone.callAudio
import dev.smartdialer.phone.callBearer
import dev.smartdialer.recording.audioCalls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CallFactsTest {
    @Test
    fun theNetworkIsWifiWhenTheCallSaysSoElseTheSimsVoiceNetwork() {
        assertEquals(
            CallBearer.WifiCalling,
            callBearer(Call.Details.PROPERTY_WIFI, TelephonyManager.NETWORK_TYPE_LTE),
        )
        assertEquals(CallBearer.WifiCalling, callBearer(0, TelephonyManager.NETWORK_TYPE_IWLAN))
        assertEquals(CallBearer.Lte, callBearer(0, TelephonyManager.NETWORK_TYPE_LTE))
        assertEquals(CallBearer.Nr, callBearer(0, TelephonyManager.NETWORK_TYPE_NR))
        assertEquals(CallBearer.ThirdGeneration, callBearer(0, TelephonyManager.NETWORK_TYPE_HSPA))
        assertEquals(CallBearer.SecondGeneration, callBearer(0, TelephonyManager.NETWORK_TYPE_GSM))
        assertEquals(CallBearer.Unknown, callBearer(0, TelephonyManager.NETWORK_TYPE_UNKNOWN))
        assertEquals(CallBearer.Unknown, callBearer(0, null))
    }

    @Test
    fun theBluetoothDeviceIsNamedOnlyWhileTheCallIsHeardOnIt() {
        val mask = CallAudioState.ROUTE_EARPIECE or CallAudioState.ROUTE_BLUETOOTH
        assertEquals("one", callAudio(false, CallAudioState.ROUTE_BLUETOOTH, mask, "one").device)
        assertNull(callAudio(false, CallAudioState.ROUTE_EARPIECE, mask, "one").device)
    }

    private fun call(id: String, sim: String?, bearer: CallBearer, parent: String? = null, children: Int = 0) =
        PhoneCall(
            id = CallId(id),
            party = Party.Hidden,
            state = CallState.Active,
            direction = CallDirection.Incoming,
            sim = sim?.let(::SimId),
            bearer = bearer,
            isConference = children > 0,
            parent = parent?.let(::CallId),
            children = List(children) { CallId("member-$it") },
        )

    @Test
    fun audioHearsTheSimNetworkAndDevice() {
        val heard = CallAudio(
            route = AudioRoute(AudioRouteId("b"), AudioRouteKind.Bluetooth),
            device = "headset",
        )
        val seen = audioCalls(listOf(call("a", "sim", CallBearer.Nr)), heard) { false }.single()
        assertEquals(listOf("sim", CallBearer.Nr, "headset"), listOf(seen.account, seen.bearer, seen.device))
    }

    @Test
    fun aConferenceOfDifferingCallsHasNoOneSimOrNetwork() {
        val calls = listOf(
            call("all", "sim", CallBearer.Lte, children = 2),
            call("member-0", "sim", CallBearer.Lte, parent = "all"),
            call("member-1", "other", CallBearer.WifiCalling, parent = "all"),
        )
        val seen = audioCalls(calls, CallAudio()) { false }.single()
        assertNull(seen.account)
        assertEquals(CallBearer.Unknown, seen.bearer)
    }
}
