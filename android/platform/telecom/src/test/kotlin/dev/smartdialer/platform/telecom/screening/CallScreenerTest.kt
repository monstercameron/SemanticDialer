package dev.smartdialer.platform.telecom.screening

import dev.smartdialer.domain.rules.ContactStatus
import dev.smartdialer.domain.rules.RuleReason
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.CallRule
import dev.smartdialer.model.CallerVerification
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RuleAction
import dev.smartdialer.model.RuleId
import dev.smartdialer.model.RuleMatch
import dev.smartdialer.model.ScreeningSettings
import dev.smartdialer.model.UnknownCallerAction
import dev.smartdialer.platform.telecom.CALLER
import dev.smartdialer.platform.telecom.EMERGENCY
import dev.smartdialer.platform.telecom.Phone
import dev.smartdialer.platform.telecom.registered
import dev.smartdialer.platform.telecom.spam
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration

/** Blocks everything the rules may block. */
private val everything = BlockingConfig(
    rules = listOf(CallRule(RuleId("all"), RuleMatch.NotInContacts, RuleAction.Block)),
    blockedNumbers = listOf(CALLER, EMERGENCY),
    blockHidden = true,
)

@OptIn(ExperimentalCoroutinesApi::class)
class CallScreenerTest {
    private fun phone(test: TestScope, config: BlockingConfig = everything) = Phone(test).apply {
        data.config = { config }
    }

    @Test
    fun blocksABlockedNumber() = runTest {
        val phone = phone(this)

        val verdict = phone.screener.screen(phone.incoming())

        assertEquals(CallTreatment.Block, verdict.treatment)
        assertEquals(RuleReason.BlockedNumber, verdict.reason)
    }

    @Test
    fun neverBlocksAContactAndReadsNothingFirst() = runTest {
        val phone = phone(this)
        phone.contacts += CALLER
        phone.data.config = { error("not needed") }
        phone.data.lists = { error("not needed") }
        phone.history = { error("not needed") }

        val verdict = phone.screener.screen(phone.incoming())

        assertEquals(CallTreatment.Ring, verdict.treatment)
        assertEquals(RuleReason.Contact, verdict.reason)
        assertFalse(verdict.signals.likelySpam)
    }

    @Test
    fun ringsWhenTheContactsCannotBeRead() = runTest {
        val phone = phone(this)
        phone.contactStatus = { ContactStatus.Unknown }

        val verdict = phone.screener.screen(phone.incoming())

        assertEquals(CallTreatment.Ring, verdict.treatment)
        assertEquals(RuleReason.ContactsUnavailable, verdict.reason)
    }

    @Test
    fun neverBlocksAnEmergencyNumber() = runTest {
        val phone = phone(this)
        phone.data.config = { error("not needed") }

        val verdict = phone.screener.screen(phone.incoming(EMERGENCY))

        assertEquals(CallTreatment.Ring, verdict.treatment)
        assertEquals(RuleReason.EmergencyNumber, verdict.reason)
    }

    @Test
    fun failsWhenTheEmergencyCheckFails() = runTest {
        val phone = phone(this)
        phone.emergencyNumbers = { throw IllegalStateException("no telephony") }

        assertTrue(runCatching { phone.screener.screen(phone.incoming()) }.isFailure)
    }

    @Test
    fun ringsEveryCallAfterAnEmergencyCallWasDialed() = runTest {
        val phone = phone(this)
        val outgoing = phone.incoming(EMERGENCY, direction = ScreenedDirection.Outgoing)
        assertEquals(CallTreatment.Ring, phone.screener.screen(outgoing).treatment)

        phone.time.advanceBy(Duration.ofMinutes(119))
        assertEquals(RuleReason.EmergencyCallback, phone.screener.screen(phone.incoming()).reason)
        val hidden = phone.incoming(number = null, hidden = true)
        assertEquals(CallTreatment.Ring, phone.screener.screen(hidden).treatment)

        phone.time.advanceBy(Duration.ofMinutes(2))
        assertEquals(CallTreatment.Block, phone.screener.screen(phone.incoming()).treatment)
        // A new call: the earlier one keeps the decision made about it.
        val later = phone.incoming(number = null, hidden = true)
        assertEquals(CallTreatment.Block, phone.screener.screen(later).treatment)
        assertEquals(CallTreatment.Ring, phone.screener.screen(hidden).treatment)
    }

    @Test
    fun ringsWhenTheHistoryShowsAnEmergencyCallThisAppNeverSaw() = runTest {
        val phone = phone(this)
        phone.history = { listOf(phone.dialed(EMERGENCY, Duration.ofMinutes(90))) }

        val verdict = phone.screener.screen(phone.incoming())

        assertEquals(CallTreatment.Ring, verdict.treatment)
        assertEquals(RuleReason.EmergencyCallback, verdict.reason)
    }

