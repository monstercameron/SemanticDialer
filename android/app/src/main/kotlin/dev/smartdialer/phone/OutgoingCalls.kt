package dev.smartdialer.phone

// Deciding how a call the user asked for gets made. Plain code behind interfaces, so the routing,
// including that of emergency numbers, is tested with fakes and nothing is ever dialed.

/** Asks the phone whether a number is an emergency number here and now. May throw if it cannot say. */
internal fun interface EmergencyNumbers {
    fun isEmergency(number: String): Boolean
}

/** Why this app may not place calls itself. */
internal enum class CallBlocker { NotDefaultDialer, NoPhonePermission }

/** The parts of Android that placing a call needs. */
internal interface CallSystem {
    /** Null when this app may place calls. */
    fun blocker(): CallBlocker?

    /** Asks Android to call [number], exactly as given. False when it refused. */
    fun place(number: String): Boolean

    /** Hands [number] to the phone app that came with the device. False when none could be opened. */
    fun openSystemDialer(number: String): Boolean
}

/** What became of a request to call. */
internal sealed interface DialOutcome {
    /** Android has the call. */
    data object Placed : DialOutcome

    /** The phone's own phone app has the number. */
    data object SystemDialer : DialOutcome

    /** Nothing was dialed, because of [blocker]. Only ever for a number that is not an emergency one. */
    data class Preview(val blocker: CallBlocker) : DialOutcome

    /** Nothing was dialed although it should have been. */
    data object Failed : DialOutcome
}

/** Places the calls the user asks for. */
internal class OutgoingCalls(private val system: CallSystem, private val emergency: EmergencyNumbers) {
    /**
     * Calls [number]. When this app may place calls, it asks Android at once, with nothing in front
     * of the request: Android itself recognizes an emergency number and brings up the phone's own
     * call screen for it. Otherwise, or if Android refuses, an emergency number goes to the phone's
     * own phone app. A number the phone cannot judge is treated as an emergency number.
     */
    fun dial(number: String): DialOutcome {
        if (number.isBlank()) return DialOutcome.Failed
        val blocker = system.blocker()
        if (blocker == null && system.place(number)) return DialOutcome.Placed
        val urgent = try {
            emergency.isEmergency(number)
        } catch (unknown: RuntimeException) {
            true
        }
        return when {
            urgent -> if (system.openSystemDialer(number)) DialOutcome.SystemDialer else DialOutcome.Failed
            blocker != null -> DialOutcome.Preview(blocker)
            else -> DialOutcome.Failed
        }
    }
}

/** What holding the voicemail key should do. */
internal sealed interface VoicemailStep<out A> {
    data object Call : VoicemailStep<Nothing>

    /** There is no number to call, so its setting is opened, for [account] if only one is meant. */
    data class SetUp<A>(val account: A?) : VoicemailStep<A>
}

/**
 * [default] is the account Android would call voicemail with, or null when the user has to choose
 * among [accounts]. [numberOf] gives an account's voicemail number.
 */
internal fun <A : Any> voicemailStep(default: A?, accounts: List<A>, numberOf: (A) -> String?): VoicemailStep<A> =
    when {
        default != null ->
            if (numberOf(default).isNullOrBlank()) VoicemailStep.SetUp(default) else VoicemailStep.Call

        accounts.isNotEmpty() && accounts.all { numberOf(it).isNullOrBlank() } -> VoicemailStep.SetUp(null)

        else -> VoicemailStep.Call
    }
