// Debug builds only: the phone network, for the installed tests of the real in-call path.

package dev.smartdialer.testing

import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.telecom.CallAudioState
import android.telecom.Conference
import android.telecom.Connection
import android.telecom.ConnectionRequest
import android.telecom.ConnectionService
import android.telecom.DisconnectCause
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import android.view.Surface
import java.util.concurrent.CopyOnWriteArrayList

/** The extra of an invented call that carries its number. */
const val EXTRA_TEST_NUMBER = "dev.smartdialer.testing.NUMBER"

const val EXTRA_TEST_RTT = "dev.smartdialer.testing.RTT"

private const val HOLDING = Connection.CAPABILITY_SUPPORT_HOLD or Connection.CAPABILITY_HOLD or
    Connection.CAPABILITY_MUTE

/** What one invented call was asked to do, in order, for the tests to read. */
class TestCall(val number: String?, val account: PhoneAccountHandle?, val outgoing: Boolean = false) : Connection() {
    val events = CopyOnWriteArrayList<String>()

    @Volatile
    var rttStream: Connection.RttTextStream? = null
        private set

    @Volatile
    var muted: Boolean? = null
        private set

    var refuseRtt = false

    /** The video side, for a call that has video. */
    @Volatile
    var video: TestVideo? = null

    init {
        connectionCapabilities = HOLDING
        if (number != null) {
            setAddress(Uri.fromParts(PhoneAccount.SCHEME_TEL, number, null), TelecomManager.PRESENTATION_ALLOWED)
        }
    }

    override fun onAnswer(videoState: Int) {
        events += "answer"
        setActive()
    }

    override fun onAnswer() {
        events += "answer"
        setActive()
    }

    override fun onHold() {
        events += "hold"
        setOnHold()
    }

    override fun onUnhold() {
        events += "unhold"
        setActive()
    }

    override fun onReject() {
        events += "reject"
        end(DisconnectCause.REJECTED)
    }

    override fun onReject(replyMessage: String?) {
        events += "reply:$replyMessage"
        end(DisconnectCause.REJECTED)
    }

    override fun onPlayDtmfTone(c: Char) {
        events += "tone:$c"
    }

    override fun onStopDtmfTone() {
        events += "stopTone"
    }

    override fun onPostDialContinue(proceed: Boolean) {
        events += "postDial:$proceed"
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onCallAudioStateChanged(state: CallAudioState) {
        muted = state.isMuted
    }

    override fun onMuteStateChanged(isMuted: Boolean) {
        muted = isMuted
    }

    override fun onStartRtt(rttTextStream: Connection.RttTextStream) {
        events += "startRtt"
        if (refuseRtt) {
            sendRttInitiationFailure(Connection.RttModifyStatus.SESSION_MODIFY_REQUEST_REJECTED_BY_REMOTE)
        } else {
            acceptRtt(rttTextStream)
        }
    }

    override fun handleRttUpgradeResponse(rttTextStream: Connection.RttTextStream?) {
        events += "respondRtt:${rttTextStream != null}"
        if (rttTextStream != null) acceptRtt(rttTextStream)
    }

    private fun acceptRtt(stream: Connection.RttTextStream) {
        rttStream = stream
        // Telecom publishes the dialer's RttCall when this property changes.
        // The success callback alone does not set it on all Android releases.
        connectionProperties = connectionProperties or Connection.PROPERTY_IS_RTT
        sendRttInitiationSuccess()
    }

    override fun onStopRtt() {
        rttStream = null
        connectionProperties = connectionProperties and Connection.PROPERTY_IS_RTT.inv()
    }

    override fun onDisconnect() {
        events += "disconnect"
        end(DisconnectCause.LOCAL)
    }

    override fun onAbort() = end(DisconnectCause.CANCELED)

    fun end(cause: Int) {
        if (state == STATE_DISCONNECTED) return
        setDisconnected(DisconnectCause(cause))
        destroy()
    }
}

/** The pictures a video call was given to draw on, as Telecom passed them on. */
class TestVideo : Connection.VideoProvider() {
    /** Every camera named, in order; null is "none". */
    val cameras = CopyOnWriteArrayList<String?>()

    /** Every preview surface set, in order: true for a surface, false for none. */
    val previews = CopyOnWriteArrayList<Boolean>()

    /** Every display surface set, in order: true for a surface, false for none. */
    val displays = CopyOnWriteArrayList<Boolean>()

    override fun onSetCamera(cameraId: String?) {
        cameras += cameraId
    }

    override fun onSetPreviewSurface(surface: Surface?) {
        previews += surface != null
    }

