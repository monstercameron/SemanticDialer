package dev.smartdialer.storage.lists

import android.content.Context
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.smartdialer.domain.lists.ImportLimits
import dev.smartdialer.domain.lists.ListImportRequest
import dev.smartdialer.domain.lists.ListImportResult
import dev.smartdialer.domain.lists.ListTarget
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.domain.rules.ContactStatus
import dev.smartdialer.domain.rules.DiallingPlan
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.NumberListKind
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.storage.db.KeyWrapper
import dev.smartdialer.storage.db.KeystoreKeyWrapper
import dev.smartdialer.testing.platform.TestTimeSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.security.KeyStore
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// The shared tests, against Android's own SQLite and Keystore, and the speed of the lookup made
// while a call rings.

private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

private class DeviceListPlace : ListPlace() {
    private val unique = UUID.randomUUID().toString()
    val name = "test-lists-$unique.db"
    private val alias = "smartdialer.test.lists.$unique"

    override val wrapper: KeyWrapper = object : KeyWrapper {
        override fun wrap(key: ByteArray) = KeystoreKeyWrapper(alias).wrap(key)

        override fun unwrap(wrapped: ByteArray) = KeystoreKeyWrapper(alias).unwrap(wrapped)
    }

    override fun openTables(): SqliteListTables = SqliteListTables.open(context, name)

    /** The database file with its journals. */
    override fun storedBytes(): List<ByteArray> = context.getDatabasePath(name).parentFile!!
        .listFiles { it -> it.name.startsWith(name) }!!
        .map { it.readBytes() }

    override fun loseKey() {
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(alias)
    }

    override fun destroy() {
        context.deleteDatabase(name)
        loseKey()
    }
}

@RunWith(AndroidJUnit4::class)
class DeviceListStoreTest : ListStoreTests() {
    override fun newPlace(): ListPlace = DeviceListPlace()
}

@RunWith(AndroidJUnit4::class)
class DeviceListLookupTest {
    private val real = AppDispatchers(Dispatchers.Main, Dispatchers.IO, Dispatchers.Default)
    private val home = DiallingPlan.NorthAmerica

    private fun withPlace(test: suspend (DeviceListPlace) -> Unit) {
        val place = DeviceListPlace()
        try {
            runBlocking { test(place) }
        } finally {
            place.destroy()
        }
    }

    private suspend fun open(place: DeviceListPlace, text: () -> String): ImportedNumberLists {
        val result = ImportedNumberLists.open(
            openTables = place::openTables,
            wrapper = place.wrapper,
            dispatchers = real,
            time = TestTimeSource(),
            importing = { text().byteInputStream() },
            limits = ImportLimits(),
            log = { Log.w("ListTest", it) },
        )
        return (result as OpenListsResult.Ready).lists
    }

    private fun request(target: ListTarget = ListTarget.New(NumberListKind.Spam)) =
        ListImportRequest(target, FileRef("list"), "list.csv", home)

    @Test
    fun theSearchUsesTheEntriesPrimaryKey() = withPlace { place ->
        place.openTables().use { tables ->
            val plan = tables.findPlan(18)

            val entry = plan.single { "entry" in it }
            assertTrue("$plan", entry.startsWith("SEARCH") && "PRIMARY KEY" in entry)
            assertTrue("$plan", "generation=?" in entry && "item=?" in entry)
        }
    }

    @Test
    fun aHundredThousandRowsAreSearchedQuickly() = withPlace { place ->
        val rows = 100_000
        val text = (0 until rows).joinToString("\n") { "+1${3_000_000_000 + it},Caller $it" } + "\n+1900*,Costly"
        open(place) { text }.use { lists ->
            val started = System.nanoTime()
            val imported = lists.import(request(ListTarget.New(NumberListKind.CallerNames)))
            Log.i("ListTest", "Imported $rows rows in ${(System.nanoTime() - started) / 1_000_000} ms")
            assertEquals(rows + 1, (imported as ListImportResult.Imported).report.accepted)

            val times = (0 until 200).map { index ->
                // Half are listed and half are not.
                val number = PhoneNumber("+1${3_000_000_000 + index * 997L + if (index % 2 == 0) 0 else rows}")
                val before = System.nanoTime()
                lists.identify(number, ContactStatus.NotContact, home)
                System.nanoTime() - before
            }.sorted()
            val slowest = times[times.size * 95 / 100] / 1_000_000.0
            Log.i("ListTest", "Lookup median ${times[100] / 1_000_000.0} ms, 95th percentile $slowest ms")

            assertTrue("95th percentile $slowest ms", slowest < 100)
            val found = lists.identify(PhoneNumber("+13000099999"), ContactStatus.NotContact, home)
            assertEquals("Caller 99999", found.callerName?.name)
            val costly = lists.identify(PhoneNumber("+19005550100"), ContactStatus.NotContact, home)
            assertEquals("Costly", costly.callerName?.name)
        }
    }

    @Test
    fun aCallIsLookedUpWhileAnImportIsUnderWay() = withPlace { place ->
        var text = "4155550112"
        open(place) { text }.use { lists ->
            val first = (lists.import(request()) as ListImportResult.Imported).list
            text = (0 until 5_000).joinToString("\n") { "+1${3_000_000_000 + it}" }
            val reached = CompletableDeferred<Unit>()
            val release = CountDownLatch(1)

            coroutineScope {
                val importing = async(Dispatchers.Default) {
                    lists.import(request(ListTarget.Replace(first.id))) {
                        reached.complete(Unit)
                        release.await(30, TimeUnit.SECONDS)
                    }
                }
                reached.await()
                val old = lists.identify(PhoneNumber("4155550112"), ContactStatus.NotContact, home)
                val new = lists.identify(PhoneNumber("+13000000000"), ContactStatus.NotContact, home)
                release.countDown()
                importing.await()

                assertNotNull(old.spam)
                assertNull(new.spam)
            }
            assertNotNull(lists.identify(PhoneNumber("+13000000000"), ContactStatus.NotContact, home).spam)
        }
    }
}
