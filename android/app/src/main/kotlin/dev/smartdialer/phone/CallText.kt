package dev.smartdialer.phone

import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.Connection
import android.telecom.DisconnectCause
import android.telecom.TelecomManager
import dev.smartdialer.feature.calls.AudioRoute
import dev.smartdialer.feature.calls.RouteKind
import dev.smartdialer.ui.data.Regions

// What the real call screen says and decides, from the numbers Android reports. Plain functions, so
// they can be tested without a phone.

internal const val HIDDEN_NUMBER = "Hidden number"
internal const val CONFERENCE_CALL = "Conference call"

/** The [number] to show for a call, or null when its [presentation] does not allow showing one. */
internal fun shownNumber(number: String?, presentation: Int): String? =
    number?.takeIf { presentation == TelecomManager.PRESENTATION_ALLOWED && it.isNotBlank() }

/** The index of the call that needs attention first, or null when there is none. */
internal fun frontIndex(states: List<Int>): Int? {
    val order = listOf(
        listOf(Call.STATE_RINGING),
        listOf(Call.STATE_DIALING, Call.STATE_CONNECTING, Call.STATE_SELECT_PHONE_ACCOUNT),
        listOf(Call.STATE_ACTIVE),
        listOf(Call.STATE_HOLDING),
    )
    for (wanted in order) {
        val found = states.indexOfFirst { it in wanted }
        if (found >= 0) return found
    }
    return if (states.isEmpty()) null else 0
}

internal fun isOver(state: Int): Boolean = state == Call.STATE_DISCONNECTING || state == Call.STATE_DISCONNECTED

/** A call length as the design writes it: 02:41. */
internal fun timer(seconds: Int): String =
    "${(seconds / 60).toString().padStart(2, '0')}:${(seconds % 60).toString().padStart(2, '0')}"

/** What the call in front is doing. [seconds] is null until it has connected. */
internal fun callStatus(state: Int, seconds: Int?): String = when (state) {
    Call.STATE_RINGING -> "Incoming call"
    Call.STATE_DIALING, Call.STATE_CONNECTING -> "Calling…"
    Call.STATE_ACTIVE -> seconds?.let(::timer) ?: "On call"
    Call.STATE_HOLDING -> withDetail("On hold", seconds?.let(::timer))
    Call.STATE_SELECT_PHONE_ACCOUNT -> "Choose a SIM"
    else -> "Ending call"
}

/**
 * What to say when a call ends because it failed, from Android's reason for it, or null for an
 * ordinary ending or when Android gives no words.
 */
internal fun failureMessage(code: Int, label: CharSequence?, description: CharSequence?): String? {
    val failed = code == DisconnectCause.ERROR || code == DisconnectCause.RESTRICTED ||
        code == DisconnectCause.BUSY
    if (!failed) return null
    return listOfNotNull(description, label).map { it.toString() }.firstOrNull { it.isNotBlank() }
}

/** What a call listed under the one in front is doing. */
internal fun listedStatus(state: Int, seconds: Int?): String =
    if (state == Call.STATE_ACTIVE) "Connected" else callStatus(state, seconds)

/** Joins a status and an optional detail such as the SIM's name. */
internal fun withDetail(text: String, detail: String?): String = if (detail == null) text else "$text · $detail"

/** Only what the carrier reported. Nothing is said when it did not check. */
internal fun verificationText(status: Int): String? = when (status) {
    Connection.VERIFICATION_STATUS_PASSED -> "Caller verified by carrier"
    Connection.VERIFICATION_STATUS_FAILED -> "Carrier check failed: the number may be faked"
    else -> null
}

/**
 * A region guess for a number written the North American way. Numbers from other countries can start
 * with the same digits as an area code, so anything with another country code gets no guess.
 */
internal fun regionGuess(number: String?): String? {
    if (number == null || !number.all { it.isDigit() || it in "+-() ." }) return null
    val digits = number.filter { it.isDigit() }
    val withCountry = digits.length == 11 && digits.startsWith("1")
    val northAmerican = if (number.startsWith("+")) withCountry else withCountry || digits.length == 10
    if (!northAmerican) return null
    return Regions.guessFromNumber(digits)?.let { "Number suggests ${Regions.name(it)}" }
}

/**
 * The name to draw a picture from. A hidden number and a conference name no one person, so their
 * picture is the neutral one of an unnamed person, not initials of those words.
 */
internal fun avatarName(caller: String): String =
    if (caller == HIDDEN_NUMBER || caller == CONFERENCE_CALL) "" else caller

/**
 * Whether Swap can bring another call forward. [otherHeld] is a second call on hold; a conference
 * can instead report that it swaps its own sides.
 */
internal fun canSwap(frontState: Int, otherHeld: Boolean, swapsConference: Boolean): Boolean =
    swapsConference || (otherHeld && (frontState == Call.STATE_ACTIVE || frontState == Call.STATE_HOLDING))

private val ROUTES = listOf(
    CallAudioState.ROUTE_EARPIECE to RouteKind.Phone,
    CallAudioState.ROUTE_WIRED_HEADSET to RouteKind.Wired,
    CallAudioState.ROUTE_SPEAKER to RouteKind.Speaker,
    CallAudioState.ROUTE_BLUETOOTH to RouteKind.Bluetooth,
)

/** The audio outputs the phone reports. Bluetooth device names would need a permission. */
internal fun audioRoutes(supportedMask: Int, current: Int): List<AudioRoute> =
    ROUTES.filter { (route, _) -> supportedMask and route != 0 }.map { (route, kind) ->
        val label = when (kind) {
            RouteKind.Phone -> "Phone"
            RouteKind.Wired -> "Wired headset"
            RouteKind.Speaker -> "Speaker"
            RouteKind.Bluetooth -> "Bluetooth"
        }
        AudioRoute(kind, label, selected = route == current)
    }

internal fun routeOf(kind: RouteKind): Int = ROUTES.first { it.second == kind }.first

/** Where the Speaker button goes: to the speaker, or back to the output used before it. */
internal fun speakerToggle(current: Int?, before: Int?, supportedMask: Int): Int = when {
    current != CallAudioState.ROUTE_SPEAKER -> CallAudioState.ROUTE_SPEAKER
    before != null && supportedMask and before != 0 -> before
    else -> CallAudioState.ROUTE_WIRED_OR_EARPIECE
}
