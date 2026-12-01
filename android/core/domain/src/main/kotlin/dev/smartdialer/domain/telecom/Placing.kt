// Deciding how a call the user asked for gets made, including that of an emergency number. Plain
// code behind interfaces, so it is tested with fakes and nothing is ever dialed.

package dev.smartdialer.domain.telecom

import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.SimId

/** Why the app may not place calls itself. */
enum class PlaceBlocker { NotDefaultDialer, NoPhonePermission }

/** Why nothing was dialed although it should have been. */
enum class PlaceFailure {
    /** There was nothing to dial. */
    NoNumber,

    /** Android refused the call. */
    Refused,

    /** An emergency number could not be handed to any other phone app either. */
    NoDialer,
}

/** What became of a request to call. */
sealed interface PlaceResult {
    /**
     * Android has the call. [sim] is the SIM it was asked to use; null means the choice was left to
     * Android, also when the one asked for is gone or the number may be an emergency number.
     */
    data class Placed(val sim: SimId? = null) : PlaceResult

    /** The phone's own phone app has the number. Only ever for a possible emergency number. */
    data object HandedToSystemDialer : PlaceResult

    /** Nothing was dialed, because of [blocker]. Never the answer for an emergency number. */
    data class NotAllowed(val blocker: PlaceBlocker) : PlaceResult

    /** Nothing was dialed. */
    data class Failed(val reason: PlaceFailure) : PlaceResult
}

/** What became of a request to call voicemail. */
sealed interface VoicemailResult {
    /** Android has the call. */
    data object Calling : VoicemailResult

    /** There is no voicemail number. [settingsOpened] says whether its setting is now showing. */
    data class NotSetUp(val settingsOpened: Boolean) : VoicemailResult

    /** Nothing was dialed, because of [blocker]. */
    data class NotAllowed(val blocker: PlaceBlocker) : VoicemailResult

    /** Nothing was dialed. */
    data object Failed : VoicemailResult
}

/** Asks the phone whether a number is an emergency number here and now. May throw if it cannot say. */
fun interface EmergencyNumbers {
    fun isEmergency(number: PhoneNumber): Boolean
}

/** The parts of the phone that placing a call needs. Any of them may throw. */
interface OutgoingCallSystem {
    /** Null when the app may place calls. */
    fun blocker(): PlaceBlocker?

    /** The SIMs that can place calls now. */
    fun sims(): Set<SimId>

    /**
     * Asks the phone to call [number], exactly as given, with [sim] or its own choice when null.
     * False when it refused.
     */
    fun request(number: PhoneNumber, sim: SimId?): Boolean

    /** Hands [number] to the phone app that came with the device. False when none could be opened. */
    fun openSystemDialer(number: PhoneNumber): Boolean
}

/**
 * Places the calls the user asks for. The number is passed on exactly as given and nothing stands
 * between an emergency number and the phone: no question, rule, setting or SIM of ours. A number
 * the phone cannot judge is treated as an emergency number, and any error along the way still leads
 * to the fallback.
 */
class OutgoingCallRouter(private val system: OutgoingCallSystem, private val emergency: EmergencyNumbers) {
    /**
     * Calls [number]. When the app may place calls, the phone is asked at once; Android itself
     * recognizes an emergency number and brings up the phone's own call screen for it. Otherwise,
     * or if it refuses, an emergency number goes to the phone's own phone app.
     */
    fun place(number: PhoneNumber, sim: SimId? = null): PlaceResult {
        if (number.raw.isBlank()) return PlaceResult.Failed(PlaceFailure.NoNumber)
        val blocker = attempt(null) { system.blocker() }
        if (blocker == null) {
            val usable = sim?.takeIf { !mayBeEmergency(number) && attempt(false) { it in system.sims() } }
            if (attempt(false) { system.request(number, usable) }) return PlaceResult.Placed(usable)
        }
        return when {
            mayBeEmergency(number) ->
                if (attempt(false) { system.openSystemDialer(number) }) {
                    PlaceResult.HandedToSystemDialer
                } else {
                    PlaceResult.Failed(PlaceFailure.NoDialer)
                }

            blocker != null -> PlaceResult.NotAllowed(blocker)

            else -> PlaceResult.Failed(PlaceFailure.Refused)
        }
    }

