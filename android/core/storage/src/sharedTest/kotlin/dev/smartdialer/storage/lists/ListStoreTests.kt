package dev.smartdialer.storage.lists

import dev.smartdialer.domain.lists.ImportFailure
import dev.smartdialer.domain.lists.ImportLimits
import dev.smartdialer.domain.lists.ImportProgress
import dev.smartdialer.domain.lists.ImportedList
import dev.smartdialer.domain.lists.ImportedListId
import dev.smartdialer.domain.lists.ListImportRequest
import dev.smartdialer.domain.lists.ListImportResult
import dev.smartdialer.domain.lists.ListTarget
import dev.smartdialer.domain.lists.ListedCaller
import dev.smartdialer.domain.lists.NumberLookupResult
import dev.smartdialer.domain.rules.ContactStatus
import dev.smartdialer.domain.rules.DiallingPlan
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.NumberListKind
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.storage.db.KeyWrapper
import dev.smartdialer.storage.db.UnavailableReason
import dev.smartdialer.testing.platform.TestTimeSource
import dev.smartdialer.testing.platform.testAppDispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration

/** One list database and the key that wraps its data key. */
internal abstract class ListPlace {
    abstract val wrapper: KeyWrapper

    abstract fun openTables(): ListTables

    /** Everything stored, as raw bytes. */
    abstract fun storedBytes(): List<ByteArray>

    /** Loses the wrapping key, as moving the file to another phone would. */
    abstract fun loseKey()

    open fun destroy() = Unit
}

/** What the imported lists do, whichever database keeps them. */
abstract class ListStoreTests {
    internal abstract fun newPlace(): ListPlace

    private val places = mutableListOf<ListPlace>()
    private val opened = mutableListOf<ImportedNumberLists>()

    @After
    fun removeEverything() {
        opened.forEach { runCatching { it.close() } }
        places.forEach { it.destroy() }
    }

    private inner class Rig(private val test: TestScope, val place: ListPlace) {
        val files = mutableMapOf<FileRef, ByteArray>()
        val logged = mutableListOf<String>()
        val time = TestTimeSource()
        lateinit var tables: ListTables
        lateinit var lists: ImportedNumberLists

        /** Runs after the entries of a batch have been added. */
        var onAdded: (List<StoredEntry>) -> Unit = {}

        suspend fun tryOpen(): OpenListsResult = ImportedNumberLists.open(
            openTables = {
                val inner = place.openTables()
                tables = inner
                object : ListTables by inner {
                    override fun addEntries(generation: Long, entries: List<StoredEntry>): BooleanArray =
                        inner.addEntries(generation, entries).also { onAdded(entries) }
                }
            },
            wrapper = place.wrapper,
            dispatchers = testAppDispatchers(test.testScheduler),
            time = time,
            importing = { files[it]?.inputStream() },
            limits = ImportLimits(batchRows = 100),
            log = { logged.add(it) },
        )

        suspend fun open(): Rig {
            val result = tryOpen()
            assertTrue("The lists must open: $result $logged", result is OpenListsResult.Ready)
            lists = (result as OpenListsResult.Ready).lists
            opened.add(lists)
            return this
        }

        suspend fun import(
            text: String,
            target: ListTarget = ListTarget.New(NumberListKind.Spam),
            name: String = "list.csv",
            progress: (ImportProgress) -> Unit = {},
        ): ListImportResult {
            val file = FileRef(name)
            files[file] = text.toByteArray()
            val request = ListImportRequest(target, file, name, DiallingPlan.NorthAmerica)
            return lists.import(request, progress)
        }

        suspend fun imported(
            text: String,
            kind: NumberListKind = NumberListKind.Spam,
            name: String = "list.csv",
        ): ImportedList = (import(text, ListTarget.New(kind), name) as ListImportResult.Imported).list

        suspend fun identify(number: String, contact: ContactStatus = ContactStatus.NotContact): ListedCaller =
            lists.identify(PhoneNumber(number), contact, DiallingPlan.NorthAmerica)

        suspend fun isSpam(number: String) = identify(number).spam != null

        suspend fun lookUp(number: String) = lists.lookUp(PhoneNumber(number), DiallingPlan.NorthAmerica)

        suspend fun all() = lists.lists().first()
    }

    private fun TestScope.newRig() = Rig(this, newPlace().also { places.add(it) })

    private fun many(count: Int, from: Long = 3_000_000_000) = (0 until count).joinToString("\n") { "+1${from + it}" }

