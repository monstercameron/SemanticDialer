package dev.smartdialer.feature.settings.rule

import dev.smartdialer.domain.rules.DiallingPlan
import dev.smartdialer.feature.settings.call
import dev.smartdialer.feature.settings.contact
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.CallRule
import dev.smartdialer.model.RuleAction
import dev.smartdialer.model.RuleId
import dev.smartdialer.model.RuleMatch
import dev.smartdialer.model.RuleSchedule
import dev.smartdialer.testing.data.FakeContactRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

class MatchCounterTest {
    private val now = Instant.parse("2026-03-15T12:00:00Z")
    private val contacts = FakeContactRepository()
    private val counter = MatchCounter(contacts, DiallingPlan.NorthAmerica)

    private fun ago(days: Long, hours: Long = 0) = now.minus(Duration.ofDays(days).plusHours(hours))

    private fun rule(match: RuleMatch, schedule: RuleSchedule = RuleSchedule.Always) =
        CallRule(RuleId("r"), match, RuleAction.Block, schedule)

    @Test
    fun onlyIncomingCallsOfTheLastThirtyDaysCount() = runTest {
        val calls = listOf(
            call("1", "+1 900 555 0100", ago(1)),
            call("2", "(900) 555-0101", ago(29), CallKind.Missed),
            call("3", "+1 900 555 0102", ago(31)),
            call("4", "+1 900 555 0103", ago(2), CallKind.Outgoing),
            call("5", "+1 415 555 0104", ago(2)),
            call("6", null, ago(2)),
        )
        assertEquals(2, counter.count(rule(RuleMatch.Prefix("+1 900")), calls, now, ZoneOffset.UTC))
    }

    @Test
    fun contactsAreNeverCounted() = runTest {
        contacts.put(contact("Ada", "+19005550100"))
        val calls = listOf(call("1", "+19005550100", ago(1)), call("2", "+19005550101", ago(1)))

        assertEquals(1, counter.count(rule(RuleMatch.NotInContacts), calls, now, ZoneOffset.UTC))
    }

    @Test
    fun eachCallIsJudgedAtItsOwnTimeOfDay() = runTest {
        // Noon, and eleven at night.
        val calls = listOf(call("1", "+19005550100", ago(1)), call("2", "+19005550100", ago(1, hours = 13)))
        val nights = rule(RuleMatch.NotInContacts, RuleSchedule.Nights)

        assertEquals(1, counter.count(nights, calls, now, ZoneOffset.UTC))
    }

    @Test
    fun aRepeatLooksOnlyAtEarlierCalls() = runTest {
        val first = ago(3)
        val calls = listOf(
            call("2", "+19005550100", first.plusSeconds(60)),
            call("1", "+19005550100", first),
            call("3", "+19005550101", first.plusSeconds(90)),
        )
        assertEquals(1, counter.count(rule(RuleMatch.Repeat()), calls, now, ZoneOffset.UTC))
    }
}
