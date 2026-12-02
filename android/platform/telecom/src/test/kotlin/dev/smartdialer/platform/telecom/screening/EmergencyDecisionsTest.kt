package dev.smartdialer.platform.telecom.screening

import dev.smartdialer.domain.rules.RuleReason
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.platform.telecom.CALLER
import dev.smartdialer.platform.telecom.EMERGENCY
import dev.smartdialer.platform.telecom.Phone
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration

/** Every number here is invented; the fake phone only says that one of them is an emergency number. */
@OptIn(ExperimentalCoroutinesApi::class)
class EmergencyDecisionsTest {
    @Test
    fun decidesAHistoryOnlyCallbackAfterAColdStartAndKeepsIt() = runTest {
        val phone = Phone(this)
        phone.history = { listOf(phone.dialed(EMERGENCY, Duration.ofMinutes(45))) }

        val decision = phone.decisions.of(phone.incoming())
        assertEquals(EmergencyStanding.Undecided, decision.standing)
        runCurrent()

        assertEquals(EmergencyStanding.Possible, decision.standing)
        assertEquals(EmergencyFinding.Callback, decision.finding())
        // Remembered, so that a later call is known even if the history can no longer be read.
        phone.history = { error("gone") }
        phone.time.advanceBy(Duration.ofMinutes(5))
        val later = phone.decisions.of(phone.incoming(number = null, hidden = true))
        runCurrent()
        assertEquals(EmergencyFinding.Callback, later.finding())
    }

    @Test
    fun screeningAndTheInCallSideShareOneDecision() = runTest {
        val phone = Phone(this)
        phone.data.config = { BlockingConfig(blockedNumbers = listOf(CALLER)) }
        phone.history = { listOf(phone.dialed(EMERGENCY, Duration.ofMinutes(10))) }
        val call = phone.incoming()

        val verdict = phone.screener.screen(call)
        val seen = phone.decisions.of(call)

        assertEquals(CallTreatment.Ring, verdict.treatment)
        assertEquals(RuleReason.EmergencyCallback, verdict.reason)
        assertEquals(EmergencyStanding.Possible, seen.standing)
        assertSame(seen, phone.decisions.of(call))
    }

    @Test
    fun rulesAnOrdinaryCallOut() = runTest {
        val phone = Phone(this)

        val decision = phone.decisions.of(phone.incoming())
        runCurrent()

        assertEquals(EmergencyStanding.RuledOut, decision.standing)
    }

    @Test
    fun anEmergencyNumberIsPossible() = runTest {
        val phone = Phone(this)

        val decision = phone.decisions.of(phone.incoming(EMERGENCY))
        runCurrent()

        assertEquals(EmergencyFinding.Number, decision.finding())
    }

    @Test
    fun whatCannotBeCheckedProtectsTheCall() = runTest {
        val phone = Phone(this)
        phone.history = { throw SecurityException("no access") }
        val failed = phone.decisions.of(phone.incoming())
        runCurrent()
        assertEquals(EmergencyStanding.Possible, failed.standing)

        phone.history = { awaitCancellation() }
        phone.time.advanceBy(Duration.ofSeconds(1))
        val stuck = phone.decisions.of(phone.incoming())
        runCurrent()
        assertEquals(EmergencyStanding.Undecided, stuck.standing)
        advanceTimeBy(EMERGENCY_LOOKUP_LIMIT.toMillis() + 1)
        assertEquals(EmergencyFinding.Unknown, stuck.finding())
    }

    @Test
    fun unreadableRecentOutgoingNumbersProtectUnflaggedCallbacks() = runTest {
        for (party in listOf(Party.Hidden, Party.Known(PhoneNumber("-1")), Party.Known(PhoneNumber("sip:caller")))) {
            val phone = Phone(this)
            phone.history = { listOf(phone.dialed(EMERGENCY, Duration.ofMinutes(20)).copy(party = party)) }
            val call = phone.incoming()

            assertEquals(EmergencyFinding.Unknown, phone.decisions.of(call).finding())
            assertEquals(EmergencyStanding.Possible, phone.decisions.of(call).standing)
        }
    }