    @Test
    fun findsNumbersAndPrefixes() = runTest {
        val rig = newRig().open()
        val spam = rig.imported("4155550112\n+1 900*\n+442079460000\n", name = "spam.csv")
        rig.imported("number,name\n4155550112,Ann\n+1212*,New York\n", NumberListKind.CallerNames, "names.csv")

        listOf("+14155550112", "(415) 555-0112", "1 415 555 0112", "+1 900 555 0100", "+44 20 7946 0000").forEach {
            assertTrue(it, rig.isSpam(it))
        }
        listOf("+14155550113", "5550112", "+4155550112", "+44 20 7946 0001", "+1 800 555 0100").forEach {
            assertFalse(it, rig.isSpam(it))
        }
        val exact = rig.identify("415 555 0112")
        assertEquals("Ann", exact.callerName?.name)
        assertEquals("names.csv", exact.callerName?.source?.sourceName)
        assertEquals(spam.id, exact.spam?.list)
        assertEquals("spam.csv", exact.spam?.sourceName)
        assertFalse(exact.spam!!.byPrefix)
        val byPrefix = rig.identify("212 555 0100")
        assertEquals("New York", byPrefix.callerName?.name)
        assertTrue(byPrefix.callerName!!.source.byPrefix)
        assertNull(byPrefix.spam)
    }

    @Test
    fun aDoNotCallRegistryIsKeptApartFromSpam() = runTest {
        val rig = newRig().open()
        val registry = rig.imported("4155550112\n+1 900*\n", NumberListKind.DoNotCall, "registry.csv")

        assertEquals(1, registry.numbers)
        assertEquals(0, registry.prefixes)
        assertEquals(1, registry.invalid)
        val found = rig.identify("(415) 555-0112")
        assertEquals(registry.id, found.doNotCall?.list)
        assertEquals("registry.csv", found.doNotCall?.sourceName)
        assertNull(found.spam)
        assertNull(found.callerName)
        assertEquals(ListedCaller.Nothing, rig.identify("4155550112", ContactStatus.Contact))
        assertEquals(listOf(NumberListKind.DoNotCall), rig.all().map { it.kind })

        rig.lists.close()
        rig.open()
        assertEquals(registry.id, rig.identify("4155550112").doNotCall?.list)
        assertTrue(rig.lists.delete(registry.id))
        assertEquals(ListedCaller.Nothing, rig.identify("4155550112"))
    }

    @Test
    fun contactsEmergencyNumbersAndShortCodesNeverMatch() = runTest {
        val rig = newRig().open()
        rig.imported("4155550112,Mum\n+1911555*\n+1112555*\n", NumberListKind.CallerNames)
        rig.imported("4155550112\n911\n112\n72727\n9115550100\n")

        assertEquals(ListedCaller.Nothing, rig.identify("4155550112", ContactStatus.Contact))
        assertEquals(ListedCaller.Nothing, rig.identify("4155550112", ContactStatus.Unknown))
        listOf("911", "112", "999", "+911", "+1911", "72727", "*4155550112", "", "unknown").forEach {
            assertEquals(it, ListedCaller.Nothing, rig.identify(it))
        }
    }

    @Test
    fun aNumberOnlyTheListsKnowCanBeLookedUp() = runTest {
        val rig = newRig().open()
        val names = rig.imported("4155550112,Ann\n", NumberListKind.CallerNames, "names.csv")
        rig.imported("4155550113\n", name = "spam.csv")

        val listed = rig.lookUp("(415) 555-0112") as NumberLookupResult.Listed
        assertEquals(listOf("Ann"), listed.names.map { it.name })
        assertEquals("names.csv", listed.names.single().source.sourceName)
        assertNull(listed.spam)
        val spam = rig.lookUp("4155550113") as NumberLookupResult.Listed
        assertTrue(spam.names.isEmpty())
        assertEquals("spam.csv", spam.spam?.sourceName)

        assertEquals(NumberLookupResult.NotListed, rig.lookUp("4155550199"))
        listOf("911", "112", "72727", "unknown").forEach {
            assertEquals(it, NumberLookupResult.NotLookable, rig.lookUp(it))
        }
        rig.lists.setEnabled(names.id, false)
        assertEquals(NumberLookupResult.NotListed, rig.lookUp("4155550112"))
    }

