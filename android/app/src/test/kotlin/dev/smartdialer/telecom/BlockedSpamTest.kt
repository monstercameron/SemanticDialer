package dev.smartdialer.telecom

import dev.smartdialer.domain.rules.RuleReason
import dev.smartdialer.model.CallerVerification
import dev.smartdialer.model.RuleAction
import dev.smartdialer.platform.telecom.screening.CallTreatment
import dev.smartdialer.platform.telecom.screening.ScreeningOutcome
import dev.smartdialer.platform.telecom.screening.ScreeningRecord
import dev.smartdialer.platform.telecom.screening.ScreeningSource
import dev.smartdialer.testing.platform.TestTimeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

class BlockedSpamTest {
    private val time = TestTimeSource()
    private val journal = mutableListOf<ScreeningRecord>()
    private val shown = mutableListOf<Int>()
    private val report = BlockedSpamReport({ journal }, time) { shown += it }

    private fun record(
        reason: RuleReason = RuleReason.LikelySpam,
        treatment: CallTreatment = CallTreatment.Block,
        ago: Duration = Duration.ZERO,
    ) = ScreeningRecord(
        createdAt = time.now() - ago,
        decidedAt = time.now() - ago,
        treatment = treatment,
        reason = reason,
        wanted = RuleAction.Block,
        outcome = ScreeningOutcome.Decided,
        verification = CallerVerification.NotChecked,
        likelySpam = reason == RuleReason.LikelySpam,
        source = ScreeningSource.Screening,
    )

    @Test
    fun onlyBlockedSpamCounts() {
        assertTrue(isBlockedSpam(record()))
        assertFalse(isBlockedSpam(record(RuleReason.BlockedNumber)))
        assertFalse(isBlockedSpam(record(treatment = CallTreatment.Ring)))
        report.decided(record(RuleReason.HiddenNumber))
        assertTrue(shown.isEmpty())
    }

    @Test
    fun theDaysCallsAreCountedOnce() {
        // Noon, so that half an hour ago is today.
        time.setNow(Instant.parse("2026-12-01T12:00:00Z"))
        val earlier = record(ago = Duration.ofMinutes(30))
        val yesterday = record(ago = Duration.ofDays(1))
        journal += listOf(earlier, yesterday, record(RuleReason.BlockedNumber, ago = Duration.ofMinutes(5)))
        val latest = record()

        report.decided(latest)
        // Also when the journal already holds it.
        journal += latest
        report.decided(latest)

        assertEquals(listOf(2, 2), shown)
    }
}
