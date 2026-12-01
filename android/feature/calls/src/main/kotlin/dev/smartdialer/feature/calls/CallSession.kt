package dev.smartdialer.feature.calls

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.smartdialer.ui.data.AppState
import dev.smartdialer.ui.data.Consent
import dev.smartdialer.ui.data.ConsentAction
import dev.smartdialer.ui.data.ConsentRule
import dev.smartdialer.ui.data.LocalAppState
import dev.smartdialer.ui.data.clock
import java.util.WeakHashMap

/** The invented caller used by the ringing and screening pages. */
internal const val UNKNOWN_CALLER = "(707) 555-0190"

internal fun isBareNumber(name: String): Boolean =
    name.firstOrNull()?.let { it == '(' || it == '+' || it.isDigit() } == true

internal enum class ConsentAnswer { Agreed, Told, Declined }

@Immutable
internal data class ConsentState(val answer: ConsentAnswer? = null, val stopped: Boolean = false)

@Immutable
internal data class EndedCall(val name: String, val recorded: Boolean)

internal enum class AudioOutput(val label: String, val detail: String? = null) {
    Phone("Phone"),
    Speaker("Speaker"),
    Car("Car audio", "Bluetooth"),
}

/** What lasts for the length of a simulated call, shared by the call pages. */
internal class CallSession {
    val consent = mutableStateMapOf<String, ConsentState>()
    var ended by mutableStateOf<EndedCall?>(null)

    var muted by mutableStateOf(false)
    var held by mutableStateOf(false)
    var noteOpen by mutableStateOf(false)
    var output by mutableStateOf(AudioOutput.Phone)
    var tones by mutableStateOf("")

    /** Lines typed to be spoken into the current call. */
    val spoken = mutableStateListOf<String>()
    var spokenFor by mutableStateOf<String?>(null)
    val screeningReplies = mutableStateListOf<String>()

    /** Notes for people who have no sample call record. */
    val looseNotes = mutableStateMapOf<String, String>()

    /** Set when screening hands a call back to ringing, so its consent answer stays. */
    var handedBack: String? = null

    /** Whom the assistant is talking to, and whether it is screening or taking a message. */
    var assisted by mutableStateOf(UNKNOWN_CALLER)
    var takingMessage by mutableStateOf(false)

    /** The assistant picks up a ringing call. */
    fun assist(name: String, takeMessage: Boolean) {
        start(name)
        assisted = name
        takingMessage = takeMessage
    }

    /** A different call starts: nothing carries over, and consent has to be sought again. */
    fun start(name: String) {
        if (handedBack != name) forgetConsent(name)
        handedBack = null
        ended = null
        resetControls()
    }

    /** Ending clears consent and remembers whether anything was recorded. */
    fun end(name: String, recorded: Boolean) {
        forgetConsent(name)
        handedBack = null
        ended = EndedCall(name, recorded)
        resetControls()
    }

    private fun forgetConsent(name: String) {
        consent.keys.filter { it.startsWith("$name|") }.forEach { consent.remove(it) }
    }

    private fun resetControls() {
        muted = false
        held = false
        noteOpen = false
        output = AudioOutput.Phone
        tones = ""
        spoken.clear()
        spokenFor = null
        screeningReplies.clear()
    }
}

// AppState has no place for live call state, so it is kept here, one per AppState.
private val sessions = WeakHashMap<AppState, CallSession>()

@Composable
internal fun rememberCallSession(): CallSession {
    val app = LocalAppState.current
    return remember(app) { sessions.getOrPut(app) { CallSession() } }
}

/** What recording may do on this call, and what has been answered so far. */
internal class Recording(
    private val app: AppState,
    private val session: CallSession,
    val name: String,
) {
    val decision: Consent = app.places.evaluate(name)

    // Recording without telling anyone is only ever possible when every side looks one-party.
    val action: ConsentAction =
        if (decision.action == ConsentAction.Quiet && decision.level != ConsentRule.One) ConsentAction.Ask
        else decision.action

    // Moving, or learning another region, changes the key, so consent is sought again.
    private val key = listOf(
        name, app.places.hereId.orEmpty(), decision.sides.joinToString(",") { it.regionCode.orEmpty() }, action.name,
    ).joinToString("|")

    val state: ConsentState get() = session.consent[key] ?: ConsentState()
    val allowed: Boolean get() = action != ConsentAction.Off
    val consented: Boolean
        get() = action == ConsentAction.Quiet ||
            state.answer == ConsentAnswer.Agreed || state.answer == ConsentAnswer.Told
    val recording: Boolean get() = allowed && consented && !state.stopped
    val asking: Boolean get() = !consented && allowed && state.answer != ConsentAnswer.Declined

    fun setStopped(stopped: Boolean) {
        session.consent[key] = state.copy(stopped = stopped)
    }

    fun askAgain() {
        session.consent[key] = state.copy(answer = null)
    }

    fun decline() {
        session.consent[key] = state.copy(answer = ConsentAnswer.Declined)
    }

    /** Stores a yes or a given notice, and notes it on the sample call record if there is one. */
    fun answer(answer: ConsentAnswer, outcome: String, atSeconds: Int = 161) {
        session.consent[key] = ConsentState(answer)
        note(outcome, atSeconds)
    }

    private fun note(outcome: String, atSeconds: Int) {
        app.calls.forName(name)?.let { it.consent = "$outcome at ${clock(atSeconds)}" }
    }

    fun end() {
        if (action == ConsentAction.Quiet && recording) {
            note("Recorded with no notice (every side listed one-party)", 161)
        }
        session.end(name, recorded = allowed && consented)
    }
}
