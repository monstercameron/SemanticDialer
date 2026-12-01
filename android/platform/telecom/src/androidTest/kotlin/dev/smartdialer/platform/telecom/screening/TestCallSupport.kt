// The app's side of screening, as the device tests provide it.

package dev.smartdialer.platform.telecom.screening

import android.app.Application
import dev.smartdialer.domain.lists.CallerLists
import dev.smartdialer.domain.lists.ImportedListId
import dev.smartdialer.domain.lists.ListCandidate
import dev.smartdialer.domain.lists.ListMatch
import dev.smartdialer.domain.lists.ListRead
import dev.smartdialer.domain.lists.ListStaging
import dev.smartdialer.domain.lists.NumberKey
import dev.smartdialer.domain.lists.listedCaller
import dev.smartdialer.domain.lists.lookupKeys
import dev.smartdialer.domain.lists.readList
import dev.smartdialer.domain.rules.DiallingPlan
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.GestureSettings
import dev.smartdialer.model.NumberListKind
import dev.smartdialer.model.Party
import dev.smartdialer.platform.telecom.CallData
import dev.smartdialer.platform.telecom.CallModule
import dev.smartdialer.platform.telecom.CallModuleOwner
import kotlinx.coroutines.runBlocking
import java.time.Instant
import java.util.concurrent.LinkedBlockingQueue

/**
 * The user's choices for a test. A list file is read by the app's own importer and matched by its
 * own keys; only where the entries are kept differs (the real database has its own device tests).
 */
internal class TestCallData : CallData {
    @Volatile
    var config = BlockingConfig()

    private val entries = mutableMapOf<NumberKey, MutableList<ListCandidate>>()
    private var lists = 0L

    /** What the module told the app after each decision. */
    val kept = LinkedBlockingQueue<ScreeningRecord>()

    @Synchronized
    fun import(kind: NumberListKind, name: String, text: String) {
        val id = ImportedListId(++lists)
        val staging = ListStaging { rows ->
            rows.forEach { row ->
                val match = ListMatch(id, name, Instant.EPOCH, row.label, row.key.isPrefix)
                entries.getOrPut(row.key) { mutableListOf() }.add(ListCandidate(kind, row.key, match))
            }
            BooleanArray(rows.size) { true }
        }
        val read = runBlocking { readList(text.byteInputStream(), kind, DiallingPlan.NorthAmerica, staging) }
        check(read is ListRead.Complete) { "The test list must import: $read" }
    }

    @Synchronized
    fun reset() {
        config = BlockingConfig()
        entries.clear()
        kept.clear()
    }

    @Synchronized
    private fun find(keys: List<NumberKey>) = keys.flatMap { entries[it].orEmpty() }

    override suspend fun blockingConfig() = config

    override val callerLists = CallerLists { number, contact, home ->
        listedCaller(contact, find(lookupKeys(number, home)))
    }

    override fun homePlan() = DiallingPlan.NorthAmerica

    override suspend fun gestureSettings() = GestureSettings(flipToSilence = false, pocketProtection = false)

    override suspend fun screened(record: ScreeningRecord, party: Party) {
        kept.add(record)
    }
}

/** The test APK's application, which the real screening service asks for its module. */
class TestCallApplication :
    Application(),
    CallModuleOwner {
    internal val data = TestCallData()

    override val callModule by lazy { CallModule(this, data) { true } }
}