    override fun onSetDisplaySurface(surface: Surface?) {
        displays += surface != null
    }

    override fun onSetDeviceOrientation(rotation: Int) = Unit

    override fun onSetZoom(value: Float) = Unit

    override fun onSendSessionModifyRequest(fromProfile: VideoProfile?, toProfile: VideoProfile?) = Unit

    override fun onSendSessionModifyResponse(responseProfile: VideoProfile?) = Unit

    override fun onRequestCameraCapabilities() = Unit

    override fun onRequestConnectionDataUsage() = Unit

    override fun onSetPauseImage(uri: Uri?) = Unit
}

/** Two invented calls joined. */
class TestConference(account: PhoneAccountHandle) : Conference(account) {
    val events = CopyOnWriteArrayList<String>()

    init {
        connectionCapabilities = HOLDING or Connection.CAPABILITY_MANAGE_CONFERENCE
        setActive()
    }

    /** Takes [call] out of the conference, as the other side does when a member leaves. */
    fun drop(call: TestCall) {
        removeConnection(call)
    }

    override fun onSeparate(connection: Connection) {
        events += "separate"
        removeConnection(connection)
    }

    override fun onDisconnect() {
        events += "disconnect"
        connections.toList().forEach { (it as? TestCall)?.end(DisconnectCause.LOCAL) }
        setDisconnected(DisconnectCause(DisconnectCause.LOCAL))
        destroy()
    }

    override fun onHold() {
        connections.forEach { it.setOnHold() }
        setOnHold()
    }

    override fun onUnhold() {
        connections.forEach { it.setActive() }
        setActive()
    }
}

/**
 * Stands in for the phone network (a true system boundary) while an installed test drives the real
 * in-call service. Only Android can bind it, and no account uses it until a test registers one, so a
 * debug build does nothing with it otherwise.
 */
class TestCallService : ConnectionService() {
    override fun onCreateIncomingConnection(account: PhoneAccountHandle?, request: ConnectionRequest): Connection {
        // Some Android versions hand the call's extras over still nested in their own bundle.
        val extras = request.extras.getBundle(TelecomManager.EXTRA_INCOMING_CALL_EXTRAS) ?: request.extras
        val call = TestCall(extras.getString(EXTRA_TEST_NUMBER), request.accountHandle ?: account)
        if (extras.getBoolean(EXTRA_TEST_RTT)) {
            call.connectionCapabilities = call.connectionCapabilities or Connection.CAPABILITY_REMOTE_PARTY_SUPPORTS_RTT
        }
        call.videoState = request.videoState
        call.setRinging()
        made += call
        return call
    }

    override fun onCreateOutgoingConnection(account: PhoneAccountHandle?, request: ConnectionRequest): Connection {
        val call = TestCall(request.address?.schemeSpecificPart, request.accountHandle ?: account, outgoing = true)
        call.videoState = request.videoState
        if (VideoProfile.isVideo(request.videoState)) {
            val provider = TestVideo()
            call.video = provider
            call.videoProvider = provider
        }
        call.setDialing()
        // The other person answers a moment later.
        Handler(Looper.getMainLooper()).postDelayed(
            { if (call.state == Connection.STATE_DIALING) call.setActive() },
            ANSWER_MILLIS,
        )
        made += call
        return call
    }

    override fun onConference(connection1: Connection, connection2: Connection) {
        val first = connection1 as? TestCall ?: return
        val second = connection2 as? TestCall ?: return
        val conference = TestConference(first.account ?: return)
        listOf(first, second).forEach {
            it.connectionCapabilities = it.connectionCapabilities or Connection.CAPABILITY_SEPARATE_FROM_CONFERENCE
            conference.addConnection(it)
        }
        addConference(conference)
        conferences += conference
    }

    companion object {
        private const val ANSWER_MILLIS = 300L

        /** Every call made since a test last forgot them. */
        val made = CopyOnWriteArrayList<TestCall>()
        val conferences = CopyOnWriteArrayList<TestConference>()

        /** Lets each of [calls] be merged with the other, which is what a network that can do so says. */
        fun allowMerge(first: TestCall, second: TestCall) {
            first.setConferenceableConnections(listOf(second))
            second.setConferenceableConnections(listOf(first))
        }

        /** Ends everything and forgets it. */
        fun reset() {
            conferences.forEach { runCatching { it.onDisconnect() } }
            made.forEach { runCatching { it.end(DisconnectCause.LOCAL) } }
            made.clear()
            conferences.clear()
        }
    }
}
