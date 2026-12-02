package dev.smartdialer.platform.telecom.screening

import dev.smartdialer.domain.lists.ListedCaller
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.domain.rules.CallWarning
import dev.smartdialer.domain.rules.ContactStatus
import dev.smartdialer.domain.rules.IncomingCall
import dev.smartdialer.domain.rules.OrderedRulesEngine
import dev.smartdialer.domain.rules.RuleContext
import dev.smartdialer.domain.rules.RuleReason
import dev.smartdialer.domain.rules.RulesEngine
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.CallId
import dev.smartdialer.model.RuleAction
import dev.smartdialer.model.RuleMatch
import dev.smartdialer.model.ScreeningSettings
import dev.smartdialer.model.SpamCallerAction
import dev.smartdialer.model.UnknownCallerAction
import dev.smartdialer.platform.telecom.CallData
import dev.smartdialer.platform.telecom.within
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.time.Duration

/** The id the ringing call has among the rules, unlike any id from the call history. */
private val RINGING = CallId("ringing")

private val LIST_LIMIT: Duration = Duration.ofMillis(1_200)
private val REPEAT_HISTORY_LIMIT: Duration = Duration.ofMillis(700)
private val SETTINGS_LIMIT: Duration = Duration.ofMillis(500)

/** Without the screening choices, nothing is screened. */
private val NO_SCREENING =
    ScreeningSettings(unknownCallers = UnknownCallerAction.Ring, spamCallers = SpamCallerAction.Ring)

/**
 * Decides what happens to a ringing call with the app's rules. It acts on nothing itself.
 *
 * Contacts, emergency numbers and emergency callbacks are let through before the blocking choices
 * are even read. Whatever [screen] throws means the call must ring ([DeadlineScreening] sees to
 * that). The spam lists and screening choices have their own shorter limits, so that a slow one
 * does not also lose the user's blocked numbers. Ringing choices are the ringer's business: only a
 * rule silences a call here.
 */
class CallScreener(
    private val data: CallData,
    private val contacts: ContactCheck,
    private val emergency: EmergencyGuard,
    /** Shared with everything else that asks whether a call may be an emergency callback. */
    private val decisions: EmergencyDecisions,
    private val recentCalls: RecentCalls,
    private val time: TimeSource,
    /** Where the parts with their own limit run. It needs a supervisor job. */
    private val scope: CoroutineScope,
    private val engine: RulesEngine = OrderedRulesEngine(),
) {
    suspend fun screen(call: ScreenedCall): ScreeningVerdict {
        val number = call.number
        val rings = ScreeningVerdict(CallTreatment.Ring, signals = CallSignals(call.verification))
        if (call.direction == ScreenedDirection.Outgoing) {
            number?.let(emergency::noteDialed)
            return rings
        }
        val party = call.party
        if (call.direction != ScreenedDirection.Incoming || party == null) return rings

        val emergencyDecision = decisions.of(call)
        val finding = emergencyDecision.finding()
        if (finding == EmergencyFinding.Callback) return rings.copy(reason = RuleReason.EmergencyCallback)
        if (finding == EmergencyFinding.Number) return rings.copy(reason = RuleReason.EmergencyNumber)
        if (finding == EmergencyFinding.AccountUnknown) return rings.copy(outcome = ScreeningOutcome.AwaitingAccount)

        // A hidden caller cannot be a contact the app could know of.
        val contact = if (number == null) ContactStatus.Unknown else contacts.check(number)
        if (contact == ContactStatus.Contact) return rings.copy(reason = RuleReason.Contact)
        if (contact == ContactStatus.Unknown && number != null) {
            return rings.copy(reason = RuleReason.ContactsUnavailable)
        }

        // What could not be checked is not acted on: the screening fails and the call rings.
        check(finding == EmergencyFinding.RuledOut) { "Emergency callbacks cannot be told apart." }

        val config = data.blockingConfig()
        val now = time.now()
        val repeat = longestRepeat(config)
        val recent = if (number != null && repeat > Duration.ZERO) {
            // An incomplete read could miss a repeat rule that lets the call through.
            val history = optional(REPEAT_HISTORY_LIMIT) {
                val calls = recentCalls.since(now - maxOf(emergency.window, repeat))
                // The log may have gained an outgoing call since the first check.
                calls to emergency.latestInHistory(calls, now)
            }
            if (history == null) {
                emergencyDecision.uncertain()
                error("Repeat callers cannot be checked.")
            }
            val (calls, callback) = history
            if (callback != null) {
                emergencyDecision.mark()
                emergency.noteFound(callback.startedAt)
            }
            // The log may already show the current incoming call.
            calls.filter { it.startedAt < call.createdAt }
        } else {
            emptyList()
        }
        if (emergencyDecision.possible()) return rings.copy(reason = RuleReason.EmergencyCallback)
        val home = data.homePlan()
        val listed = if (number == null) {
            ListedCaller.Nothing
        } else {
            optional(LIST_LIMIT) { data.callerLists.identify(number, ContactStatus.NotContact, home) }
                ?: ListedCaller.Nothing
        }
        val screening = optional(SETTINGS_LIMIT) { data.screeningSettings() } ?: NO_SCREENING

        val decision = engine.decide(
            IncomingCall(RINGING, party),
            RuleContext(
                config = config,
                contact = contact,
                emergencyCallback = false,
                recentCalls = recent,
                spamMatch = listed.spam != null,
                verification = call.verification,
                now = now,
                zone = time.zone(),
                screening = screening,
                home = home,
            ),
        )
        val likelySpam = CallWarning.LikelySpam in decision.warnings
        if (emergencyDecision.possible()) return rings.copy(reason = RuleReason.EmergencyCallback)
        return ScreeningVerdict(
            treatment = when (decision.action) {
                RuleAction.Block -> CallTreatment.Block
                RuleAction.Silence -> CallTreatment.Silence
                RuleAction.Allow, RuleAction.Screen, RuleAction.TakeMessage -> CallTreatment.Ring
            },
            reason = decision.reason,
            wanted = decision.action,
            signals = CallSignals(
                verification = call.verification,
                likelySpam = likelySpam,
                spamSource = listed.spam?.sourceName.takeIf { likelySpam },
                listedName = listed.callerName,
                doNotCall = listed.doNotCall,
            ),
        )
    }

    /** What [block] returns, or null when it fails or is too slow. */
    private suspend fun <T : Any> optional(limit: Duration, block: suspend () -> T): T? = try {
        within(scope, limit, block)
    } catch (_: Throwable) {
        // A cancelled screening stays cancelled.
        currentCoroutineContext().ensureActive()
        null
    }

    private fun longestRepeat(config: BlockingConfig): Duration =
        config.rules.mapNotNull { (it.match as? RuleMatch.Repeat)?.within }.maxOrNull() ?: Duration.ZERO
}