    @Test
    fun ringsWhenAndroidMarksACallbackAndForLaterCallsToo() = runTest {
        val phone = phone(this)

        val marked = phone.incoming(number = null, hidden = true).copy(emergencyCallbackMode = true)
        assertEquals(RuleReason.EmergencyCallback, phone.screener.screen(marked).reason)

        phone.time.advanceBy(Duration.ofMinutes(30))
        assertEquals(RuleReason.EmergencyCallback, phone.screener.screen(phone.incoming()).reason)
    }

    @Test
    fun heedsOnlyARecentLastCallbackTime() = runTest {
        val phone = phone(this)
        val old = phone.incoming().copy(lastEmergencyCallbackAt = phone.time.now() - Duration.ofHours(3))
        assertEquals(CallTreatment.Block, phone.screener.screen(old).treatment)

        val recent = phone.incoming().copy(lastEmergencyCallbackAt = phone.time.now() - Duration.ofHours(1))
        assertEquals(CallTreatment.Ring, phone.screener.screen(recent).treatment)
    }

    @Test
    fun blocksHiddenCallersOnlyWhenAsked() = runTest {
        val hidden = { phone: Phone -> phone.incoming(number = null, hidden = true) }
        val blocking = phone(this, BlockingConfig(blockHidden = true))
        assertEquals(RuleReason.HiddenNumber, blocking.screener.screen(hidden(blocking)).reason)

        val allowing = phone(this, BlockingConfig())
        assertEquals(CallTreatment.Ring, allowing.screener.screen(hidden(allowing)).treatment)
    }

    @Test
    fun leavesACallWithAnUnreadableNumberAlone() = runTest {
        val phone = phone(this)

        val verdict = phone.screener.screen(phone.incoming(number = null, hidden = false))

        assertEquals(CallTreatment.Ring, verdict.treatment)
    }

    @Test
    fun leavesACallOfUnknownDirectionAlone() = runTest {
        val phone = phone(this)

        val verdict = phone.screener.screen(phone.incoming(direction = ScreenedDirection.Unknown))

        assertEquals(CallTreatment.Ring, verdict.treatment)
    }

    @Test
    fun blocksAndLabelsListedSpam() = runTest {
        val phone = phone(this, BlockingConfig())
        phone.data.lists = { spam("spam.csv") }

        val verdict = phone.screener.screen(phone.incoming(verification = CallerVerification.Failed))

        assertEquals(CallTreatment.Block, verdict.treatment)
        assertEquals(RuleReason.LikelySpam, verdict.reason)
        assertTrue(verdict.signals.likelySpam)
        assertEquals("spam.csv", verdict.signals.spamSource)
        assertEquals(CallerVerification.Failed, verdict.signals.verification)
    }

    @Test
    fun warnsWithoutBlockingAndStaysQuietWithTheWarningOff() = runTest {
        val warning = phone(this, BlockingConfig(blockSpam = false))
        warning.data.lists = { spam() }
        val warned = warning.screener.screen(warning.incoming())
        assertEquals(CallTreatment.Ring, warned.treatment)
        assertTrue(warned.signals.likelySpam)

        val silent = phone(this, BlockingConfig(blockSpam = false, warnSpam = false))
        silent.data.lists = { spam() }
        assertFalse(silent.screener.screen(silent.incoming()).signals.likelySpam)
    }

    @Test
    fun aStuckSpamListDoesNotSaveABlockedNumber() = runTest {
        val phone = phone(this)
        phone.data.lists = { withContext(NonCancellable) { delay(60_000) }.let { spam() } }

        val verdict = phone.screener.screen(phone.incoming())

        assertEquals(CallTreatment.Block, verdict.treatment)
        assertEquals(1_200, testScheduler.currentTime)
    }

    @Test
    fun aBrokenSpamListLetsAnUnlistedCallerRing() = runTest {
        val phone = phone(this, BlockingConfig())
        phone.data.lists = { error("damaged") }

        assertEquals(CallTreatment.Ring, phone.screener.screen(phone.incoming()).treatment)
    }

    @Test
    fun aDoNotCallMatchIsShownAndChangesNothing() = runTest {
        // Spam blocking and warnings are on, which a registry entry must not set off.
        val phone = phone(this, BlockingConfig())
        phone.data.lists = { registered("registry.csv") }

        val verdict = phone.screener.screen(phone.incoming())

        assertEquals(CallTreatment.Ring, verdict.treatment)
        assertEquals(RuleReason.NothingMatched, verdict.reason)
        assertFalse(verdict.signals.likelySpam)
        assertEquals("registry.csv", verdict.signals.doNotCall?.sourceName)

        phone.contacts.add(CALLER)
        assertNull(phone.screener.screen(phone.incoming()).signals.doNotCall)
    }

    @Test
    fun blocksForAPatternRule() = runTest {
        val rule = CallRule(RuleId("pattern"), RuleMatch.Pattern("+1 415 555 ????"), RuleAction.Block)
        val phone = phone(this, BlockingConfig(rules = listOf(rule)))

        val verdict = phone.screener.screen(phone.incoming())

        assertEquals(CallTreatment.Block, verdict.treatment)
        assertEquals(RuleReason.Rule(RuleId("pattern")), verdict.reason)
        assertEquals(CallTreatment.Ring, phone.screener.screen(phone.incoming(null, hidden = true)).treatment)
    }

