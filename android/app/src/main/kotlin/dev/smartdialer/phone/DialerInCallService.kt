package dev.smartdialer.phone

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import android.util.Log
import android.widget.Toast
import dev.smartdialer.appGraph
import dev.smartdialer.platform.telecom.CallModule
import dev.smartdialer.platform.telecom.CallModuleOwner
import dev.smartdialer.platform.telecom.screening.CallEmergency
import dev.smartdialer.telecom.CallScreeningLink
import kotlinx.coroutines.MainScope

/**
 * Android binds this while the app is the default phone app and there is a call. Android only gives
 * the role to an app that has such a service, and then expects it to show every call and, as the
 * manifest declares, to ring for it. While bound, this also keeps the call notifications, the
 * screening, the gestures and the proximity screen lock in step with the calls.
 */
class DialerInCallService : InCallService() {
    private var notifications: CallNotifications? = null
    private var proximity: ProximityGuard? = null
    private val ringing by lazy { appGraph.ringing }
    private val callModule: CallModule get() = (application as CallModuleOwner).callModule
    private val screening = CallScreeningLink(
        module = { callModule },
        idOf = { call -> LiveCalls.keyOf(call)?.let(::callId) },
        silenceCall = { ringing.silence(it) },
        silenceRinger = { ringing.silence() },
        scope = { MainScope() },
    )

    // Unlocking changes what a ringing call needs, though nothing about the call has changed.
    private val unlocked = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = refresh()
    }

    override fun onCreate() {
        super.onCreate()
        notifications = CallNotifications(this)
        proximity = ProximityGuard(ProximityWakeLock(this))
        // Exported, because the lock screen sends this and is not the system's own process. It is a
        // protected broadcast, so other apps cannot send it.
        registerReceiver(unlocked, IntentFilter(Intent.ACTION_USER_PRESENT), RECEIVER_EXPORTED)
    }

    override fun onCallAdded(call: Call) {
        LiveCalls.service = this
        LiveCalls.emergencyOf = ::emergencyOf
        LiveCalls.onChanged = ::refresh
        val added = LiveCalls.add(call)
        // A call the assistant had when an earlier process ended rings the user again.
        appGraph.recoverStrandedCall()
        screening.callAdded(call)
        // After the call has begun to be handled, so that nothing here can hold it up.
        Handler(Looper.getMainLooper()).post {
            appGraph.recording.start()
            startAssistant()
        }
        // A ringing call is announced by its notification, which opens the screen when it should.
        if (added.state != Call.STATE_RINGING) showCall(this)
        refresh()
    }

    override fun onCallRemoved(call: Call) {
        val cause = call.details.disconnectCause
        screening.callRemoved(call)
        LiveCalls.remove(call, cause?.let { callEnd(it.code, it.label, it.description) })
        refresh()
        // The screen closes with the call, so a failure has to be said somewhere else.
        if (cause != null) {
            failureMessage(cause.code, cause.label, cause.description)?.let {
                Toast.makeText(this, it, Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onSilenceRinger() {
        silenceRinging()
    }

    /** Ends the noise of the ringing call, which goes on ringing. */
    fun silenceRinging() {
        ringing.silence()
        screening.silenced()
    }

    override fun onBringToForeground(showDialpad: Boolean) {
        LiveCalls.board.showCallScreen(showDialpad)
        showCall(this)
    }

    // Deprecated from Android 14, but it also covers Android 13, the oldest this app supports.
    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun onCallAudioStateChanged(audioState: CallAudioState) {
        LiveCalls.heard(audioState)
    }

    // Android also takes the calls away like this in the middle of one: for an emergency call, and
    // maybe for a car's own call screen while the phone is in car mode.
    override fun onUnbind(intent: Intent?): Boolean {
        // First, while Android still listens to this service.
        if (mustReturnMicrophone(LiveCalls.calls.map { it.state }, appGraph.assistantHoldsMicrophone())) {
            setMuted(false)
        }
        letGo()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        unregisterReceiver(unlocked)
        letGo()
        super.onDestroy()
    }

    /** Whether Android lets a new call be added to the ones there are now. */
    fun mayAddCall(): Boolean = canAddCall()

    private fun refresh() {
        appGraph.callActive.value = LiveCalls.calls.isNotEmpty()
        proximity?.update(LiveCalls.calls.map { it.state }, LiveCalls.route)
        // The service is in the foreground before it rings.
        val names = appGraph.callNames
        val looks = appGraph.callLooks
        notifications?.update(
            LiveCalls.separate.map { live ->
                live.snapshot(live.number?.let(names::nameOf), live.number?.let(looks::of)).copy(
                    canScreen = live.state == Call.STATE_RINGING && appGraph.offersScreening(callId(live.key)),
                )
            },
            LiveCalls.callScreenShown,
        )
        if (LiveCalls.calls.isEmpty()) appGraph.callPicturesGone()
        // A call the assistant is taking does not ring; should it fail to, the call rings again.
        val toRing = LiveCalls.separate.filterNot { appGraph.assistantHoldsRinging(callId(it.key)) }
        ringing.update(toRing.map { it.asRinging() })
    }

    // Without the assistant, calls ring and are answered as ever.
    @Suppress("TooGenericExceptionCaught")
    private fun startAssistant() {
        try {
            appGraph.assistant.start()
        } catch (failed: RuntimeException) {
            Log.w("SmartDialerAssistant", "The assistant could not start: ${failed.javaClass.simpleName}")
        }
    }

    // Null, which counts as "it may be", whenever it cannot be told.
    private fun emergencyOf(call: Call): CallEmergency? = try {
        callModule.emergencyOf(call)
    } catch (unknown: RuntimeException) {
        Log.w("SmartDialerCalls", "Emergency callbacks cannot be told apart: ${unknown.javaClass.simpleName}")
        null
    }

    /** Releases everything held for the calls. Safe to repeat. */
    private fun letGo() {
        LiveCalls.onChanged = null
        ringing.stopAll()
        screening.release()
        proximity?.stop()
        notifications?.clear()
        LiveCalls.clear()
        LiveCalls.emergencyOf = null
        appGraph.callNames.clear()
        appGraph.callPicturesGone()
        appGraph.assistantCallsGone()
        appGraph.callActive.value = false
    }

    internal companion object {

        fun showCall(context: Context) {
            context.startActivity(
                Intent(context, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}
