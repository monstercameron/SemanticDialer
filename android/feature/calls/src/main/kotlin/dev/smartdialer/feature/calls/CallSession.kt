package dev.smartdialer.feature.calls

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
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
import kotlinx.coroutines.delay
import java.util.WeakHashMap

/** The invented caller used by the ringing and screening pages. */
internal const val UNKNOWN_CALLER = "(707) 555-0190"

internal fun isBareNumber(name: String): Boolean =
    name.firstOrNull()?.let { it == '(' || it == '+' || it.isDigit() } == true

/** [told]: the notice was spoken to the end with the call still up. Nobody is asked to say yes. */
@Immutable
internal data class ConsentState(val told: Boolean = false, val stopped: Boolean = false)

/** How long the preview takes to act out the notice. */
internal const val NOTICE_PREVIEW_MILLIS = 4_000L

@Immutable
internal data class EndedCall(val name: String, val recorded: Boolean)

internal enum class AudioOutput(val kind: RouteKind, val label: String, val detail: String? = null) {
    Phone(RouteKind.Phone, "Phone"),
    Speaker(RouteKind.Speaker, "Speaker"),
    Car(RouteKind.Bluetooth, "Car audio", "Bluetooth"),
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

    /** Set when screening hands a call back to ringing, so what was settled about recording stays. */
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

    /** A different call starts: nothing carries over, and the notice has to be given again. */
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

/** What recording may do on this call, and whether the notice has been given. */
internal class Recording(
    private val app: AppState,
    private val session: CallSession,
    val name: String,
    /** The assistant is talking: its opening gives the notice, even where none would be needed. */
    private val assistant: Boolean = false,
) {
    val decision: Consent = app.places.evaluate(name)

    // Recording without telling anyone is only ever possible when every side looks one-party.
    val action: ConsentAction =
        if (decision.action == ConsentAction.Quiet && decision.level != ConsentRule.One) {
            ConsentAction.Announce
        } else {
            decision.action
        }

    // Moving, or learning another region, changes the key, so the notice is given again.
    val key = listOf(
        name,
        app.places.hereId.orEmpty(),
        decision.sides.joinToString(",") { it.regionCode.orEmpty() },
        action.name,
    ).joinToString("|")

    val state: ConsentState get() = session.consent[key] ?: ConsentState()

    // The assistant has to speak to the caller, so it cannot work on a phone that can't.
    val allowed: Boolean get() = action != ConsentAction.Off && (!assistant || app.places.canSpeakNotice)
    private val needsNotice: Boolean get() = assistant || action == ConsentAction.Announce

    /** Nothing stands in the way: the notice has been given, or none is needed. */
    val consented: Boolean get() = allowed && (state.told || !needsNotice)
    val recording: Boolean get() = consented && !state.stopped

    /** The app is speaking the notice. Nothing is recorded yet. */
    val telling: Boolean get() = allowed && needsNotice && !state.told && !state.stopped

    /** Stopping during the notice cancels it; resuming then starts it over. */
    fun setStopped(stopped: Boolean) {
        session.consent[key] = state.copy(stopped = stopped)
    }

    /**
     * The notice was spoken to the end and the call is still up, so recording starts. Notes that on
     * the sample call record if there is one. Does nothing if the call ended or it was cancelled.
     */
    fun finishNotice() {
        if (!telling) return
        session.consent[key] = state.copy(told = true)
        val given = when {
            !assistant -> "Notice given"
            session.takingMessage -> "Notice given before taking a message"
            else -> "Notice given while screening"
        }
        note("$given; they stayed on the line", atSeconds = if (assistant) 6 else 161)
    }

    private fun note(outcome: String, atSeconds: Int) {
        app.calls.forName(name)?.let { it.consent = "$outcome at ${clock(atSeconds)}" }
    }

    fun end() {
        if (recording && !state.told) {
            note("Recorded with no notice (every side listed one-party)", 161)
        }
        session.end(name, recorded = consented)
    }
}

/** The preview speaks nothing: a short wait stands in for the notice. Leaving the call cancels it. */
@Composable
internal fun NoticeEffect(recording: Recording) {
    LaunchedEffect(recording.key, recording.telling) {
        if (recording.telling) {
            delay(NOTICE_PREVIEW_MILLIS)
            recording.finishNotice()
        }
    }
}
