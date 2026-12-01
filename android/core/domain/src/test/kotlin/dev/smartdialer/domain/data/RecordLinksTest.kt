package dev.smartdialer.domain.data

import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.SavedCall
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.Instant

class RecordLinksTest {
    private val start = Instant.parse("2026-03-10T14:00:00Z")
    private val ada = Party.Known(PhoneNumber("+1 512 555 0134"))
    private val bo = Party.Known(PhoneNumber("+1 512 555 0199"))

    private fun entry(
        id: String,
        after: Long,
        party: Party = ada,
        kind: CallKind = CallKind.Incoming,
        seconds: Long = 60,
    ) = CallEntry(CallId(id), party, kind, start.plusSeconds(after), Duration.ofSeconds(seconds))

    private fun record(after: Long, party: Party = ada) =
        SavedCall(party, start.plusSeconds(after), Duration.ofSeconds(60))

    private fun link(calls: List<CallEntry>, vararg saved: Pair<String, SavedCall>) =
        linkRecords(calls, saved.associate { CallId(it.first) to it.second }).map { it.key.value to it.value.value }
            .toMap()

    @Test
    fun aRecordBelongsToTheCallThatBeganJustBeforeIt() {
        val calls = listOf(entry("later", 600), entry("first", 0))
        assertEquals(mapOf("live:1" to "first"), link(calls, "live:1" to record(20)))
        assertEquals(mapOf("live:2" to "later"), link(calls, "live:2" to record(598)))
    }

    @Test
    fun theUnansweredTryBeforeARedialTakesNothing() {
        val tried = entry("tried", 0, kind = CallKind.Outgoing, seconds = 0)
        val answered = entry("answered", 30, kind = CallKind.Outgoing)
        assertEquals(mapOf("live:1" to "answered"), link(listOf(answered, tried), "live:1" to record(40)))
        val missed = entry("missed", 35, kind = CallKind.Missed, seconds = 0)
        assertEquals(mapOf("live:1" to "answered"), link(listOf(missed, answered), "live:1" to record(40)))
    }

    @Test
    fun anotherNumberOrAnotherTimeIsNotLinked() {
        val calls = listOf(entry("call", 0))
        assertEquals(emptyMap<String, String>(), link(calls, "a" to record(10, bo)))
        assertEquals(emptyMap<String, String>(), link(calls, "b" to record(-60)))
        assertEquals(emptyMap<String, String>(), link(calls, "c" to record(600)))
        assertEquals(emptyMap<String, String>(), link(calls, "d" to record(10, Party.Hidden)))
    }

    @Test
    fun theSameNumberWrittenAnotherWayAndHiddenNumbersMatch() {
        val national = Party.Known(PhoneNumber("(512) 555-0134"))
        assertEquals(mapOf("a" to "call"), link(listOf(entry("call", 0)), "a" to record(10, national)))
        val hidden = listOf(entry("hidden", 0, Party.Hidden))
        assertEquals(mapOf("b" to "hidden"), link(hidden, "b" to record(10, Party.Hidden)))
    }

    @Test
    fun aRecordUnderTheCallsOwnIdStaysWithIt() {
        val calls = listOf(entry("log:1", 0), entry("log:2", 30))
        assertEquals(mapOf("log:1" to "log:1"), link(calls, "log:1" to record(40)))
    }
}
