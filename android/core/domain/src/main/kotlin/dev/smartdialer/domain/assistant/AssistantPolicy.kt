// When the assistant may act on a call by itself, and which calls it never touches.

package dev.smartdialer.domain.assistant

import dev.smartdialer.domain.rules.ContactStatus
import dev.smartdialer.domain.rules.RuleDecision
import dev.smartdialer.domain.rules.RuleReason
import dev.smartdialer.domain.telecom.EmergencyNumbers
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonScreening
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.RuleAction
import dev.smartdialer.model.ScreeningSettings
import dev.smartdialer.model.UnknownCallerAction

/** What to do by itself with a call that has just started ringing. */
enum class AutomaticChoice {
    ScreenNow,
    TakeMessageNow,

    /** "Ask me": ring, with Screen offered first. */
    OfferScreening,

    /** Ring as usual. */
    Ring,
}

/** Contacts are never screened automatically, nor is a shown number that may be a contact's. */
fun mayBeScreenedAutomatically(party: Party, contact: ContactStatus): Boolean =
    contact == ContactStatus.NotContact || (party == Party.Hidden && contact != ContactStatus.Contact)

/**
 * What the rules' [decision], the screening settings and the choice saved for this caller ask for.
 * The choice for the caller comes before the rules' and the settings' screening, but never makes a
 * contact screened. When in doubt, the phone rings.
 */
fun automaticChoice(
    party: Party,
    caller: CallerFacts,
    decision: RuleDecision,
    settings: ScreeningSettings,
): AutomaticChoice {
    val emergency = caller.possibleEmergencyCallback ||
        decision.reason == RuleReason.EmergencyCallback ||
        decision.reason == RuleReason.EmergencyNumber
    if (emergency) return AutomaticChoice.Ring
    val usual = usualChoice(party, caller, decision, settings)
    return when (caller.screening) {
        null -> usual

        PersonScreening.Ring, PersonScreening.Never ->
            if (usual == AutomaticChoice.TakeMessageNow) usual else AutomaticChoice.Ring

        PersonScreening.Automatic -> {
            // Only someone known not to be a contact, and only where no rule of the user's decided.
            val wanted = party is Party.Known &&
                caller.contact == ContactStatus.NotContact &&
                decision.action == RuleAction.Allow &&
                decision.reason == RuleReason.NothingMatched
            if (wanted) AutomaticChoice.ScreenNow else usual
        }
    }
}

/** What happens to a caller with no choice of their own. */
private fun usualChoice(
    party: Party,
    caller: CallerFacts,
    decision: RuleDecision,
    settings: ScreeningSettings,
): AutomaticChoice {
    val stranger = mayBeScreenedAutomatically(party, caller.contact)
    return when (decision.action) {
        RuleAction.Screen -> if (stranger) AutomaticChoice.ScreenNow else AutomaticChoice.Ring

        RuleAction.TakeMessage ->
            if (caller.contact == ContactStatus.Contact) AutomaticChoice.Ring else AutomaticChoice.TakeMessageNow

        RuleAction.Allow -> {
            val ask = stranger &&
                !caller.likelySpam &&
                decision.reason == RuleReason.NothingMatched &&
                settings.unknownCallers == UnknownCallerAction.Ask
            if (ask) AutomaticChoice.OfferScreening else AutomaticChoice.Ring
        }

        RuleAction.Block, RuleAction.Silence -> AutomaticChoice.Ring
    }
}

/** Whether [call] is, or may be, an emergency call or callback. A phone that cannot say counts as yes. */
internal fun EmergencyNumbers.involves(call: PhoneCall): Boolean {
    if (call.emergencyUndecided || call.emergencyCallback) return true
    val number = (call.party as? Party.Known)?.number ?: return false
    return try {
        isEmergency(number)
    } catch (_: RuntimeException) {
        true
    }
}
