package dev.smartdialer.platform.telecom.screening

import dev.smartdialer.domain.rules.RuleReason
import dev.smartdialer.model.CallerVerification
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RuleAction
import dev.smartdialer.model.RuleId
import dev.smartdialer.platform.telecom.CALLER
import dev.smartdialer.platform.telecom.EMERGENCY
import dev.smartdialer.platform.telecom.Phone
import dev.smartdialer.platform.telecom.registered
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration

class JournalAndGuardTest {
    private fun record(phone: Phone, reason: RuleReason? = RuleReason.BlockedNumber) = ScreeningRecord(
        createdAt = phone.time.now(),
        decidedAt = phone.time.now(),
        treatment = CallTreatment.Block,
        reason = reason,
        wanted = RuleAction.Block,
        outcome = ScreeningOutcome.Decided,
        verification = CallerVerification.Failed,
        likelySpam = true,
        source = ScreeningSource.Screening,
    )

    @Test
    fun survivesTheProcessWithEveryReason() = runTest {
        val phone = Phone(this)
        val reasons = listOf(
            null,
            RuleReason.EmergencyCallback,
            RuleReason.EmergencyNumber,
            RuleReason.Contact,
            RuleReason.ContactsUnavailable,
            RuleReason.BlockedNumber,
            RuleReason.HiddenNumber,
            RuleReason.Rule(RuleId("night:rule")),
            RuleReason.LikelySpam,
            RuleReason.UnknownCaller,
            RuleReason.NothingMatched,
        )
        val records = reasons.map {
            phone.time.advanceBy(Duration.ofSeconds(1))
            record(phone, it).also { one -> phone.journal.remember(RememberedCall(one, CallSignals(), CALLER)) }
        }
        phone.journal.persist()

        val later = ScreeningJournal(phone.store, phone.time)

        assertEquals(records.reversed(), later.recent())
        assertEquals(records[3], later.find(records[3].createdAt, null)?.record)
    }

    @Test
    fun keepsADoNotCallRegistryThroughARestart() = runTest {
        val phone = Phone(this)
        val match = registered("my\tregistry.csv").doNotCall!!
        val made = record(phone).copy(doNotCall = match)
        phone.journal.remember(RememberedCall(made, CallSignals(doNotCall = match), CALLER))
        phone.journal.persist()

        val restored = ScreeningJournal(phone.store, phone.time).find(made.createdAt, null)!!

        assertEquals("myregistry.csv", restored.signals.doNotCall?.sourceName)
        assertEquals(match.list, restored.signals.doNotCall?.list)
        assertEquals(match.importedAt, restored.signals.doNotCall?.importedAt)
    }

    @Test
    fun readsWhatWasSavedBeforeRegistriesWereKept() = runTest {
        val phone = Phone(this)
        val made = record(phone)
        phone.journal.remember(RememberedCall(made, CallSignals(), CALLER))
        phone.journal.persist()
        // An unregistered call is written as it always was.
        assertEquals(9, phone.store.values.getValue("journal").split('\t').size)

        assertNull(ScreeningJournal(phone.store, phone.time).find(made.createdAt, null)?.signals?.doNotCall)
    }

    @Test
    fun savesNoNumber() = runTest {
        val phone = Phone(this)
        phone.journal.remember(RememberedCall(record(phone), CallSignals(), CALLER))
        phone.journal.persist()

        assertFalse(phone.store.values.values.any { "4155550112" in it })
    }

    @Test
    fun findsByNumberOnlyForAMinuteAndOnlyInThisProcess() = runTest {
        val phone = Phone(this)
        val made = record(phone)
        phone.journal.remember(RememberedCall(made, CallSignals(likelySpam = true), CALLER))
        val otherTime = made.createdAt.plusMillis(5)

        assertEquals(made, phone.journal.find(otherTime, PhoneNumber("+1 (415) 555-0112"))?.record)
        assertNull(phone.journal.find(otherTime, PhoneNumber("+14155550113")))
        assertNull(phone.journal.find(otherTime, null))
        phone.journal.persist()
        assertNull(ScreeningJournal(phone.store, phone.time).find(otherTime, CALLER))

        phone.time.advanceBy(Duration.ofSeconds(61))
        assertNull(phone.journal.find(otherTime, CALLER))
    }

    @Test
    fun keepsOnlyTheNewestAndSkipsDamagedLines() = runTest {
        val phone = Phone(this)
        phone.store.values["journal"] = "nonsense\n1\t2\tBoom\t\t\t\t\t\t"
        val journal = ScreeningJournal(phone.store, phone.time, capacity = 3)
        repeat(5) {
            phone.time.advanceBy(Duration.ofSeconds(1))
            journal.remember(RememberedCall(record(phone), CallSignals(), null))
            journal.persist()
        }

        assertEquals(3, journal.recent().size)
        assertEquals(phone.time.now(), journal.recent().first().createdAt)
    }

    @Test
    fun notesOnlyEmergencyDials() = runTest {
        val phone = Phone(this)

        phone.emergency.noteDialed(CALLER)
        assertFalse(phone.emergency.callbackExpected(phone.incoming()))

        phone.emergency.noteDialed(EMERGENCY)
        assertTrue(phone.emergency.callbackExpected(phone.incoming()))
    }

    @Test
    fun stillExpectsACallbackAfterTheClockIsSetBack() = runTest {
        val phone = Phone(this)
        phone.emergency.noteDialed(EMERGENCY)

        phone.time.setNow(phone.time.now() - Duration.ofMinutes(30))

        assertTrue(phone.emergency.callbackExpected(phone.incoming()))
    }

    @Test
    fun noteDialedNeverThrows() = runTest {
        val phone = Phone(this)
        phone.emergencyNumbers = { error("no telephony") }
        phone.emergency.noteDialed(EMERGENCY)
        phone.emergencyNumbers = { true }
        phone.store.broken = true
        phone.emergency.noteDialed(EMERGENCY)
        phone.emergency.noteCallback(phone.incoming().copy(emergencyCallbackMode = true))
    }
}
