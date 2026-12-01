package dev.smartdialer.feature.settings.rule

import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.rules.ContactStatus
import dev.smartdialer.domain.rules.DiallingPlan
import dev.smartdialer.domain.rules.IncomingCall
import dev.smartdialer.domain.rules.OrderedRulesEngine
import dev.smartdialer.domain.rules.RuleContext
import dev.smartdialer.domain.rules.RuleReason
import dev.smartdialer.domain.rules.RulesEngine
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.CallRule
import dev.smartdialer.model.Contact
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneNumber
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** How far back the editor looks. */
internal const val MATCH_DAYS = 30

/**
 * Counts the calls of the last [MATCH_DAYS] days that a rule would have decided, were it the only
 * rule: contacts and emergency numbers are still never touched, and each call is judged at its own
 * time with only the calls before it. [home] is how numbers are written where the user is.
 */
internal class MatchCounter(
    private val contacts: ContactRepository,
    private val home: DiallingPlan?,
    private val engine: RulesEngine = OrderedRulesEngine(),
) {
    /** [calls] is the history, newest first or in any order. */
    suspend fun count(rule: CallRule, calls: List<CallEntry>, now: Instant, zone: ZoneId): Int {
        val since = now.minus(Duration.ofDays(MATCH_DAYS.toLong()))
        val ordered = calls.sortedBy { it.startedAt }
        val config = BlockingConfig(rules = listOf(rule), blockHidden = false, warnSpam = false, blockSpam = false)
        // Each number is looked up once.
        val known = HashMap<PhoneNumber, ContactStatus>()
        var matched = 0
        ordered.forEachIndexed { index, call ->
            if (call.kind == CallKind.Outgoing || call.startedAt < since || call.startedAt > now) return@forEachIndexed
            val context = RuleContext(
                config = config,
                contact = status(call.party, known),
                emergencyCallback = false,
                recentCalls = ordered.subList(0, index),
                spamMatch = false,
                verification = call.verification,
                now = call.startedAt,
                zone = zone,
                home = home,
            )
            val decision = engine.decide(IncomingCall(call.id, call.party), context)
            if (decision.reason == RuleReason.Rule(rule.id)) matched++
        }
        return matched
    }

    private suspend fun status(party: Party, known: MutableMap<PhoneNumber, ContactStatus>): ContactStatus {
        val number = (party as? Party.Known)?.number ?: return ContactStatus.NotContact
        return known.getOrPut(number) {
            if (contacts.lookup(number) is Contact) ContactStatus.Contact else ContactStatus.NotContact
        }
    }
}
