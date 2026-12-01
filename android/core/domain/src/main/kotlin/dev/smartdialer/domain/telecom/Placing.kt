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

    private fun mayBeEmergency(number: PhoneNumber) = attempt(true) { emergency.isEmergency(number) }

    private inline fun <T> attempt(ifItThrows: T, block: () -> T): T = try {
        block()
    } catch (unreadable: RuntimeException) {
        ifItThrows
    }
}
