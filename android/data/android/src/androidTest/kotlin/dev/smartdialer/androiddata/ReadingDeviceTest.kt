package dev.smartdialer.androiddata

import android.Manifest
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import dev.smartdialer.domain.data.CallFilter
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.PhoneNumber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Reads the phone's own contacts, call log and SIMs. Nothing is added, changed, deleted or
 * dialed, and nothing read is printed. It holds on an empty phone and shows more on a filled one.
 */
@RunWith(AndroidJUnit4::class)
class ReadingDeviceTest {
    // Only the permissions to read.
    @get:Rule
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.READ_CALL_LOG,
        Manifest.permission.READ_PHONE_STATE,
    )

    private val data = AndroidData(
        InstrumentationRegistry.getInstrumentation().targetContext,
        AppDispatchers(Dispatchers.Main, Dispatchers.IO, Dispatchers.Default),
    )

    @After
    fun close() = data.close()

    private fun <T> read(block: suspend () -> T): T = runBlocking { withTimeout(TIMEOUT) { block() } }

    private fun <T> DataResult<T>.ready(): T {
        assertTrue("Unavailable: ${(this as? DataResult.Unavailable)?.reason}", this is DataResult.Ready)
        return (this as DataResult.Ready).value
    }

    @Test
    fun listsContacts() = read {
        val all = data.contacts.contactsResult().first().ready()
        assertEquals(all.size, all.map { it.id }.toSet().size)
        assertTrue(data.contacts.contactsResult(limit = 3).first().ready().size <= 3)
        assertTrue(data.contacts.favoritesResult().first().ready().all { it.favorite })
        assertTrue(data.contacts.dialMatchesResult("2", 5).first().ready().size <= 5)
        data.contacts.contactsResult("a").first().ready()
        val someone = all.firstOrNull { it.numbers.isNotEmpty() } ?: return@read
        assertEquals(someone.id, data.contacts.personResult(someone.id).first().ready()?.id)
        // Another contact may share the number, so only that someone is found.
        assertTrue(data.contacts.lookupResult(someone.numbers.first().number).ready() != null)
        someone.photo?.let { data.contactPhotos.read(it).ready() }
        Unit
    }

    @Test
    fun answersAnyNumber() = read {
        listOf("+15555550100", "#31#5555550100", "a b/c?d", "").forEach {
            data.contacts.lookupResult(PhoneNumber(it)).ready()
        }
    }

    @Test
    fun listsCalls() = read {
        val calls = data.callLog.callsResult(limit = 500).first().ready()
        assertTrue(calls.size <= 500)
        assertEquals(calls.sortedByDescending { it.startedAt }, calls)
        assertEquals(calls.take(2), data.callLog.callsResult(limit = 2).first().ready())
        CallKind.entries.forEach { kind ->
            val some = data.callLog.callsResult(CallFilter(kinds = setOf(kind)), 5).first().ready()
            assertTrue(some.all { it.kind == kind })
        }
        data.callLog.callsResult(CallFilter(contactsOnly = true), 5).first().ready()
        calls.firstOrNull()?.let { assertEquals(it.id, data.callLog.callResult(it.id).first().ready()?.id) }
        Unit
    }

    @Test
    fun listsSims() = read {
        val sims = data.sims.sims().ready()
        assertEquals(sims.size, sims.map { it.id }.toSet().size)
    }

    private companion object {
        const val TIMEOUT = 20_000L
    }
}
