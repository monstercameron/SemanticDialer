package dev.smartdialer

import android.Manifest
import android.net.Uri
import android.provider.DocumentsContract
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.smartdialer.feature.settings.ports.BackupImportMode
import dev.smartdialer.feature.settings.ports.BackupResult
import dev.smartdialer.model.FileRef
import dev.smartdialer.settings.AppBackupFiles
import dev.smartdialer.settings.PickedDocuments
import dev.smartdialer.testing.AppInstance
import dev.smartdialer.testing.MemoryDocumentsProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Duration.Companion.minutes

/**
 * C-019: the backup journey on an installed app, through a real [android.provider.DocumentsProvider]
 * (the test app's `MemoryDocumentsProvider`, reached only through the ContentResolver as the system
 * file picker's providers are) between two app instances. Each instance has its own encrypted
 * database and Keystore key and its own files, and goes through the app's own `AppBackupFiles`,
 * `PickedDocuments`, storage and export engine, with the real key stretching. Only Android's
 * contacts and call history are stood in for, by empty ones. The system picker's own screen is not
 * driven: the tests make the document the way the picker does ([DocumentsContract.createDocument])
 * and hand its address to the app.
 *
 * No emergency or real number is used; the invented call has 555-0101.
 */
@RunWith(AndroidJUnit4::class)
class BackupRoundTripTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val resolver = context.contentResolver
    private val passphrase get() = "correct horse".toCharArray()
    private val audio = ByteArray(300_000) { (it * 31 + it / 7).toByte() }

    private val instances = mutableListOf<AppInstance>()
    private val documents = mutableListOf<Uri>()

    @Before
    fun allowTheProvider() {
        // The provider is protected by MANAGE_DOCUMENTS, which the system file picker holds and
        // grants to the app for the one file picked; the shell holds it too.
        instrumentation.uiAutomation.adoptShellPermissionIdentity(Manifest.permission.MANAGE_DOCUMENTS)
    }

    @After
    fun cleanUp() {
        documents.forEach { runCatching { DocumentsContract.deleteDocument(resolver, it) } }
        instances.forEach { runCatching { it.close() } }
        instrumentation.uiAutomation.dropShellPermissionIdentity()
    }

    private suspend fun instance(name: String) = AppInstance.open(context, "backup-$name").also { instances += it }

    private fun backupOf(instance: AppInstance) =
        AppBackupFiles({ instance.transfer }, PickedDocuments(resolver), Dispatchers.IO)

    private fun newDocument(name: String): FileRef {
        val parent = DocumentsContract.buildDocumentUri(MemoryDocumentsProvider.AUTHORITY, "root")
        val made = checkNotNull(DocumentsContract.createDocument(resolver, parent, "application/octet-stream", name)) {
            "The provider made no document."
        }
        documents += made
        return FileRef(made.toString())
    }

    private fun sizeOf(file: FileRef): Long? = try {
        resolver.query(Uri.parse(file.value), arrayOf(DocumentsContract.Document.COLUMN_SIZE), null, null, null)
            ?.use { if (it.moveToFirst()) it.getLong(0) else null }
    } catch (_: Exception) {
        null
    }

    private fun bytesOf(file: FileRef): ByteArray =
        checkNotNull(resolver.openInputStream(Uri.parse(file.value))).use { it.readBytes() }

    private fun put(file: FileRef, bytes: ByteArray) =
        checkNotNull(resolver.openOutputStream(Uri.parse(file.value), "wt")).use { it.write(bytes) }

    private fun assertRestored(result: BackupResult) = assertTrue(
        "$result",
        result == BackupResult.Done || (result is BackupResult.Imported && result.report.complete),
    )

    private fun assertAudioAndWordsExcluded(result: BackupResult) {
        val report = (result as BackupResult.Imported).report
        assertFalse(report.fileOptions.includeRecordings)
        assertFalse(report.fileOptions.includeTranscripts)
    }

    private fun test(block: suspend () -> Unit) = runBlocking { withTimeout(10.minutes) { block() } }

    @Test
    fun aBackupWithRecordingsRestoresEverythingIntoAFreshInstance() = test {
        val old = instance("old").also { it.fill("a", audio) }
        val fresh = instance("fresh")
        val file = newDocument("everything.backup")

        assertEquals(BackupResult.Done, backupOf(old).export(file, passphrase, includeRecordings = true))
        // The provider holds the sound, which is far larger than the words.
        assertTrue("${sizeOf(file)}", checkNotNull(sizeOf(file)) > audio.size)
        assertRestored(backupOf(fresh).import(file, passphrase, BackupImportMode.Merge))

        val restored = fresh.snapshot("a")
        assertEquals("note a", restored.note)
        assertEquals(listOf("words of a", "answer of a"), restored.lines)
        assertEquals(1, restored.audio.size)
        assertTrue("The restored sound differs.", restored.audio.single().contentEquals(audio))
        assertTrue(restored.sameAs(old.snapshot("a")))
    }

    @Test
    fun aBackupWithoutRecordingsLeavesBothTheSoundAndTheFullTranscriptOut() = test {
        val old = instance("old").also { it.fill("a", audio) }
        val fresh = instance("fresh")
        val with = newDocument("with.backup")
        val without = newDocument("without.backup")

        assertEquals(BackupResult.Done, backupOf(old).export(with, passphrase, includeRecordings = true))
        assertEquals(BackupResult.Done, backupOf(old).export(without, passphrase, includeRecordings = false))
        // The file without recordings is smaller by at least the sound.
        assertTrue(checkNotNull(sizeOf(with)) - checkNotNull(sizeOf(without)) >= audio.size)
        assertAudioAndWordsExcluded(backupOf(fresh).import(without, passphrase, BackupImportMode.Merge))

        val restored = fresh.snapshot("a")
        assertEquals("note a", restored.note)
        assertEquals(emptyList<String>(), restored.lines)
        assertEquals(emptyList<ByteArray>(), restored.audio)

        // Replacing what a phone has with a file that leaves them out leaves that phone's own sound and words.
        val target = instance("target").also { it.fill("b", audio.reversedArray()) }
        assertAudioAndWordsExcluded(backupOf(target).import(without, passphrase, BackupImportMode.Replace))
        val kept = target.snapshot("b")
        assertEquals("note b", kept.note)
        assertEquals(listOf("words of b", "answer of b"), kept.lines)
        assertEquals(1, kept.audio.size)
    }

    @Test
    fun mergeAddsToWhatThePhoneHasAndReplaceTakesItsPlace() = test {
        val source = instance("source").also { it.fill("a", audio) }
        val target = instance("target").also { it.fill("b", audio.reversedArray()) }
        val file = newDocument("a.backup")
        assertEquals(BackupResult.Done, backupOf(source).export(file, passphrase, includeRecordings = true))

        assertRestored(backupOf(target).import(file, passphrase, BackupImportMode.Merge))
        assertEquals("Merge keeps the phone's own call.", "note b", target.snapshot("b").note)
        assertTrue(target.snapshot("b").audio.single().contentEquals(audio.reversedArray()))
        assertEquals("Merge adds the file's call.", "note a", target.snapshot("a").note)

        assertRestored(backupOf(target).import(file, passphrase, BackupImportMode.Replace))
        assertEquals("note a", target.snapshot("a").note)
        assertTrue(target.snapshot("a").audio.single().contentEquals(audio))
        assertNull("Replace removes what the file lacks.", target.snapshot("b").note)
        assertEquals(emptyList<String>(), target.snapshot("b").lines)
    }

    @Test
    fun aFailedRestoreLeavesThePhoneAsItWas() = test {
        val source = instance("source").also { it.fill("a", audio) }
        val target = instance("target").also { it.fill("b", audio.reversedArray()) }
        val good = newDocument("good.backup")
        assertEquals(BackupResult.Done, backupOf(source).export(good, passphrase, includeRecordings = true))
        val before = target.snapshot("b")
        val restore = backupOf(target)

        // A wrong passphrase.
        assertEquals(
            BackupResult.WrongPassphrase,
            restore.import(good, "another phrase".toCharArray(), BackupImportMode.Replace),
        )
        // A file cut short, as when a transfer stops.
        val whole = bytesOf(good)
        val cut = newDocument("cut.backup").also { put(it, whole.copyOf(whole.size / 2)) }
        assertFailed(restore.import(cut, passphrase, BackupImportMode.Replace))
        // A file that is not a backup at all.
        val other = newDocument("other.backup").also { put(it, ByteArray(5_000) { i -> (i * 13).toByte() }) }
        assertFailed(restore.import(other, passphrase, BackupImportMode.Replace))
        // A provider that refuses to give the file.
        val refused = newDocument("${MemoryDocumentsProvider.UNREADABLE}one.backup").also { put(it, whole) }
        assertFailed(restore.import(refused, passphrase, BackupImportMode.Replace))
        // A document that is gone.
        val gone = newDocument("gone.backup")
        DocumentsContract.deleteDocument(resolver, Uri.parse(gone.value))
        assertFailed(restore.import(gone, passphrase, BackupImportMode.Replace))

        assertTrue("Nothing may change.", before.sameAs(target.snapshot("b")))
        assertNull("Nothing of the file may arrive.", target.snapshot("a").note)
        // And the phone can still take the good file afterwards.
        assertRestored(restore.import(good, passphrase, BackupImportMode.Merge))
        assertEquals("note a", target.snapshot("a").note)
    }

    @Test
    fun aFailedExportLeavesNoUnusableFileBehind() = test {
        val old = instance("old").also { it.fill("a", audio) }
        val backup = backupOf(old)

        // A provider that refuses to be written to: the empty document the picker made is removed.
        val refused = newDocument("${MemoryDocumentsProvider.UNWRITABLE}one.backup")
        assertEquals(BackupResult.Failed, backup.export(refused, passphrase, includeRecordings = true))
        assertNull("The unusable document must be removed.", sizeOf(refused))

        // A passphrase that is too short is refused before anything is written, and the empty
        // document is removed as well.
        val short = newDocument("short.backup")
        assertEquals(BackupResult.Failed, backup.export(short, "short".toCharArray(), includeRecordings = true))
        assertNull(sizeOf(short))
    }

    private fun assertFailed(result: BackupResult) = assertTrue(
        "A restore that cannot read the file must say so: $result",
        result == BackupResult.Failed || result == BackupResult.Damaged,
    )
}
