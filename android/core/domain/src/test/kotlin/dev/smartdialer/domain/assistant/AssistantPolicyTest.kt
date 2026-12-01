package dev.smartdialer.domain.assistant

import dev.smartdialer.domain.rules.ContactStatus
import dev.smartdialer.domain.rules.RuleDecision
import dev.smartdialer.domain.rules.RuleReason
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonScreening
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RuleAction
import dev.smartdialer.model.RuleId
import dev.smartdialer.model.ScreeningSettings
import dev.smartdialer.model.UnknownCallerAction
import org.junit.Assert.assertEquals
import org.junit.Test

class AssistantPolicyTest {
    private val number = Party.Known(PhoneNumber("(503) 555-0107"))
    private val stranger = CallerFacts(ContactStatus.NotContact)
    private val contact = CallerFacts(ContactStatus.Contact)
    private val unsure = CallerFacts(ContactStatus.Unknown)

    private fun choice(
        action: RuleAction,
        reason: RuleReason = RuleReason.NothingMatched,
        caller: CallerFacts = stranger,
        party: Party = number,
        unknown: UnknownCallerAction = UnknownCallerAction.Ask,
    ) = automaticChoice(party, caller, RuleDecision(action, reason), ScreeningSettings(unknownCallers = unknown))

    @Test
    fun `screening starts at ask me`() {
        assertEquals(
            AutomaticChoice.OfferScreening,
            automaticChoice(
                number,
                stranger,
                RuleDecision(RuleAction.Allow, RuleReason.NothingMatched),
                ScreeningSettings(),
            ),
        )
        assertEquals(
            AutomaticChoice.Ring,
            choice(RuleAction.Allow, unknown = UnknownCallerAction.Ring),
        )
    }

    @Test
    fun `strangers are screened when the rules say so`() {
        val reasons = listOf(RuleReason.UnknownCaller, RuleReason.LikelySpam, RuleReason.Rule(RuleId("r")))
        for (reason in reasons) {
            assertEquals(AutomaticChoice.ScreenNow, choice(RuleAction.Screen, reason))
        }
        assertEquals(
            AutomaticChoice.ScreenNow,
            choice(RuleAction.Screen, caller = unsure, party = Party.Hidden),
        )
    }

    @Test
    fun `contacts and possible contacts are never screened`() {
        assertEquals(AutomaticChoice.Ring, choice(RuleAction.Screen, caller = contact))
        assertEquals(AutomaticChoice.Ring, choice(RuleAction.Screen, caller = unsure))
        assertEquals(AutomaticChoice.Ring, choice(RuleAction.Screen, caller = contact, party = Party.Hidden))
        assertEquals(AutomaticChoice.Ring, choice(RuleAction.Allow, caller = contact))
        assertEquals(AutomaticChoice.Ring, choice(RuleAction.TakeMessage, caller = contact))
    }

    @Test
    fun `a choice for the caller comes before the settings`() {
        val automatic = stranger.copy(screening = PersonScreening.Automatic)
        assertEquals(AutomaticChoice.ScreenNow, choice(RuleAction.Allow, caller = automatic))
        for (quiet in listOf(PersonScreening.Ring, PersonScreening.Never)) {
            val caller = stranger.copy(screening = quiet)
            assertEquals(AutomaticChoice.Ring, choice(RuleAction.Screen, RuleReason.UnknownCaller, caller))
            assertEquals(AutomaticChoice.Ring, choice(RuleAction.Allow, caller = caller))
            // Screening choices leave the rule for messages alone.
            assertEquals(AutomaticChoice.TakeMessageNow, choice(RuleAction.TakeMessage, caller = caller))
        }
    }

    @Test
    fun `no choice makes a contact or a possible contact screened`() {
        for (caller in listOf(contact, unsure)) {
            val wished = caller.copy(screening = PersonScreening.Automatic)
            for (action in RuleAction.entries) {
                val usual = choice(action, caller = caller)
                assertEquals(usual, choice(action, caller = wished))
                assert(usual != AutomaticChoice.ScreenNow)
            }
        }
        // Nor does it overrule the user's own rules or an emergency.
        val automatic = stranger.copy(screening = PersonScreening.Automatic)
        assertEquals(AutomaticChoice.Ring, choice(RuleAction.Allow, RuleReason.Rule(RuleId("r")), automatic))
        assertEquals(AutomaticChoice.Ring, choice(RuleAction.Block, caller = automatic))
        assertEquals(
            AutomaticChoice.Ring,
            choice(RuleAction.Allow, caller = automatic.copy(possibleEmergencyCallback = true)),
        )
    }

    @Test
    fun `emergencies only ring`() {
        for (action in RuleAction.entries) {
            for (reason in listOf(RuleReason.EmergencyCallback, RuleReason.EmergencyNumber)) {
                assertEquals(AutomaticChoice.Ring, choice(action, reason))
            }
            val callback = stranger.copy(possibleEmergencyCallback = true)
            assertEquals(AutomaticChoice.Ring, choice(action, caller = callback))
        }
    }

    @Test
    fun `rules for messages, silence, allowing and spam`() {
        assertEquals(AutomaticChoice.TakeMessageNow, choice(RuleAction.TakeMessage))
        assertEquals(AutomaticChoice.Ring, choice(RuleAction.Silence))
        assertEquals(AutomaticChoice.Ring, choice(RuleAction.Block))
        assertEquals(AutomaticChoice.Ring, choice(RuleAction.Allow, RuleReason.Rule(RuleId("r"))))
        assertEquals(
            AutomaticChoice.Ring,
            choice(RuleAction.Allow, caller = stranger.copy(likelySpam = true)),
        )
    }
}