    @Test
    fun aLookUpSaysWhenARegistryHasTheWholeNumber() = runTest {
        val rig = newRig().open()
        rig.imported("4155550112\n+1212*\n", NumberListKind.DoNotCall, "registry.csv")

        val listed = rig.lookUp("4155550112") as NumberLookupResult.Listed

        assertEquals("registry.csv", listed.doNotCall?.sourceName)
        assertNull(listed.spam)
        assertTrue(listed.names.isEmpty())
        // The start of a number says nothing about its registration.
        assertEquals(NumberLookupResult.NotListed, rig.lookUp("2125550100"))
    }

    @Test
    fun aLookUpGivesEveryNameTheListsDisagreeOn() = runTest {
        val rig = newRig().open()
        rig.imported("4155550112,Ann\n+1415555*,Exchange\n", NumberListKind.CallerNames, "first.csv")
        rig.time.advanceBy(Duration.ofDays(1))
        rig.imported("4155550112,Bob\n+1415*,ann\n", NumberListKind.CallerNames, "second.csv")

        val listed = rig.lookUp("4155550112") as NumberLookupResult.Listed

        // Whole numbers first, the newest list before the older; one name is given once.
        assertEquals(listOf("Bob", "Ann", "Exchange"), listed.names.map { it.name })
        assertEquals(listOf(false, false, true), listed.names.map { it.source.byPrefix })
    }

    @Test
    fun listsAreSwitchedOffAndDeletedOneByOne() = runTest {
        val rig = newRig().open()
        val start = rig.time.now()
        val first = rig.imported("4155550112\n4155550113", name = "first.csv")
        rig.time.advanceBy(Duration.ofDays(1))
        val second = rig.imported("4155550112\n2125550100", name = "second.csv")

        assertEquals(listOf(first, second), rig.all())
        assertEquals(start, first.importedAt)
        assertEquals(start.plus(Duration.ofDays(1)), second.importedAt)
        assertEquals(second.id, rig.identify("4155550112").spam?.list)

        assertTrue(rig.lists.setEnabled(second.id, false))
        assertEquals(first.id, rig.identify("4155550112").spam?.list)
        assertFalse(rig.isSpam("2125550100"))
        assertEquals(listOf(true, false), rig.all().map { it.enabled })
        assertTrue(rig.lists.setEnabled(second.id, true))
        assertTrue(rig.isSpam("2125550100"))

        assertTrue(rig.lists.delete(first.id))
        assertFalse(rig.isSpam("4155550113"))
        assertTrue(rig.isSpam("4155550112"))
        assertEquals(listOf(second.id), rig.all().map { it.id })
        assertTrue(rig.tables.leftovers().isEmpty())
        assertFalse(rig.lists.delete(first.id))
        assertFalse(rig.lists.setEnabled(first.id, true))
    }

    @Test
    fun replacingAListHappensAtOnce() = runTest {
        val rig = newRig().open()
        var oldEntry: ByteArray? = null
        rig.onAdded = { oldEntry = it.single().item }
        val old = rig.imported("4155550112", name = "old.csv")
        // While rows are being added, a search finds the old entries and none of the new ones.
        val seen = mutableListOf<Pair<Int, Int>>()
        rig.onAdded = { added ->
            seen.add(rig.tables.find(listOf(oldEntry!!)).size to rig.tables.find(added.map { it.item }).size)
        }
        rig.time.advanceBy(Duration.ofHours(1))

        val result = rig.import(many(1_000), ListTarget.Replace(old.id), "new.csv")

        val new = (result as ListImportResult.Imported).list
        assertEquals(List(10) { 1 to 0 }, seen)
        assertEquals(old.id, new.id)
        assertEquals("new.csv", new.sourceName)
        assertEquals(1_000, new.numbers)
        assertTrue(new.importedAt > old.importedAt)
        assertFalse(rig.isSpam("4155550112"))
        assertTrue(rig.isSpam("+13000000999"))
        assertEquals(listOf(new), rig.all())
        assertTrue(rig.tables.leftovers().isEmpty())
    }

    @Test
    fun aReplacedListStaysOffIfItWasOff() = runTest {
        val rig = newRig().open()
        val list = rig.imported("4155550112")
        rig.lists.setEnabled(list.id, false)

        rig.import("2125550100", ListTarget.Replace(list.id))

        assertFalse(rig.all().single().enabled)
        assertFalse(rig.isSpam("2125550100"))
    }

