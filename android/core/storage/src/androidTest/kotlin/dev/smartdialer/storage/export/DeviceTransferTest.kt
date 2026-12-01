package dev.smartdialer.storage.export

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.smartdialer.domain.export.ApplyResult
import dev.smartdialer.domain.export.ExportResult
import dev.smartdialer.domain.export.ImportMode
import dev.smartdialer.domain.export.ReadResult
import dev.smartdialer.storage.db.DatabaseTest
import dev.smartdialer.storage.db.DeviceEnvironment
import dev.smartdialer.storage.db.Environment
import dev.smartdialer.storage.db.Rig
import dev.smartdialer.testing.SequentialIds
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.time.Duration.Companion.minutes
import kotlin.time.measureTimedValue

// The same tests against Android's SQLite, Keystore and ciphers, with real files.

@RunWith(AndroidJUnit4::class)
class DeviceTransferTest : TransferTests() {
    override fun newEnvironment(): Environment = DeviceEnvironment()
}

@RunWith(AndroidJUnit4::class)
class DeviceRestoreTest : RestoreTests() {
    override fun newEnvironment(): Environment = DeviceEnvironment()
}

/** One round trip through a real file, as the app makes it: with the full key stretching. */
@RunWith(AndroidJUnit4::class)
class DeviceRoundTripTest : DatabaseTest() {
    override fun newEnvironment(): Environment = DeviceEnvironment()

    @Test
    fun aFileMadeFromOneDatabaseRestoresAnother() = runTest(timeout = 5.minutes) {
        val contacts = TestContacts()
        val old = Phone(Rig(this, environment(), SequentialIds("old")).open(), TestMedia(), contacts)
        val new = Phone(Rig(this, environment(), SequentialIds("new")).open(), TestMedia(), contacts)
        val file = File.createTempFile("round-trip", ".export")
        try {
            old.fill("one")
            val audio = ByteArray(8 * 1024 * 1024) { (it / 5 + it % 11).toByte() }
            old.media.put("recording-one", audio)

            val exported = measureTimedValue {
                val transfer = old.rig.storage.dataTransfer(old.media, old.rig.time, old.stores)
                file.outputStream().use { transfer.export(it, secret) }
            }
            val read = measureTimedValue {
                val transfer = new.rig.storage.dataTransfer(new.media, new.rig.time, new.stores)
                file.inputStream().use { transfer.read(it, secret) }
            }
            // How long the key and the copying take on this phone.
            Log.i("SmartDialerExport", "Export took ${exported.duration}, reading took ${read.duration}.")

            assertTrue("${exported.value}", exported.value is ExportResult.Done)
            assertTrue(file.length() > audio.size)
            assertTrue("${read.value}", read.value is ReadResult.Ready)
            val pending = (read.value as ReadResult.Ready).pending
            assertTrue(pending.apply(ImportMode.Replace) is ApplyResult.Applied)
            assertEquals(old.shown(listOf("one")), new.shown(listOf("one")))
            assertTrue(new.marks().isEmpty())
        } finally {
            file.delete()
            old.media.destroy()
            new.media.destroy()
        }
    }
}
