package dev.smartdialer.feature.everyday

import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.time.ZoneOffset
import java.util.Locale

class ListLogicTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val zone = ZoneOffset.UTC

    @Test
    fun runsBreakOnAnotherPersonKindOrDay() {
        val calls = listOf(
            call("a", ADA, CallKind.Outgoing, Duration.ofHours(1)),
            call("b", ADA, CallKind.Outgoing, Duration.ofHours(2)),
            call("c", ADA, CallKind.Missed, Duration.ofHours(3)),
            call("d", BEN, CallKind.Missed, Duration.ofHours(4)),
            call("e", BEN, CallKind.Missed, Duration.ofHours(30)),
        )

        val runs = callRuns(calls, zone)

        assertEquals(listOf(2, 1, 1, 1), runs.map { it.count })
        assertEquals(CallId("a"), runs.first().latest.id)
    }

    @Test
    fun hiddenCallersAreNeverJoined() {
        val hidden = call("a", ADA, CallKind.Missed, Duration.ofHours(1)).copy(party = Party.Hidden)

        val runs = callRuns(listOf(hidden, hidden.copy(id = CallId("b"))), zone)

        assertEquals(listOf(1, 1), runs.map { it.count })
        assertNull(whoIs(Party.Hidden, emptyMap()).id)
    }

    @Test
    fun aMessageBelongsToTheMissedCallJustBeforeIt() {
        val missed = call("missed", BEN, CallKind.Missed, Duration.ofHours(1))
        val left = message("m", missed, "Hello")

        assertNotNull(messageFor(missed, listOf(left)))
        assertNull(messageFor(missed.copy(kind = CallKind.Incoming), listOf(left)))
        assertNull(messageFor(missed, listOf(left.copy(receivedAt = missed.startedAt.plusSeconds(3600)))))
        // A message that names its call belongs to no other.
        assertNull(messageFor(missed, listOf(left.copy(call = CallId("another")))))
        assertNotNull(
            messageFor(missed.copy(kind = CallKind.Screened), listOf(left.copy(call = missed.id))),
        )
    }

    @Test
    fun onlyNumbersStandForAPersonWithoutAContact() {
        assertNotNull(personFromNumber(PersonId("+14155550100")))
        assertNull(personFromNumber(PersonId("0r1-4F2E")))
        assertNull(personFromNumber(PersonId("---")))
    }

    @Test
    fun weekdaysNameThePastWeekOnly() {
        fun day(ago: Long) = recentWeekday(NOW.minus(Duration.ofDays(ago)), NOW, zone, Locale.US)

        assertNull(day(0))
        assertNull(day(1))
        assertEquals("Fri", day(4))
        assertEquals("Tue", day(7))
        assertNull(day(8))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun theClockTurnsAtMidnightAndWhenThePageReturns() = main.run {
        val time = main.time()
        val clock = DayClock(time)
        val seen = watch(clock.now.stateIn(backgroundScope, SharingStarted.Eagerly, NOW))
        assertEquals(NOW, seen())

        advanceTimeBy(Duration.ofHours(12).toMillis() + 2_000)
        runCurrent()
        assertEquals(DayGroup.Yesterday, dayGroup(NOW, seen(), zone))

        time.setNow(NOW.plus(Duration.ofDays(9)))
        clock.refresh()
        assertEquals(DayGroup.Older, dayGroup(NOW, seen(), zone))
    }
}