    @Test
    fun aFailedImportChangesNothing() = runTest {
        val rig = newRig().open()
        val old = rig.imported("4155550112")
        val replace = ListTarget.Replace(old.id)

        suspend fun fails(reason: ImportFailure, result: ListImportResult) {
            assertEquals(reason, (result as ListImportResult.Failed).reason)
            assertEquals(listOf(old), rig.all())
            assertTrue(rig.isSpam("4155550112"))
            assertTrue(rig.tables.leftovers().isEmpty())
        }

        fails(ImportFailure.NoNumbers, rig.import("nothing", replace))
        fails(ImportFailure.NotText, rig.import(many(500) + "\u0000", replace))
        fails(ImportFailure.ListGone, rig.import("2125550100", ListTarget.Replace(ImportedListId(99))))
        val missing = ListImportRequest(replace, FileRef("missing"), "missing")
        fails(ImportFailure.CannotOpen, rig.lists.import(missing))
        var batches = 0
        rig.onAdded = { check(++batches < 3) { "The phone is full." } }
        fails(ImportFailure.Storage, rig.import(many(1_000), replace))
        assertFalse(rig.isSpam("+13000000000"))
    }

    @Test
    fun aCancelledImportChangesNothing() = runTest {
        val rig = newRig().open()
        val old = rig.imported("4155550112")
        lateinit var job: Job
        var batches = 0
        var outcome: Throwable? = null
        rig.onAdded = { if (++batches == 3) job.cancel() }

        job = launch {
            outcome = runCatching { rig.import(many(1_000), ListTarget.Replace(old.id)) }.exceptionOrNull()
        }
        job.join()

        assertTrue("$outcome", outcome is CancellationException)
        assertEquals(3, batches)
        assertEquals(listOf(old), rig.all())
        assertTrue(rig.isSpam("4155550112"))
        assertFalse(rig.isSpam("+13000000000"))
        assertTrue(rig.tables.leftovers().isEmpty())
        // The next import is not held up.
        rig.onAdded = {}
        assertTrue(rig.import("2125550100") is ListImportResult.Imported)
    }

    @Test
    fun deletingAListBeingReplacedLeavesNothing() = runTest {
        val rig = newRig().open()
        val old = rig.imported("4155550112")
        // Removed between two batches, as a deletion during a long import is.
        val result = rig.import(many(1_000), ListTarget.Replace(old.id)) { rig.tables.removeList(old.id.value) }

        assertEquals(ImportFailure.ListGone, (result as ListImportResult.Failed).reason)
        assertTrue(rig.all().isEmpty())
        assertTrue(rig.tables.leftovers().isEmpty())
    }

    @Test
    fun listsLastAndAnInterruptedImportIsCleanedAway() = runTest {
        val rig = newRig().open()
        val list = rig.imported("4155550112,Ann", NumberListKind.CallerNames)
        // As a process killed in the middle of an import leaves it.
        val generation = rig.tables.newGeneration()
        rig.tables.addEntries(generation, listOf(StoredEntry(ByteArray(16) { 1 }, null)))
        rig.lists.close()

        rig.open()

        assertEquals(listOf(list), rig.all())
        assertEquals("Ann", rig.identify("4155550112").callerName?.name)
        assertEquals(listOf(generation), rig.tables.leftovers())
        rig.lists.cleanUp()
        assertTrue(rig.tables.leftovers().isEmpty())
    }

    @Test
    fun numbersAndNamesAreNotStoredOrLoggedInTheClear() = runTest {
        val rig = newRig().open()
        rig.imported("+14155550177,Secret caller\n+1900555*,Secret block", NumberListKind.CallerNames, "secret.csv")
        rig.identify("+14155550177")

        val stored = rig.place.storedBytes()
        assertTrue(stored.isNotEmpty())
        listOf("Secret", "secret", "5550177", "900555").forEach { secret ->
            assertFalse(secret, stored.any { it.holds(secret.toByteArray()) })
            assertFalse(secret, rig.logged.any { secret in it })
        }
    }

    private fun ByteArray.holds(part: ByteArray): Boolean =
        (0..size - part.size).any { start -> part.indices.all { this[start + it] == part[it] } }

    @Test
    fun aLostKeyIsNeverReplaced() = runTest {
        val rig = newRig().open()
        rig.imported("4155550112")
        val wrapped = rig.tables.wrappedKey()!!
        rig.lists.close()
        rig.place.loseKey()

        val result = rig.tryOpen()

        assertEquals(UnavailableReason.KeyUnavailable, (result as OpenListsResult.Unavailable).reason)
        val tables = rig.place.openTables()
        assertTrue(wrapped.contentEquals(tables.wrappedKey()))
        assertEquals(1, tables.lists().size)
        tables.close()
    }
}