    @Test
    fun silencesForARuleThatSaysSo() = runTest {
        val rule = CallRule(RuleId("quiet"), RuleMatch.Prefix("+1415"), RuleAction.Silence)
        val phone = phone(this, BlockingConfig(rules = listOf(rule)))

        val verdict = phone.screener.screen(phone.incoming())

        assertEquals(CallTreatment.Silence, verdict.treatment)
        assertEquals(RuleReason.Rule(RuleId("quiet")), verdict.reason)
    }

    @Test
    fun ringsWhereScreeningIsWantedAndSaysSo() = runTest {
        val phone = phone(this, BlockingConfig())
        phone.data.screening = { ScreeningSettings(unknownCallers = UnknownCallerAction.Screen) }

        val verdict = phone.screener.screen(phone.incoming())

        assertEquals(CallTreatment.Ring, verdict.treatment)
        assertEquals(RuleAction.Screen, verdict.wanted)
    }

    @Test
    fun unreadableScreeningChoicesDoNotStopBlocking() = runTest {
        val phone = phone(this)
        phone.data.screening = { error("unreadable") }

        assertEquals(CallTreatment.Block, phone.screener.screen(phone.incoming()).treatment)
    }

    @Test
    fun looksBackAsFarAsTheLongestRepeatRule() = runTest {
        val rule = CallRule(RuleId("again"), RuleMatch.Repeat(Duration.ofDays(1)), RuleAction.Allow)
        val phone = phone(this, BlockingConfig(rules = listOf(rule)))

        phone.screener.screen(phone.incoming())

        assertEquals(listOf(phone.time.now() - Duration.ofDays(1)), phone.asked)
    }

    @Test
    fun aMissedCallInTheLongerRepeatWindowCanLetTheCallerThrough() = runTest {
        val rule = CallRule(RuleId("again"), RuleMatch.Repeat(Duration.ofDays(1)), RuleAction.Allow)
        val block = CallRule(RuleId("block"), RuleMatch.NotInContacts, RuleAction.Block)
        val phone = phone(this, BlockingConfig(rules = listOf(rule, block)))
        val missed = phone.dialed(CALLER, Duration.ofHours(3)).copy(kind = CallKind.Missed)
        phone.history = { since -> listOf(missed).filter { it.startedAt >= since } }

        assertEquals(RuleReason.Rule(rule.id), phone.screener.screen(phone.incoming()).reason)
    }

    @Test
    fun theCurrentCallDoesNotCountAsARepeatCaller() = runTest {
        val rule = CallRule(RuleId("again"), RuleMatch.Repeat(Duration.ofDays(1)), RuleAction.Block)
        val phone = phone(this, BlockingConfig(rules = listOf(rule)))
        val current = phone.dialed(CALLER, Duration.ofSeconds(1)).copy(kind = CallKind.Incoming)
        phone.history = { listOf(current) }

        assertEquals(CallTreatment.Ring, phone.screener.screen(phone.incoming(createdAt = current.startedAt)).treatment)
    }

    @Test
    fun aStalledRepeatLookupLetsTheCallRingBeforeTheScreeningDeadline() = runTest {
        val rule = CallRule(RuleId("again"), RuleMatch.Repeat(Duration.ofDays(1)), RuleAction.Allow)
        val phone = phone(this, BlockingConfig(rules = listOf(rule)))
        val now = phone.time.now()
        phone.history = { since -> if (since == now - Duration.ofDays(1)) awaitCancellation() else emptyList() }
        val answered = CompletableDeferred<ScreeningVerdict>()
        val call = phone.incoming()

        phone.deadline().start(call, ScreeningSource.Screening) { answered.complete(it) }

        val verdict = answered.await()
        assertEquals(CallTreatment.Ring, verdict.treatment)
        assertEquals(ScreeningOutcome.Failed, verdict.outcome)
        assertTrue(Duration.between(now, phone.time.now()) < SCREENING_LIMIT)
        assertEquals(EmergencyFinding.Unknown, phone.decisions.of(call).finding())
    }

    @Test
    fun failsWhenTheBlockingChoicesCannotBeRead() = runTest {
        val phone = phone(this)
        phone.data.config = { error("unreadable") }

        assertTrue(runCatching { phone.screener.screen(phone.incoming()) }.isFailure)
    }

    @Test
    fun failsRatherThanBlockWithoutTheCallHistory() = runTest {
        val phone = phone(this)
        phone.history = { throw SecurityException("no access") }

        assertTrue(runCatching { phone.screener.screen(phone.incoming()) }.isFailure)
    }

    @Test
    fun neverActsOnAnOutgoingCall() = runTest {
        val phone = phone(this)
        val call = phone.incoming(PhoneNumber("+14155550112"), direction = ScreenedDirection.Outgoing)

        assertEquals(CallTreatment.Ring, phone.screener.screen(call).treatment)
        assertTrue(phone.store.values.isEmpty())
    }
}
