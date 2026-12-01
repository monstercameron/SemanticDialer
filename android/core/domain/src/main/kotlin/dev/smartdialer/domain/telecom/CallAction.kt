package dev.smartdialer.domain.telecom

import dev.smartdialer.model.CallId
import dev.smartdialer.model.SimId

/** Something the user can ask of one call. [refusalFor] says when each is allowed. */
sealed interface CallAction {
    /** Answers a ringing call, with audio only. Android then holds or ends the call in progress. */
    data object Answer : CallAction

    /** Declines a ringing call. It never ends a call that has been answered. */
    data object Reject : CallAction

    /** Declines a ringing call and sends the caller [message] as a text. */
    data class RejectWithMessage(val message: String) : CallAction

    /** Hangs up, or gives up on a call being placed. On a conference it ends everyone's part. */
    data object End : CallAction

    /** Puts the call on hold. */
    data object Hold : CallAction

    /** Takes the call off hold. Android holds the call that was in progress. */
    data object Resume : CallAction

    /**
     * Joins this call with the call [with] into a conference. Null asks a conference to merge its
     * own sides.
     */
    data class Merge(val with: CallId? = null) : CallAction

    /** Brings the other call forward, or swaps the sides of a conference. */
    data object Swap : CallAction

    /** Takes this member out of its conference to talk to them alone. */
    data object SeparateFromConference : CallAction

    /**
     * Sends one keypad key, one of [DTMF_KEYS], as a tone. The implementation stops every tone it
     * starts, even if the call screen closes.
     */
    data class Dtmf(val key: Char) : CallAction

    /** Sends the keys waiting after a pause in a dialed string, or drops them. */
    data class ContinuePostDial(val proceed: Boolean) : CallAction

    /** Chooses the SIM for a waiting call. [remember] also makes it the phone's default. */
    data class ChooseSim(val sim: SimId, val remember: Boolean = false) : CallAction

    /** Asks the other side to start real-time text. */
    data object RequestRtt : CallAction

    /** Answers the other side's request to start real-time text. */
    data class AnswerRttRequest(val accept: Boolean) : CallAction

    /** Turns real-time text off, leaving the call on. */
    data object StopRtt : CallAction

    /**
     * Sends [text] as real-time text, exactly as given: new characters, erases and line ends (see
     * [rttEdit]). What is typed is private, so it is left out of anything printed.
     */
    data class TypeRtt(val text: String) : CallAction {
        override fun toString(): String = "TypeRtt"
    }
}

/** What became of a request about live calls or their audio. */
sealed interface ActionResult {
    /** Passed to the phone. The calls show whether it took effect. */
    data object Requested : ActionResult

    /** Nothing was asked of the phone. */
    data class Refused(val reason: ActionRefusal) : ActionResult
}

/** Why a request was not passed on. */
enum class ActionRefusal {
    /** The call is gone, or there is no call at all. */
    NoSuchCall,

    /** The call is not in a state where this makes sense. */
    WrongState,

    /** Android does not allow it on this call. */
    NotSupported,

    /** That SIM is not offered. */
    UnknownSim,

    /** That sound output is not available. */
    UnknownRoute,

    /** The request itself is unusable, such as a blank message or a key that is no keypad key. */
    InvalidInput,

    /** The phone refused. */
    Failed,
}
