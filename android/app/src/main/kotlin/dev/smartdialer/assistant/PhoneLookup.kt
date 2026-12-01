// What the rules and the phone say about a ringing caller.

package dev.smartdialer.assistant

import dev.smartdialer.androiddata.DataResult
import dev.smartdialer.domain.assistant.CallerFacts
import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.PersonPrefsRepository
import dev.smartdialer.domain.data.choicesFor
import dev.smartdialer.domain.rules.CallWarning
import dev.smartdialer.domain.rules.RuleDecision
import dev.smartdialer.domain.rules.RuleReason
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonScreening
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RuleAction
import dev.smartdialer.platform.telecom.CallJudgement
import dev.smartdialer.platform.telecom.screening.EMERGENCY_PAUSE
import dev.smartdialer.platform.telecom.screening.ScreeningOutcome
import kotlinx.coroutines.CancellationException
import java.time.Duration
import java.time.Instant

/**
 * The rules' answer as the assistant takes it. A decision that was not made in the ordinary way
 * asks for nothing, so that the phone rings.
 *
 * @param mayBeCallback whether anything else says this may be a call back after an emergency
 */
internal fun judgementOf(found: CallJudgement, mayBeCallback: Boolean): Judgement {
    val verdict = found.verdict
    val reason = verdict.reason.takeIf { verdict.outcome == ScreeningOutcome.Decided }
    val decision = if (reason == null) {
        // Any reason but "nothing matched", which would offer screening.
        RuleDecision(RuleAction.Allow, RuleReason.ContactsUnavailable)
    } else {
        val warnings = if (verdict.signals.likelySpam) setOf(CallWarning.LikelySpam) else emptySet()
        RuleDecision(verdict.wanted, reason, warnings)
    }
    val emergency = reason == RuleReason.EmergencyCallback || reason == RuleReason.EmergencyNumber
    val caller = CallerFacts(
        contact = found.contact,
        likelySpam = verdict.signals.likelySpam,
        possibleEmergencyCallback = mayBeCallback || emergency,
    )
    return Judgement(caller, decision)
}

/**
 * What the user chose about screening the one calling, or null when they chose nothing or the number
 * is hidden. A choice that cannot be read counts as [PersonScreening.Ring], so that the assistant
 * does nothing by itself.
 */
internal suspend fun screeningChoice(
    party: Party,
    contacts: ContactRepository,
    prefs: PersonPrefsRepository,
): PersonScreening? {
    val number = (party as? Party.Known)?.number ?: return null
    return try {
        choicesFor(number, contacts, prefs).screening
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        PersonScreening.Ring
    }
}

/**
 * Whether the call history shows an emergency number called within the rules' callback window. A
 * history that cannot be read, or a number that cannot be checked, counts as yes.
 */
internal fun emergencyCalledLately(
    outgoing: DataResult<List<CallEntry>>,
    now: Instant,
    isEmergency: (PhoneNumber) -> Boolean,
): Boolean {
    val calls = (outgoing as? DataResult.Ready)?.value ?: return true
    return calls.any { entry ->
        val number = (entry.party as? Party.Known)?.number ?: return@any false
        // A time ahead of the clock counts too: the clock may have been set back.
        Duration.between(entry.startedAt, now).abs() <= EMERGENCY_PAUSE &&
            try {
                isEmergency(number)
            } catch (_: RuntimeException) {
                true
            }
    }
}
