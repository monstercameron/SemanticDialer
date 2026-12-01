package dev.smartdialer.phone

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import androidx.compose.runtime.mutableStateListOf
import dev.smartdialer.model.CallAudio
import dev.smartdialer.model.CallEnd
import dev.smartdialer.model.CallId
import dev.smartdialer.model.Sim
import dev.smartdialer.platform.telecom.screening.CallEmergency
import dev.smartdialer.platform.telecom.screening.EmergencyStanding
import java.security.SecureRandom

/** How often the networks of the calls are looked at again. */
private const val NETWORK_MILLIS = 1_000L

/**
 * The calls Android has handed to this app: the one process-wide holder of its `Call` objects.
 * Everything about them reaches the screens through [board]. Nothing here is sample data.
 */
internal object LiveCalls {
    /** Compose state, so that the app's own screen can offer to return to a call. */
    val calls = mutableStateListOf<LiveCall>()
    var service: DialerInCallService? = null
        set(value) {
            if (field === value) return
            field = value
            accounts = value?.let(::AccountReader)
        }

    private var audio: CallAudioState? = null
    private var accounts: AccountReader? = null

    /** The Answer buttons that notifications have up now. */
    val answers = CallButtonTickets()

    /** The Screen buttons have their own tickets. */
    val screens = CallButtonTickets()

    /** Set by the call service: each call's one decision about emergency callbacks. */
    var emergencyOf: ((Call) -> CallEmergency?)? = null

    /** Told after anything about the calls changes, so that more than the screen can follow. */
    var onChanged: (() -> Unit)? = null

    /** Whether the real-call screen is in front. */
    var callScreenShown = false
        private set

    /** The live-call seam that the telecom gateway reads. */
    val board = LiveCallBoard(ServiceAudio)

    /** The audio output in use, or null before Android has said. */
    @Suppress("DEPRECATION")
    val route: Int? get() = audio?.route

    // Starts from a random number, so a button left over from an earlier process, even one that\n    // started in the same second, matches no call of this one (two processes agree on a key only\n    // by a chance of about one in a billion).
    private var lastKey = SecureRandom().nextInt(1 shl 30)

    fun newKey(): Int = ++lastKey

    fun byKey(key: Int): LiveCall? = calls.firstOrNull { it.key == key }

    /**
     * Whether it has been decided that the call [id] is, or may be, an emergency call or callback.
     * While that is still being looked into the answer is no, and `PhoneCall.emergencyUndecided`
     * says so. A call that is not here any more counts as no.
     */
    fun mayBeEmergency(id: CallId): Boolean {
        val live = calls.firstOrNull { callId(it.key) == id } ?: return false
        return live.emergency.standing == EmergencyStanding.Possible
    }

    /** The checks about [call] are done, on any thread: everything that asked looks again. */
    fun decided(call: LiveCall) {
        Handler(Looper.getMainLooper()).post { if (call in calls) changed() }
    }

    /** The voice network of the SIM behind [account], or null when it cannot be told. */
    fun voiceNetwork(account: PhoneAccountHandle): Int? = accounts?.voiceNetwork(account)

    private val handler by lazy { Handler(Looper.getMainLooper()) }

    // Android says nothing of a call when its voice moves to another network, so it is asked.
    private val watchNetworks = object : Runnable {
        override fun run() {
            if (calls.isEmpty()) return
            if (calls.map { it.bearer } != board.calls.value.map { it.bearer }) changed()
            handler.postDelayed(this, NETWORK_MILLIS)
        }
    }

    fun keyOf(call: Call?): Int? = call?.let { wanted -> calls.firstOrNull { it.call == wanted }?.key }

    fun changed() {
        publish()
        onChanged?.invoke()
    }

    /** Only the real-time text of a call changed, which neither notifications nor ringing show. */
    fun textChanged() = board.textChanged()

    /** The capabilities of the account behind [account], or 0 when it cannot be read. */
    fun accountCapabilities(account: PhoneAccountHandle): Int = accounts?.capabilities(account) ?: 0

    fun showingCallScreen(shown: Boolean) {
        callScreenShown = shown
        changed()
    }

    /** Calls that stand on their own. The members of a conference are reached through it. */
    val separate: List<LiveCall>
        get() = calls.filter { member -> member.call.parent == null || keyOf(member.call.parent) == null }

    fun add(call: Call): LiveCall = LiveCall(call) { emergencyOf?.invoke(it) }.also {
        // Before the call is shown to anyone, so that it is never shown as ordinary too early.
        it.lookAtEmergency()
        it.watch()
        calls.add(it)
        publish()
        handler.removeCallbacks(watchNetworks)
        handler.postDelayed(watchNetworks, NETWORK_MILLIS)
    }

    /** Lets go of [call], which Android has removed. [end] says how it ended, if known. */
    fun remove(call: Call, end: CallEnd?) {
        calls.filter { it.call == call }.forEach {
            it.forget()
            val id = callId(it.key)
            board.ended(id, end)
            calls.remove(it)
            answers.revoke(it.key)
            screens.revoke(it.key)
        }
        publish()
    }

    @Suppress("DEPRECATION")
    fun heard(state: CallAudioState) {
        audio = state
        changed()
    }

    fun clear() {
        if (calls.isNotEmpty()) handler.removeCallbacks(watchNetworks)
        calls.forEach { it.forget() }
        calls.clear()
        answers.clear()
        screens.clear()
        audio = null
        service = null
        publish()
    }

    @Suppress("DEPRECATION")
    private fun publish() {
        val reader = accounts
        calls.forEach {
            it.simChoices = if (it.state == Call.STATE_SELECT_PHONE_ACCOUNT && reader != null) {
                reader.choices(it.details)
            } else {
                emptyList()
            }
        }
        val heard = audio
        board.publish(
            calls.toList(),
            if (heard == null) {
                CallAudio()
            } else {
                val headset = heard.activeBluetoothDevice?.address
                callAudio(heard.isMuted, heard.route, heard.supportedRouteMask, headset)
            },
            named(reader),
        )
    }

    /** The labels of the accounts the calls use or offer. */
    private fun named(reader: AccountReader?): List<Sim> {
        if (reader == null) return emptyList()
        val offered = calls.flatMap { it.simChoices }.map { Sim(it.id, name = it.label) }
        val used = calls.mapNotNull { call -> call.details.accountHandle?.let(reader::subscription) }
        return (offered + used).distinctBy { it.id }
    }

    // CallAudioState and setAudioRoute are deprecated from Android 14, but they also cover Android 13.
    @Suppress("DEPRECATION")
    private object ServiceAudio : LiveAudio {
        override fun mute(muted: Boolean) = ask { it.setMuted(muted) }

        override fun route(androidRoute: Int) = ask { it.setAudioRoute(androidRoute) }

        // Allowed to the default phone app; a refusal is only reported.
        @SuppressLint("MissingPermission")
        override fun silenceRinger() = ask {
            // The app's own ringing first, and then whatever Android still plays.
            it.silenceRinging()
            checkNotNull(it.getSystemService(TelecomManager::class.java)).silenceRinger()
        }

        private fun ask(request: (DialerInCallService) -> Unit): Boolean {
            val bound = service ?: return false
            return try {
                request(bound)
                true
            } catch (refused: SecurityException) {
                false
            }
        }
    }
}
