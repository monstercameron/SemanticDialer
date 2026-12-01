package dev.smartdialer.androiddata

import android.provider.CallLog.Calls
import dev.smartdialer.androiddata.calllog.AndroidCallLogRepository
import dev.smartdialer.androiddata.calllog.CALL_PAGE
import dev.smartdialer.androiddata.calllog.CallPlaces
import dev.smartdialer.androiddata.calllog.callIdOf
import dev.smartdialer.androiddata.calllog.callsQuery
import dev.smartdialer.androiddata.calllog.groupByDay
import dev.smartdialer.androiddata.calllog.startOf
import dev.smartdialer.androiddata.contacts.AndroidContactRepository
import dev.smartdialer.androiddata.provider.Table
import dev.smartdialer.domain.data.CallFilter
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.Contact
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonNumber
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.SimId
import dev.smartdialer.testing.platform.testAppDispatchers
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class CallLogTest {
    private val phone = FakeProvider()

    private class Both(val contacts: AndroidContactRepository, val log: AndroidCallLogRepository)

    private fun TestScope.repositories(): Both {
        val dispatchers = testAppDispatchers(testScheduler)
        val contacts = AndroidContactRepository(phone, dispatchers)
        return Both(contacts, AndroidCallLogRepository(phone, contacts.matching, CallPlaces.None, dispatchers))
    }

    private suspend fun AndroidCallLogRepository.all(filter: CallFilter = CallFilter(), limit: Int = 10_000) =
        calls(filter, limit).first()

    @Test
    fun asksOnlyForTheKindsWanted() {
        val all = callsQuery(emptySet(), 20, 40)!!
        assertEquals("type != ?", all.selection)
        assertEquals(listOf(Calls.VOICEMAIL_TYPE.toString()), all.args)
        assertEquals(20, all.limit)
        assertEquals(40, all.offset)
        // A limit in the sort order is refused by Android.
        assertFalse("LIMIT" in all.sort!!.uppercase())
        val some = callsQuery(setOf(CallKind.Missed, CallKind.Incoming), 20, 0)!!
        assertEquals("type IN (?,?,?)", some.selection)
        assertEquals(listOf("1", "3", "7"), some.args)
        // Android records no screened calls.
        assertNull(callsQuery(setOf(CallKind.Screened), 20, 0))
    }

    @Test
    fun readsRows() = runTest {
        phone.addCall(1_000, "", presentation = Calls.PRESENTATION_RESTRICTED)
        phone.addCall(2_000, "4155550112", presentation = Calls.PRESENTATION_PAYPHONE)
        phone.addCall(3_000, "-1")
        phone.addCall(4_000, type = Calls.VOICEMAIL_TYPE)
        phone.addCall(5_000, "(415) 555-0112", type = Calls.MISSED_TYPE, new = 1, read = 0).apply {
            put(Calls.PHONE_ACCOUNT_ID, "2")
            put(Calls.PHONE_ACCOUNT_COMPONENT_NAME, "com.android.phone/Service")
            put(Calls.DURATION, -5L)
        }
        phone.addCall(6_000, type = Calls.MISSED_TYPE, new = 1, read = 1)
        val calls = repositories().log.all()
        assertEquals(listOf(6_000L, 5_000L, 3_000L, 2_000L, 1_000L), calls.map { it.startedAt.toEpochMilli() })
        assertTrue(calls[0].seen)
        val missed = calls[1]
        assertEquals(Party.Known(PhoneNumber("(415) 555-0112")), missed.party)
        assertEquals(CallKind.Missed, missed.kind)
        assertFalse(missed.seen)
        assertEquals(SimId("com.android.phone/Service|2"), missed.sim)
        assertEquals(Duration.ZERO, missed.duration)
        assertEquals(List(3) { Party.Hidden }, calls.drop(2).map { it.party })
    }

    @Test
    fun keepsTheIdWhenAndroidRewritesTheRow() = runTest {
        val call = phone.addCall(1_000, "415 555 0112")
        val log = repositories().log
        val id = log.all().single().id
        // Restored or copied: another row id and another account, the number written differently.
        call[Calls._ID] = 900L
        call[Calls.PHONE_ACCOUNT_ID] = "changed"
        call[Calls.NUMBER] = "4155550112"
        assertEquals(id, log.call(id).first()?.id)
        assertEquals(1_000L, startOf(id))
        assertFalse("4155550112" in id.value)
        assertNotEquals(callIdOf(1_000, "4155550112"), callIdOf(1_000, "4155550113"))
        assertNull(startOf(CallId("sample:call")))
    }

    @Test
    fun readsALongLogInPages() = runTest {
        repeat(1_000) { phone.addCall(it.toLong()) }
        val log = repositories().log
        val calls = log.all(limit = 450)
        assertEquals((999 downTo 550).map { it.toLong() }, calls.map { it.startedAt.toEpochMilli() })
        val pages = phone.reads.filter { it.table == Table.Calls }
        assertEquals(listOf(0, 200, 400), pages.map { it.offset })
        assertTrue(pages.all { it.limit <= CALL_PAGE })
        assertEquals(emptyList<CallEntry>(), log.all(limit = 0))
        assertEquals(emptyList<CallEntry>(), log.all(limit = -1))
    }

    @Test
    fun searchesPastTheFirstPageForAFilter() = runTest {
        phone.addCall(1, "5105550134")
        repeat(500) { phone.addCall(it + 10L) }
        val found = repositories().log.all(CallFilter(person = PersonId("5105550134")), limit = 5)
        assertEquals(1L, found.single().startedAt.toEpochMilli())
    }

    @Test
    fun stopsWhenAProviderIgnoresPaging() = runTest {
        repeat(300) { phone.addCall(it.toLong()) }
        phone.ignoresPaging = true
        assertEquals(300, repositories().log.all(CallFilter(contactsOnly = false), limit = 1_000).size)
    }

    @Test
    fun namesCallersFromContactsHoweverTheNumberIsWritten() = runTest {
        phone.addContact(Contact(PersonId("ada"), "Ada", listOf(PersonNumber(PhoneNumber("+1 415 555 0112")))))
        repeat(3) { phone.addCall(it.toLong(), "4155550112") }
        repeat(3) { phone.addCall(it + 10L, "7075550190") }
        val calls = repositories().log.all()
        assertEquals(3, calls.count { (it.party as Party.Known).person == PersonId("ada") })
        // An unknown number is asked about once, in each way of writing it.
        assertEquals(3, phone.reads.count { it.table is Table.PhoneLookup })
    }

    @Test
    fun renamesCallsWhenContactsChange() = runTest {
        phone.addCall(1, "4155550112")
        val log = repositories().log
        val named = async(start = CoroutineStart.UNDISPATCHED) {
            log.calls(limit = 5).first { calls -> calls.any { (it.party as Party.Known).person != null } }
        }
        runCurrent()
        phone.addContact(Contact(PersonId("ada"), "Ada", listOf(PersonNumber(PhoneNumber("4155550112")))))
        assertEquals(1, named.await().size)
    }

    @Test
    fun showsCallsAndroidAdds() = runTest {
        val log = repositories().log
        val seen = async(start = CoroutineStart.UNDISPATCHED) { log.calls(limit = 5).first { it.isNotEmpty() } }
        runCurrent()
        phone.addCall(1)
        assertEquals(1, seen.await().size)
        log.close()
    }

    @Test
    fun deletesAndMarksMoreThanOneQueryHolds() = runTest {
        repeat(1_200) { phone.addCall(it.toLong(), type = Calls.MISSED_TYPE, new = 1, read = 0) }
        val log = repositories().log
        val ids = log.all().map { it.id }
        assertEquals(WriteResult.Done(700), log.tryMarkSeen(ids.take(700).toSet()))
        assertEquals(WriteResult.Done(0), log.tryMarkSeen(ids.take(700).toSet()))
        assertEquals(700, log.all().count { it.seen })
        assertEquals(WriteResult.Done(1_100), log.tryDelete(ids.take(1_100).toSet()))
        assertEquals(100, log.all().size)
        assertEquals(WriteResult.Done(0), log.tryDelete(setOf(ids.first(), CallId("other"))))
    }

    @Test
    fun deletesOnlyTheCallNamedAmongThoseAtTheSameTime() = runTest {
        phone.addCall(1, "4155550112")
        phone.addCall(1, "5105550134")
        val log = repositories().log
        log.delete(setOf(callIdOf(1, "4155550112")))
        assertEquals("5105550134", phone.calls.single()[Calls.NUMBER])
    }

    @Test
    fun saysWhyWhenTheLogMayNotBeUsed() = runTest {
        phone.addCall(1)
        phone.denied += listOf("android.permission.READ_CALL_LOG", "android.permission.WRITE_CALL_LOG")
        val log = repositories().log
        val id = callIdOf(1, "7075550190")
        val missing = DataResult.Unavailable(
            UnavailableReason.PermissionMissing("android.permission.READ_CALL_LOG"),
        )
        assertEquals(missing, log.callsResult(limit = 5).first())
        assertEquals(missing, log.callResult(id).first())
        assertEquals(emptyList<CallEntry>(), log.all())
        assertNull(log.call(id).first())
        assertEquals(emptyList<Any>(), log.places().first())
        log.delete(setOf(id))
        log.deleteHistory(PersonId("7075550190"))
        log.markSeen(setOf(id))
        val noWrite = WriteResult.Unavailable(
            UnavailableReason.PermissionMissing("android.permission.WRITE_CALL_LOG"),
        )
        assertEquals(noWrite, log.tryDelete(setOf(id)))
        assertEquals(noWrite, log.tryDeleteHistory(PersonId("7075550190")))
        assertEquals(noWrite, log.tryMarkSeen(setOf(id)))
        assertEquals(1, phone.calls.size)
    }

    @Test
    fun listsNumbersWithoutTheContacts() = runTest {
        phone.addContact(Contact(PersonId("ada"), "Ada", listOf(PersonNumber(PhoneNumber("7075550190")))))
        phone.addCall(1)
        phone.denied += "android.permission.READ_CONTACTS"
        val log = repositories().log
        assertEquals(Party.Known(PhoneNumber("7075550190")), log.all().single().party)
        assertEquals(emptyList<CallEntry>(), log.all(CallFilter(contactsOnly = true)))
        assertTrue(log.tryDeleteHistory(PersonId("ada")) is WriteResult.Unavailable)
        assertEquals(WriteResult.Done(1), log.tryDeleteHistory(PersonId("7075550190")))
    }

    @Test
    fun saysWhenAndroidDoesNotAnswer() = runTest {
        phone.failing = true
        val failed = DataResult.Unavailable(UnavailableReason.ProviderFailed)
        val log = repositories().log
        assertEquals(failed, log.callsResult(limit = 5).first())
        assertEquals(WriteResult.Unavailable(UnavailableReason.ProviderFailed), log.tryDelete(setOf(callIdOf(1, ""))))
    }

    @Test
    fun groupsByDayAndByCallerInARow() {
        var count = 0
        fun call(at: String, number: String?, kind: CallKind = CallKind.Incoming) = CallEntry(
            CallId("${count++}"),
            number?.let { Party.Known(PhoneNumber(it)) } ?: Party.Hidden,
            kind,
            Instant.parse(at),
        )
        val calls = listOf(
            call("2026-03-02T10:00:00Z", "1"),
            call("2026-03-02T09:00:00Z", "1"),
            call("2026-03-02T08:00:00Z", "1", CallKind.Missed),
            call("2026-03-02T07:00:00Z", null),
            call("2026-03-02T06:00:00Z", null),
            call("2026-03-02T00:30:00Z", "2"),
            call("2026-03-01T23:30:00Z", "2"),
        )
        val utc = groupByDay(calls, ZoneOffset.UTC)
        assertEquals(listOf("2026-03-02", "2026-03-01"), utc.map { it.date.toString() })
        assertEquals(listOf(2, 1, 1, 1, 1), utc[0].groups.map { it.count })
        assertEquals(calls[0], utc[0].groups[0].latest)
        // An hour ahead, the last two calls are on one day.
        val ahead = groupByDay(calls, ZoneId.of("+01:00"))
        assertEquals(1, ahead.size)
        assertEquals(listOf(2, 1, 1, 1, 2), ahead[0].groups.map { it.count })
        assertEquals(emptyList<Any>(), groupByDay(emptyList(), ZoneOffset.UTC))
    }
}
