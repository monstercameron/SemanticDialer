// What screening is told about a call, and what it answers.

package dev.smartdialer.platform.telecom.screening

import android.telecom.PhoneAccountHandle
import dev.smartdialer.domain.lists.ListMatch
import dev.smartdialer.domain.lists.ListedName
import dev.smartdialer.domain.rules.ContactStatus
import dev.smartdialer.domain.rules.RuleReason
import dev.smartdialer.model.CallerVerification
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RuleAction
import java.time.Instant

enum class ScreenedDirection { Incoming, Outgoing, Unknown }

/** One call as Android describes it. */
data class ScreenedCall(
    /** Null when no number is shown, or none could be read. */
    val number: PhoneNumber?,
    /** The network withheld the number, or says it is unknown, unavailable or a payphone. */
    val hidden: Boolean,
    val direction: ScreenedDirection,
    val verification: CallerVerification,
    /** When Android made the call. The screening and in-call services are told the same time. */
    val createdAt: Instant,
    /** Android marks the call as part of an emergency callback. */
    val emergencyCallbackMode: Boolean = false,
    /** When Android last saw an emergency callback, if it says. */
    val lastEmergencyCallbackAt: Instant? = null,
    /** The account carrying the call, when Telecom provides it. */
    val account: PhoneAccountHandle? = null,
) {
    /** Who is calling, or null when that could not be read, and nothing may be done to the call. */
    val party: Party?
        get() = when {
            hidden -> Party.Hidden
            number != null -> Party.Known(number)
            else -> null
        }
}

/** Looks a number up in the contacts. */
fun interface ContactCheck {
    /** [ContactStatus.Unknown] whenever the contacts could not be read. Never guesses "not one". */
    suspend fun check(number: PhoneNumber): ContactStatus
}

/** The phone's own check for emergency numbers. */
fun interface EmergencyNumbers {
    /** Throws when the phone cannot tell. */
    fun isEmergency(number: PhoneNumber): Boolean
}

/** The phone's call history. */
fun interface RecentCalls {
    /** Every call since [since]. Throws when the history cannot be read; never answers empty then. */
    suspend fun since(since: Instant): List<dev.smartdialer.model.CallEntry>
}

/** What the call screen can show about a caller. */
data class CallSignals(
    val verification: CallerVerification = CallerVerification.NotChecked,
    /** The number is on an imported spam list and the warning is on. Never true for a contact. */
    val likelySpam: Boolean = false,
    /** The name of the file that lists it. */
    val spamSource: String? = null,
    /** A name from an imported list. It is not a contact's name, so show its source with it. */
    val listedName: ListedName? = null,
    /**
     * The number is on a do-not-call registry the user imported; the match names the file. It means
     * only that the number is registered there. It is not a spam warning, and it never changes what
     * happens to the call. Never set for a contact.
     */
    val doNotCall: ListMatch? = null,
)

/** What happens to a ringing call. [Silence] ends the noise of that call alone. */
enum class CallTreatment { Ring, Silence, Block }

/** How a decision came about. Anything but [Decided] means the call was let through unexamined. */
enum class ScreeningOutcome { Decided, TimedOut, Failed, AwaitingAccount }

/** The answer for one call. */
data class ScreeningVerdict(
    val treatment: CallTreatment,
    /** Null when no rule was asked. */
    val reason: RuleReason? = null,
    /**
     * What the rules asked for. Screening and taking a message are not available, so such a call
     * rings.
     */
    val wanted: RuleAction = RuleAction.Allow,
    val signals: CallSignals = CallSignals(),
    val outcome: ScreeningOutcome = ScreeningOutcome.Decided,
)

/** What Android is told. Rejecting and hiding the notification only apply to a refused call. */
internal data class ResponseSpec(
    val disallow: Boolean = false,
    val reject: Boolean = false,
    val silence: Boolean = false,
    val skipNotification: Boolean = false,
)

/** A blocked call stays in the call history. */
internal fun responseSpec(verdict: ScreeningVerdict): ResponseSpec = when (verdict.treatment) {
    CallTreatment.Block -> ResponseSpec(disallow = true, reject = true, skipNotification = true)
    CallTreatment.Silence -> ResponseSpec(silence = true)
    CallTreatment.Ring -> ResponseSpec()
}
