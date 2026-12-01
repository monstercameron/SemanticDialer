package dev.smartdialer.platform.audio

/** Why call audio could not be used, or stopped. The UI words it. */
enum class AudioFailure {
    /** Shizuku is not installed, not running, too old or has not allowed the app. */
    ShizukuUnavailable,

    /** The user service stopped answering, such as when Shizuku is killed. */
    ServiceLost,

    /** The user service is not running as the Android shell. */
    NotShell,

    /** Android refused for want of a permission. */
    PermissionMissing,

    /** The call is ringing, dialing or on hold. */
    CallNotConnected,

    /** Another call is also live, so the call's audio cannot be told apart. */
    SeveralCalls,

    /** An emergency call or callback. Nothing is ever done on one. */
    EmergencyCall,

    /** The call is over, or there is no such call. */
    CallEnded,

    /** The permission to record has been withdrawn. */
    GrantInactive,

    /** The permission to record is for another call. */
    GrantForOtherCall,

    /** No test of this phone in the call's configuration has shown that this works. */
    NotProven,

    /** Part of the call's configuration cannot be told, so nothing can be proven for it. */
    UnknownSetup,

    /** The SIM, network, headset, system or Shizuku changed while in use. */
    SetupChanged,

    /** The phone is not in a phone call's audio mode. */
    WrongAudioMode,

    /** The phone offers no connection to the telephone network's audio. */
    NoTelephonyDevice,

    /** The phone has no such way of getting call audio. */
    Unsupported,

    /** The audio stream could not be opened or started. */
    OpenFailed,

    /** The audio was not connected to the telephone network, such as to the microphone or a speaker. */
    RouteNotTelephony,

    /** The audio moved away from the telephone network while in use. */
    RouteChanged,

    /** Android is silencing the capture. */
    Silenced,

    /** Nothing but exact silence arrived. */
    OnlySilence,

    /** The test heard nothing when someone was speaking. */
    NoSound,

    /** The test could not tell the two sides of the call apart. */
    SidesNotSeparate,

    /** One side of the call is missing from a recording. */
    SideMissing,

    /** The other person did not hear what was said into the call. */
    NotHeard,

    /** Speech meant for the call was heard from this phone. */
    PlayedAloud,

    /** Audio stopped moving. */
    Stalled,

    /** Something else took over the phone's audio. */
    FocusLost,

    /** Another capture or speech of the same kind is already running. */
    Busy,

    /** There was no usable sound to play. */
    BadAudio,

    /** The audio could not be saved. */
    StorageFailed,

    /** Anything else. */
    Failed,
}

/** A failure of call audio. */
class CallAudioException(val failure: AudioFailure, cause: Throwable? = null) : Exception(failure.name, cause)