    @Test
    fun anUnreadableCallerDoesNotReuseTheResultOfAnExplicitlyHiddenCaller() = runTest {
        val phone = Phone(this)
        val hidden = phone.incoming(number = null, hidden = true)

        assertEquals(EmergencyFinding.RuledOut, phone.decisions.of(hidden).finding())
        assertEquals(EmergencyFinding.Unknown, phone.decisions.of(hidden.copy(hidden = false)).finding())
    }

    @Test
    fun anEmptyLogThatCanOmitEmergencyCallsDoesNotRuleOutACallback() = runTest {
        val phone = Phone(this)
        phone.historyCoversEmergencyCalls = false

        assertEquals(EmergencyFinding.AccountUnknown, phone.decisions.of(phone.incoming()).finding())
    }

    @Test
    fun anIncompatibleSubscriptionDoesNotVetoTheCallsOwnSubscription() {
        val active = { listOf(10, 20) }
        val covers: (Int) -> Boolean = { it == 10 }

        assertTrue(historyCoversSubscription(10, active, covers))
        assertFalse(historyCoversSubscription(20, active, covers))
        assertFalse(historyCoversSubscription(null, active, covers))
        assertTrue(historyCoversSubscription(null, active) { true })
        assertFalse(historyCoversSubscription(null, { emptyList() }) { true })
    }

    @Test
    fun anAccountCanRefineAMissingAccountButCannotClearAnAndroidMark() = runTest {
        val decision = CallEmergency()
        decision.settle(EmergencyFinding.AccountUnknown)
        assertEquals(EmergencyStanding.Possible, decision.standing)
        assertFalse(decision.permanentlyPossible)

        decision.checkAccount(backgroundScope) { EmergencyFinding.RuledOut }
        assertEquals(EmergencyFinding.RuledOut, decision.finding())
        assertEquals(EmergencyStanding.RuledOut, decision.standing)

        val marked = CallEmergency()
        marked.settle(EmergencyFinding.AccountUnknown)
        marked.checkAccount(backgroundScope) {
            delay(1)
            EmergencyFinding.RuledOut
        }
        marked.mark()
        advanceTimeBy(2)
        assertEquals(EmergencyFinding.Callback, marked.finding())
        assertTrue(marked.permanentlyPossible)
    }

    @Test
    fun delayedHistoryStillProtectsAnUnflaggedCallbackBeforeRulesCanBlockIt() = runTest {
        val phone = Phone(this)
        phone.data.config = { BlockingConfig(blockedNumbers = listOf(CALLER)) }
        phone.historyCoversEmergencyCalls = false
        phone.history = {
            delay(300)
            listOf(phone.dialed(EMERGENCY, Duration.ofMinutes(10)))
        }

        val verdict = phone.screener.screen(phone.incoming())

        assertEquals(CallTreatment.Ring, verdict.treatment)
        assertEquals(RuleReason.EmergencyCallback, verdict.reason)
    }

    @Test
    fun aLaterMarkOnlyEverMakesItStricter() = runTest {
        val phone = Phone(this)
        val call = phone.incoming()
        val decision = phone.decisions.of(call)
        runCurrent()
        assertEquals(EmergencyStanding.RuledOut, decision.standing)
        val heard = mutableListOf<EmergencyStanding>()
        val unwatch = decision.onChecked { heard += decision.standing }

        phone.decisions.of(call.copy(emergencyCallbackMode = true))
        runCurrent()
        phone.decisions.of(call)

        assertEquals(EmergencyStanding.Possible, decision.standing)
        assertEquals(listOf(EmergencyStanding.RuledOut, EmergencyStanding.Possible), heard)
        unwatch()
        // And the mark is written down for the calls after it.
        assertTrue(phone.store.values.isNotEmpty())
    }
}
