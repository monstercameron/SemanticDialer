package dev.smartdialer.storage.db

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.KeyStore
import java.util.UUID

// The shared tests, against Android's own SQLite and Keystore. Each environment has a database and
// a key of its own, and removes both afterwards.

private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

private fun removeKey(alias: String) {
    KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(alias)
}

internal class DeviceEnvironment : Environment() {
    private val unique = UUID.randomUUID().toString()
    val name = "test-$unique.db"
    private val alias = "smartdialer.test.$unique"

    // A new wrapper each time, as after the app is started again.
    override val wrapper: KeyWrapper = object : KeyWrapper {
        override fun wrap(key: ByteArray) = KeystoreKeyWrapper(alias).wrap(key)

        override fun unwrap(wrapped: ByteArray) = KeystoreKeyWrapper(alias).unwrap(wrapped)
    }

    override fun openDatabase(migrations: List<Migration>): Database =
        AndroidDatabase.opener(context, name).open(migrations)

    fun file(): File = context.getDatabasePath(name)

    /** The database file with its journals. */
    override fun storedBytes(): List<ByteArray> = file().parentFile!!
        .listFiles { it -> it.name.startsWith(name) }!!
        .map { it.readBytes() }

    override fun loseKey() = removeKey(alias)

    override fun destroy() {
        context.deleteDatabase(name)
        removeKey(alias)
    }
}

@RunWith(AndroidJUnit4::class)
class DeviceContractTest : ContractTests() {
    override fun newEnvironment(): Environment = DeviceEnvironment()
}

@RunWith(AndroidJUnit4::class)
class DeviceConsentTest : ConsentTests() {
    override fun newEnvironment(): Environment = DeviceEnvironment()
}

@RunWith(AndroidJUnit4::class)
class DeviceSavingTest : SavingTests() {
    override fun newEnvironment(): Environment = DeviceEnvironment()
}

@RunWith(AndroidJUnit4::class)
class DeviceSqliteAndKeystoreTest : DatabaseTest() {
    override fun newEnvironment(): Environment = DeviceEnvironment()

    @Test
    fun aDamagedFileIsLeftInPlace() {
        val environment = environment() as DeviceEnvironment
        val damaged = ByteArray(8192) { (it % 251).toByte() }
        environment.file().apply { parentFile!!.mkdirs() }.writeBytes(damaged)

        assertThrows(Exception::class.java) { environment.opener.open(MIGRATIONS) }

        assertArrayEquals(damaged, environment.file().readBytes())
    }

    @Test
    fun theKeystoreWrapsTheKeyAndNeverMakesOneToUnwrap() {
        val alias = "smartdialer.test.${UUID.randomUUID()}"
        val key = ByteArray(DATA_KEY_BYTES) { it.toByte() }
        try {
            val wrapped = KeystoreKeyWrapper(alias).wrap(key)

            assertFalse(wrapped.toList().windowed(key.size).any { it == key.toList() })
            assertArrayEquals(key, KeystoreKeyWrapper(alias).unwrap(wrapped))
            val changed = wrapped.copyOf().also { it[it.lastIndex]++ }
            assertThrows(Exception::class.java) { KeystoreKeyWrapper(alias).unwrap(changed) }
            removeKey(alias)
            assertThrows(Exception::class.java) { KeystoreKeyWrapper(alias).unwrap(wrapped) }
            assertFalse(KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.containsAlias(alias))
        } finally {
            removeKey(alias)
        }
    }

    @Test
    fun queriesCompareBlobsAsBlobs() {
        val database = environment().opener.open(MIGRATIONS)
        database.use {
            val item = byteArrayOf(0, 1, 2, -1)
            val row = it.insert(Tables.PORTRAIT, mapOf("item" to item, "live" to 1L, "body" to item))

            val found = it.select(Tables.PORTRAIT, mapOf("item" to item, "live" to listOf(1L)))

            assertTrue(found.single().id == row)
            it.update(Tables.PORTRAIT, mapOf("live" to 0L), mapOf("item" to item))
            assertTrue(it.select(Tables.PORTRAIT, mapOf("live" to 1L)).isEmpty())
            assertTrue(it.delete(Tables.PORTRAIT, mapOf("item" to item)) == 1)
        }
    }
}