    /** Whether [number] is, or may be, an emergency number. A phone that cannot tell says yes. */
    fun mayBeEmergency(number: PhoneNumber): Boolean = attempt(true) { emergency.isEmergency(number) }
}

private inline fun <T> attempt(ifItThrows: T, block: () -> T): T = try {
    block()
} catch (unreadable: RuntimeException) {
    ifItThrows
}

/** Why a video call cannot be made. */
enum class VideoBlocker {
    NotDefaultDialer,
    NoPhonePermission,

    /** Emergency numbers, and numbers that may be one, are only ever called as ordinary calls. */
    EmergencyNumber,

    /** No account on the phone can place video calls now: the carrier, plan or network does not. */
    NoVideoAccount,

    /** The SIM this call would use cannot, although another account can. */
    SimWithoutVideo,

    /** This phone cannot start video calls at all. */
    NotSupported,
}

/** What became of a request to start a video call. */
sealed interface VideoResult {
    /** Android has the call, asked for with video. */
    data object Placed : VideoResult

    /** Nothing was dialed, because of [blocker]. */
    data class Refused(val blocker: VideoBlocker) : VideoResult

    /** Nothing was dialed. */
    data object Failed : VideoResult
}

/** The parts of the phone that a video call needs. Any of them may throw. */
interface VideoCallSystem {
    /** Null when the app may place calls. */
    fun blocker(): PlaceBlocker?

    /** The SIMs that can place calls now. */
    fun sims(): Set<SimId>

    /** Those that can place video calls now. */
    fun videoSims(): Set<SimId> = emptySet()

    /** The account used when none is named, or null when the phone asks each time. */
    fun defaultSim(): SimId? = null

    /** Asks the phone for a video call to [number]. False when it refused. */
    fun requestVideo(number: PhoneNumber, sim: SimId?): Boolean = false
}

/**
 * Starts the video calls the user asks for, only where Telecom and the account support them. It
 * never turns the request into an ordinary call by itself: it says why instead, and never dials an
 * emergency number, which [OutgoingCallRouter] handles.
 */
class VideoCallRouter(private val system: VideoCallSystem, private val emergency: EmergencyNumbers) {
    private sealed interface Plan {
        data class Call(val sim: SimId?) : Plan

        data class No(val result: VideoResult) : Plan
    }

    /** Why a video call to [number] with [sim] cannot be made, or null when it can be asked for. */
    fun blocker(number: PhoneNumber, sim: SimId? = null): VideoBlocker? =
        when (val result = (plan(number, sim) as? Plan.No)?.result) {
            null -> null
            is VideoResult.Refused -> result.blocker
            else -> VideoBlocker.NotSupported
        }

    fun place(number: PhoneNumber, sim: SimId? = null): VideoResult = when (val plan = plan(number, sim)) {
        is Plan.No -> plan.result

        is Plan.Call ->
            if (attempt(false) { system.requestVideo(number, plan.sim) }) VideoResult.Placed else VideoResult.Failed
    }

    private fun plan(number: PhoneNumber, sim: SimId?): Plan {
        if (number.raw.isBlank()) return Plan.No(VideoResult.Failed)
        if (attempt(true) { emergency.isEmergency(number) }) return refused(VideoBlocker.EmergencyNumber)
        return attempt(Plan.No(VideoResult.Failed)) { choose(sim) }
    }

    private fun choose(sim: SimId?): Plan {
        when (system.blocker()) {
            PlaceBlocker.NotDefaultDialer -> return refused(VideoBlocker.NotDefaultDialer)
            PlaceBlocker.NoPhonePermission -> return refused(VideoBlocker.NoPhonePermission)
            null -> Unit
        }
        val able = system.videoSims()
        if (able.isEmpty()) return refused(VideoBlocker.NoVideoAccount)
        val all = system.sims()
        val named = sim?.takeIf { it in all } ?: system.defaultSim()
        return when {
            // Another SIM is never used in its place: it may cost differently.
            named != null -> if (named in able) Plan.Call(named) else refused(VideoBlocker.SimWithoutVideo)

            able.size == 1 -> Plan.Call(able.single())

            // The phone asks which, which is safe only when every answer can do video.
            able.containsAll(all) -> Plan.Call(null)

            else -> refused(VideoBlocker.SimWithoutVideo)
        }
    }

    private fun refused(blocker: VideoBlocker): Plan = Plan.No(VideoResult.Refused(blocker))
}
