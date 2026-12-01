// Android's account of the calls, as plain values, turned into the model the call screens use.
// Plain functions, so they are tested without a phone.

package dev.smartdialer.phone

import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.Connection
import android.telecom.DisconnectCause
import android.telephony.TelephonyManager
import dev.smartdialer.model.AudioRoute
import dev.smartdialer.model.AudioRouteId
import dev.smartdialer.model.AudioRouteKind
import dev.smartdialer.model.CallAbility
import dev.smartdialer.model.CallAudio
import dev.smartdialer.model.CallBearer
import dev.smartdialer.model.CallDirection
import dev.smartdialer.model.CallEnd
import dev.smartdialer.model.CallEndReason
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.CallerVerification
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.SimId
import dev.smartdialer.platform.telecom.screening.EmergencyStanding
import java.time.Instant

/** What Android says about one call, as its own numbers. Calls name each other by key. */
internal data class RawCall(
    val key: Int,
    val state: Int,
    val number: String? = null,
    val presentation: Int = 0,
    val incoming: Boolean = true,
    /** `Call.Details.getCallCapabilities`. */
    val capabilities: Int = 0,
    /** `Call.Details.getCallProperties`. */
    val properties: Int = 0,
    /** In wall-clock milliseconds, or 0 before the call connects. */
    val connectedAt: Long = 0,
    val sim: SimId? = null,
    val simChoices: List<SimId> = emptyList(),
    val verification: Int = 0,
    val parent: Int? = null,
    val children: List<Int> = emptyList(),
    val conferenceable: List<Int> = emptyList(),
    val bearer: CallBearer = CallBearer.Unknown,
    /** The call's one decision about emergency callbacks, beside what [properties] mark. */
    val emergency: EmergencyStanding = EmergencyStanding.RuledOut,
)

private const val EMERGENCY_PROPERTIES =
    Call.Details.PROPERTY_EMERGENCY_CALLBACK_MODE or Call.Details.PROPERTY_NETWORK_IDENTIFIED_EMERGENCY_CALL

private const val ID_PREFIX = "live:"

/** The app's id of the call with this key. */
internal fun callId(key: Int): CallId = CallId("$ID_PREFIX$key")

/** The key of the call with this id, or null for an id that [callId] did not make. */
internal fun callKey(id: CallId): Int? =
    id.value.takeIf { it.startsWith(ID_PREFIX) }?.removePrefix(ID_PREFIX)?.toIntOrNull()

private val ABILITIES = listOf(
    Call.Details.CAPABILITY_HOLD to CallAbility.Hold,
    Call.Details.CAPABILITY_MERGE_CONFERENCE to CallAbility.Merge,
    Call.Details.CAPABILITY_SWAP_CONFERENCE to CallAbility.SwapConference,
    Call.Details.CAPABILITY_SEPARATE_FROM_CONFERENCE to CallAbility.SeparateFromConference,
    Call.Details.CAPABILITY_RESPOND_VIA_TEXT to CallAbility.RespondWithText,
)

internal fun callState(state: Int): CallState = when (state) {
    Call.STATE_RINGING, Call.STATE_SIMULATED_RINGING -> CallState.Ringing

    Call.STATE_SELECT_PHONE_ACCOUNT -> CallState.ChoosingSim

    Call.STATE_ACTIVE -> CallState.Active

    Call.STATE_HOLDING -> CallState.Holding

    Call.STATE_DISCONNECTING -> CallState.Disconnecting

    Call.STATE_DISCONNECTED -> CallState.Disconnected

    // Dialing, connecting, or not yet anything else.
    else -> CallState.Dialing
}

/** Only what the carrier reported. */
internal fun callerVerification(status: Int): CallerVerification = when (status) {
    Connection.VERIFICATION_STATUS_PASSED -> CallerVerification.Passed
    Connection.VERIFICATION_STATUS_FAILED -> CallerVerification.Failed
    else -> CallerVerification.NotChecked
}

internal fun phoneCall(raw: RawCall): PhoneCall {
    val number = shownNumber(raw.number, raw.presentation)
    val conference = raw.children.isNotEmpty() || raw.properties and Call.Details.PROPERTY_CONFERENCE != 0
    val marked = raw.properties and EMERGENCY_PROPERTIES != 0
    return PhoneCall(
        id = callId(raw.key),
        party = number?.let { Party.Known(PhoneNumber(it)) } ?: Party.Hidden,
        state = callState(raw.state),
        direction = if (raw.incoming) CallDirection.Incoming else CallDirection.Outgoing,
        abilities = ABILITIES.filter { (bit, _) -> raw.capabilities and bit != 0 }.map { it.second }.toSet(),
        connectedAt = raw.connectedAt.takeIf { it > 0 }?.let(Instant::ofEpochMilli),
        sim = raw.sim,
        simChoices = raw.simChoices,
        verification = callerVerification(raw.verification),
        isConference = conference,
        parent = raw.parent?.let(::callId),
        children = raw.children.map(::callId),
        mergeableWith = raw.conferenceable.map(::callId),
        emergencyCallback = marked || raw.emergency == EmergencyStanding.Possible,
        emergencyUndecided = !marked && raw.emergency == EmergencyStanding.Undecided,
        bearer = raw.bearer,
    )
}

