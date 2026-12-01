package dev.smartdialer.model

import java.time.Instant

/** What a live call is doing. Dialing includes connecting. */
enum class CallState { Ringing, ChoosingSim, Dialing, Active, Holding, Disconnecting, Disconnected }

/** Which side started a call. */
enum class CallDirection { Incoming, Outgoing }

/** Something Android currently allows on a call. It can change while the call lasts. */
enum class CallAbility { Hold, Merge, SwapConference, SeparateFromConference, RespondWithText }

/** Why a call ended. */
enum class CallEndReason { Local, Remote, Missed, Rejected, Busy, Restricted, Error, Other }

/** How a call ended. [systemMessage] is Android's own explanation of a failure, if it gave one. */
data class CallEnd(val reason: CallEndReason, val systemMessage: String? = null)

/** The network that carries a call's voice. A change of it changes how the call's sound travels. */
enum class CallBearer {
    /** Android did not say, or what it said cannot be understood. */
    Unknown,
    WifiCalling,

    /** Voice over 4G (VoLTE). */
    Lte,

    /** Voice over 5G. */
    Nr,
    ThirdGeneration,
    SecondGeneration,
}

/** A call that exists right now. */
data class PhoneCall(
    val id: CallId,
    /** A conference has no number of its own, so check [isConference] before showing this. */
    val party: Party,
    val state: CallState,
    val direction: CallDirection,
    val abilities: Set<CallAbility> = emptySet(),
    /** Null until the call connects. */
    val connectedAt: Instant? = null,
    val sim: SimId? = null,
    /** The SIMs offered while the state is [CallState.ChoosingSim], best first. */
    val simChoices: List<SimId> = emptyList(),
    val verification: CallerVerification = CallerVerification.NotChecked,
    val isConference: Boolean = false,
    /** The conference this call is part of. */
    val parent: CallId? = null,
    /** The calls inside this one, when it is a conference. */
    val children: List<CallId> = emptyList(),
    /** The calls this one can be merged with. */
    val mergeableWith: List<CallId> = emptyList(),
    /** The call is, or may be, an emergency call or a call back after one. */
    val emergencyCallback: Boolean = false,
    /** Set once the call is over. */
    val end: CallEnd? = null,
    val bearer: CallBearer = CallBearer.Unknown,
    /**
     * Whether [emergencyCallback] is still being looked into, which takes a moment after a call
     * arrives. Until this is false the app does nothing to this call of its own accord; it says
     * nothing about the other calls.
     */
    val emergencyUndecided: Boolean = false,
)

/** The kind of output a call's sound can go to. */
enum class AudioRouteKind { Earpiece, Speaker, WiredHeadset, Bluetooth, Other }

/** One output for a call's sound. [deviceName] is the device's own name, when it may be read. */
data class AudioRoute(val id: AudioRouteId, val kind: AudioRouteKind, val deviceName: String? = null)

/** The microphone and sound output of the current calls. */
data class CallAudio(
    val muted: Boolean = false,
    /** The output in use, or null before Android has said. */
    val route: AudioRoute? = null,
    val available: List<AudioRoute> = emptyList(),
    /**
     * Which device the output in use is, where two of one kind differ: for Bluetooth, the device's
     * address. Null when that does not apply or is not known. Never shown or saved as it is.
     */
    val device: String? = null,
)
