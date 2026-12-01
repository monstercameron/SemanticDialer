package dev.smartdialer.domain.rules

import dev.smartdialer.model.CallKind
import dev.smartdialer.model.CallRule
import dev.smartdialer.model.CallerVerification
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RuleAction
import dev.smartdialer.model.RuleMatch
import dev.smartdialer.model.SpamCallerAction
import dev.smartdialer.model.UnknownCallerAction
import java.time.Duration

/** After a call to an emergency number, every caller rings for this long. */
internal val EMERGENCY_CALLBACK_WINDOW: Duration = Duration.ofHours(1)

/**
 * The app's rules, checked in this order; the first that applies decides.
 *
 * 1. Emergency callbacks and emergency numbers ring.
 * 2. Contacts ring. So does a shown number when the contacts could not be checked.
 * 3. Numbers the user blocked, and hidden numbers if the user blocks them, are blocked.
 * 4. The user's rules, first to last. While spam is blocked, a spam number gets past only through an
 *    Allow rule, and a repeat-caller Allow rule does not count: persistence earns spam no trust.
 * 5. Likely spam is blocked if that is on, and otherwise screened if that is chosen. "Hang up" in
 *    the screening settings does nothing while blocking spam is off.
 * 6. Other callers are screened if that is chosen for unknown callers.
 * 7. The phone rings.
 *
 * A failed caller verification only adds a warning: no setting acts on it.
 */
class OrderedRulesEngine : RulesEngine {
    override fun decide(call: IncomingCall, context: RuleContext): RuleDecision {
        val number = (call.party as? Party.Known)?.number
        protection(number, context)?.let { reason ->
            // Contacts are never labelled as spam.
            return RuleDecision(RuleAction.Allow, reason, warnings(context, labelSpam = false))
        }
        val warnings = warnings(context, labelSpam = context.config.warnSpam)
        fun decision(action: RuleAction, reason: RuleReason) = RuleDecision(action, reason, warnings)

        val config = context.config
        if (number != null && config.blockedNumbers.any { sameNumber(it, number, context.home) }) {
            return decision(RuleAction.Block, RuleReason.BlockedNumber)
        }
        if (number == null && config.blockHidden) return decision(RuleAction.Block, RuleReason.HiddenNumber)

        val spam = number != null && context.spamMatch
        val blockingSpam = spam && config.blockSpam
        val time = context.now.atZone(context.zone).toLocalTime()
        val rule = config.rules.firstOrNull {
            val counts = !(blockingSpam && it.action == RuleAction.Allow && it.match is RuleMatch.Repeat)
            counts && it.schedule.includes(time) && matches(it, call, number, context)
        }
        if (blockingSpam && rule?.action != RuleAction.Allow && rule?.action != RuleAction.Block) {
            return decision(RuleAction.Block, RuleReason.LikelySpam)
        }
        if (rule != null) return decision(rule.action, RuleReason.Rule(rule.id))

        if (spam) {
            return if (context.screening.spamCallers == SpamCallerAction.Screen) {
                decision(RuleAction.Screen, RuleReason.LikelySpam)
            } else {
                decision(RuleAction.Allow, RuleReason.NothingMatched)
            }
        }
        return if (context.screening.unknownCallers == UnknownCallerAction.Screen) {
            decision(RuleAction.Screen, RuleReason.UnknownCaller)
        } else {
            decision(RuleAction.Allow, RuleReason.NothingMatched)
        }
    }

    /** Why this call may never be blocked, screened or silenced, or null if the rules may act on it. */
    private fun protection(number: PhoneNumber?, context: RuleContext): RuleReason? = when {
        context.emergencyCallback || calledEmergencyLately(context) -> RuleReason.EmergencyCallback

        number != null && isWellKnownEmergencyNumber(number) -> RuleReason.EmergencyNumber

        context.contact == ContactStatus.Contact -> RuleReason.Contact

        // A hidden caller cannot be matched to a contact, so there is nothing to wait for.
        context.contact == ContactStatus.Unknown && number != null -> RuleReason.ContactsUnavailable

        else -> null
    }

    private fun calledEmergencyLately(context: RuleContext) = context.recentCalls.any {
        val to = (it.party as? Party.Known)?.number
        it.kind == CallKind.Outgoing &&
            to != null &&
            isWellKnownEmergencyNumber(to) &&
            // An entry dated ahead of the clock still counts: the clock may have been set back.
            Duration.between(it.startedAt, context.now).abs() <= EMERGENCY_CALLBACK_WINDOW
    }

    private fun matches(rule: CallRule, call: IncomingCall, number: PhoneNumber?, context: RuleContext): Boolean =
        when (val match = rule.match) {
            is RuleMatch.Prefix -> number != null && startsWithPrefix(number, match.prefix, context.home)
            is RuleMatch.Pattern -> number != null && fitsPattern(number, match.pattern, context.home)
            is RuleMatch.Country -> number != null && isFrom(number, match.country, context.home)
            RuleMatch.NotInContacts -> context.contact != ContactStatus.Contact
            is RuleMatch.Repeat -> number != null && calledBefore(call, number, match.within, context)
        }

    /** Text that is not a pattern, such as one damaged in a file, fits nothing, so the call rings. */
    private fun fitsPattern(number: PhoneNumber, text: String, home: DiallingPlan?): Boolean {
        val read = NumberPattern.read(text) as? PatternRead.Valid ?: return false
        return read.pattern.matches(number, home)
    }

    private fun calledBefore(call: IncomingCall, number: PhoneNumber, within: Duration, context: RuleContext) =
        context.recentCalls.any {
            val from = (it.party as? Party.Known)?.number
            it.id != call.id &&
                it.kind != CallKind.Outgoing &&
                from != null &&
                it.startedAt < context.now &&
                Duration.between(it.startedAt, context.now) <= within &&
                sameNumber(from, number, context.home)
        }

    private fun warnings(context: RuleContext, labelSpam: Boolean) = buildSet {
        if (labelSpam && context.spamMatch) add(CallWarning.LikelySpam)
        if (context.verification == CallerVerification.Failed) add(CallWarning.VerificationFailed)
    }
}