/**
 * The network that carries a call: Wi-Fi when the call is marked so, else the voice network of its
 * SIM ([voiceNetwork], one of `TelephonyManager`'s network types, or null when not known). An account
 * that is no SIM has none.
 */
internal fun callBearer(properties: Int, voiceNetwork: Int?): CallBearer {
    if (properties and Call.Details.PROPERTY_WIFI != 0) return CallBearer.WifiCalling
    return when (voiceNetwork) {
        TelephonyManager.NETWORK_TYPE_IWLAN -> CallBearer.WifiCalling

        TelephonyManager.NETWORK_TYPE_LTE -> CallBearer.Lte

        TelephonyManager.NETWORK_TYPE_NR -> CallBearer.Nr

        TelephonyManager.NETWORK_TYPE_UMTS,
        TelephonyManager.NETWORK_TYPE_HSDPA,
        TelephonyManager.NETWORK_TYPE_HSUPA,
        TelephonyManager.NETWORK_TYPE_HSPA,
        TelephonyManager.NETWORK_TYPE_HSPAP,
        TelephonyManager.NETWORK_TYPE_TD_SCDMA,
        TelephonyManager.NETWORK_TYPE_EVDO_0,
        TelephonyManager.NETWORK_TYPE_EVDO_A,
        TelephonyManager.NETWORK_TYPE_EVDO_B,
        TelephonyManager.NETWORK_TYPE_EHRPD,
        -> CallBearer.ThirdGeneration

        TelephonyManager.NETWORK_TYPE_GPRS,
        TelephonyManager.NETWORK_TYPE_EDGE,
        TelephonyManager.NETWORK_TYPE_GSM,
        TelephonyManager.NETWORK_TYPE_CDMA,
        TelephonyManager.NETWORK_TYPE_1xRTT,
        -> CallBearer.SecondGeneration

        else -> CallBearer.Unknown
    }
}

/** How a call ended, from Android's disconnect cause. */
internal fun callEnd(code: Int, label: CharSequence?, description: CharSequence?): CallEnd {
    val reason = when (code) {
        DisconnectCause.LOCAL, DisconnectCause.CANCELED -> CallEndReason.Local
        DisconnectCause.REMOTE -> CallEndReason.Remote
        DisconnectCause.MISSED -> CallEndReason.Missed
        DisconnectCause.REJECTED -> CallEndReason.Rejected
        DisconnectCause.BUSY -> CallEndReason.Busy
        DisconnectCause.RESTRICTED -> CallEndReason.Restricted
        DisconnectCause.ERROR -> CallEndReason.Error
        else -> CallEndReason.Other
    }
    return CallEnd(reason, failureMessage(code, label, description))
}

// CallAudioState is deprecated from Android 14, but it also covers Android 13.
@Suppress("DEPRECATION")
private val ROUTES = listOf(
    CallAudioState.ROUTE_EARPIECE to AudioRouteKind.Earpiece,
    CallAudioState.ROUTE_WIRED_HEADSET to AudioRouteKind.WiredHeadset,
    CallAudioState.ROUTE_SPEAKER to AudioRouteKind.Speaker,
    CallAudioState.ROUTE_BLUETOOTH to AudioRouteKind.Bluetooth,
)

private fun routeId(kind: AudioRouteKind) = AudioRouteId("$ID_PREFIX${kind.name}")

/**
 * The outputs Android reports. Bluetooth device names would need a permission; the address of the
 * device in use ([bluetooth]) does not, and tells two headsets apart.
 */
@Suppress("DEPRECATION")
internal fun callAudio(muted: Boolean, current: Int, supportedMask: Int, bluetooth: String? = null): CallAudio {
    val available = ROUTES.filter { (route, _) -> supportedMask and route != 0 }
        .map { (_, kind) -> AudioRoute(routeId(kind), kind) }
    val inUse = ROUTES.firstOrNull { it.first == current }?.second
    val device = bluetooth?.takeIf { current == CallAudioState.ROUTE_BLUETOOTH }
    return CallAudio(muted, available.firstOrNull { it.kind == inUse }, available, device)
}

/** Android's number for the output [id], or null for an id that names none. */
internal fun androidRoute(id: AudioRouteId): Int? = ROUTES.firstOrNull { routeId(it.second) == id }?.first
