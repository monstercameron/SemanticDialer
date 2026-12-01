/*
 * Blocking and screening: what to do with a ringing call (ARCHITECTURE.md section 3).
 *
 * Pure and without state. Whenever something is not known, the call rings.
 */
package dev.smartdialer.domain.rules

import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallerVerification
import dev.smartdialer.model.Party
import dev.smartdialer.model.RuleAction
import dev.smartdialer.model.RuleId
import dev.smartdialer.model.ScreeningSettings
import java.time.Instant
import java.time.ZoneId

/** A call that is ringing. [id] keeps it from counting as its own earlier call. */
data class IncomingCall(val id: CallId, val party: Party)

/** Whether the caller is in the contacts. [Unknown] means the contacts could not be checked. */
enum class ContactStatus { Contact, NotContact, Unknown }

/** Everything the rules may look at, gathered before they run. */
data class RuleContext(
    val config: BlockingConfig,
    val contact: ContactStatus,
    /** The phone is waiting to be called back after an emergency call. */
    val emergencyCallback: Boolean,
    /** Earlier calls, in any order. Repeat rules need at least those within their time. */
    val recentCalls: List<CallEntry>,
    /** The number is on an imported spam list. */
    val spamMatch: Boolean,
    val verification: CallerVerification,
    val now: Instant,
    /** Rule schedules are read as local time here. */
    val zone: ZoneId,
    val screening: ScreeningSettings = ScreeningSettings(),
    /** How numbers are written where the SIM is from. Without it, only like forms compare equal. */
    val home: DiallingPlan? = null,
)

/** Why a decision was made. */
sealed interface RuleReason {
    data object EmergencyCallback : RuleReason

    data object EmergencyNumber : RuleReason

    data object Contact : RuleReason

    /** The caller may be a contact, so nothing is done to the call. */
    data object ContactsUnavailable : RuleReason

    data object BlockedNumber : RuleReason

    data object HiddenNumber : RuleReason

    /** One of the user's own rules. */
    data class Rule(val id: RuleId) : RuleReason

    data object LikelySpam : RuleReason

    /** The screening choice for callers who are not contacts. */
    data object UnknownCaller : RuleReason

    data object NothingMatched : RuleReason
}

/** Something to show with a call, whatever is done with it. */
enum class CallWarning { LikelySpam, VerificationFailed }

/**
 * What to do with a call. [RuleAction.Allow] means ring as usual. Where screening or taking a message
 * is not available, the caller of the engine rings the phone instead.
 */
data class RuleDecision(val action: RuleAction, val reason: RuleReason, val warnings: Set<CallWarning> = emptySet())

/** Decides what to do with a ringing call. */
fun interface RulesEngine {
    fun decide(call: IncomingCall, context: RuleContext): RuleDecision
}
