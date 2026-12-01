package dev.smartdialer.settings

import dev.smartdialer.domain.export.ApplyResult
import dev.smartdialer.domain.export.DataTransfer
import dev.smartdialer.domain.export.ExportContents
import dev.smartdialer.domain.export.ExportOptions
import dev.smartdialer.domain.export.ExportResult
import dev.smartdialer.domain.export.ImportMode
import dev.smartdialer.domain.export.ImportReport
import dev.smartdialer.domain.export.LeftOut
import dev.smartdialer.domain.export.MediaKind
import dev.smartdialer.domain.export.PendingImport
import dev.smartdialer.domain.export.ReadResult
import dev.smartdialer.domain.export.TransferFailure
import dev.smartdialer.domain.export.TransferProgress
import dev.smartdialer.domain.export.UnplacedPerson
import dev.smartdialer.domain.export.UnreadableArea
import dev.smartdialer.feature.settings.ports.BackupImportMode
import dev.smartdialer.feature.settings.ports.BackupResult
import dev.smartdialer.model.FileRef
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant

private class MemoryDocuments : BackupDocuments {
    val discarded = mutableListOf<FileRef>()
    var writable = true

    override fun openOutput(document: FileRef): OutputStream? = ByteArrayOutputStream().takeIf { writable }

    override fun openInput(document: FileRef): InputStream = ByteArrayInputStream(ByteArray(0))

    override fun discard(document: FileRef) {
        discarded += document
    }
}

private class FakeTransfer : DataTransfer {
    var exported: ExportResult = ExportResult.Done(ExportContents(Instant.EPOCH, ExportOptions(), emptyMap()))
    var options: ExportOptions? = null
    var read: ReadResult? = null
    var applied: ApplyResult = ApplyResult.Applied(ImportReport())
    var mode: ImportMode? = null
    var discards = 0

    val pending = object : PendingImport {
        override val contents = ExportContents(Instant.EPOCH, ExportOptions(), emptyMap())

        override suspend fun apply(mode: ImportMode): ApplyResult = applied.also { this@FakeTransfer.mode = mode }

        override suspend fun discard() {
            discards++
        }
    }

    override suspend fun export(
        output: OutputStream,
        passphrase: CharArray,
        options: ExportOptions,
        onProgress: (TransferProgress) -> Unit,
    ): ExportResult = exported.also { this.options = options }

    override suspend fun read(input: InputStream, passphrase: CharArray, onProgress: (TransferProgress) -> Unit) =
        read ?: ReadResult.Ready(pending)
}

@OptIn(ExperimentalCoroutinesApi::class)
class AppBackupFilesTest {
    private val transfer = FakeTransfer()
    private val documents = MemoryDocuments()
    private val file = FileRef("content://picked")
    private val passphrase get() = "long enough".toCharArray()

    private fun files(data: DataTransfer? = transfer, recovery: BackupRecovery? = null) =
        AppBackupFiles({ data }, documents, UnconfinedTestDispatcher(), recovery)

    /** A phone whose saved data cannot be opened; each attempt makes a new database. */
    private class FakeRecovery(var unusable: Boolean = true) : BackupRecovery {
        val made = mutableListOf<FakeFresh>()
        var next = FakeTransfer()

        override suspend fun needed() = unusable

        override suspend fun open(): FreshData = FakeFresh(next).also(made::add)
    }

    private class FakeFresh(override val transfer: FakeTransfer) : FreshData {
        var kept = false
        var discarded = false
        var keepFails = false

        override fun keep() {
            kept = true
        }

        override fun discard() {
            discarded = true
        }
    }

    @Test
    fun anExportWithMissingOrUnreadableMediaIsKeptAndSaidToBeIncomplete() = runTest {
        val leftOut = LeftOut(
            missingFiles = 1,
            unreadableFiles = 2,
            lostFiles = mapOf(MediaKind.Recording to 2, MediaKind.Portrait to 1),
        )
        transfer.exported = ExportResult.Done(ExportContents(Instant.EPOCH, ExportOptions(), emptyMap()), leftOut)

        assertEquals(BackupResult.WrittenIncomplete(leftOut), files().export(file, passphrase, true))
        assertEquals(emptyList<FileRef>(), documents.discarded)
    }

    @Test
    fun anImportWithSomethingToCheckReportsIt() = runTest {
        val report = ImportReport(unplaced = listOf(UnplacedPerson("Ada", ambiguous = true)))
        transfer.applied = ApplyResult.Applied(report)

        assertEquals(BackupResult.Imported(report), files().import(file, passphrase, BackupImportMode.Merge))
    }

    @Test
    fun unusableSavedDataTakesABackupIntoANewDatabaseThatIsKept() = runTest {
        val recovery = FakeRecovery()
        val files = files(data = null, recovery = recovery)
        assertTrue(files.needsRecovery())

        val result = files.import(file, passphrase, BackupImportMode.Merge)

        assertEquals(BackupResult.Imported(ImportReport(), intoNewDatabase = true), result)
        val fresh = recovery.made.single()
        assertTrue(fresh.kept)
        assertFalse(fresh.discarded)
        assertEquals(ImportMode.Replace, fresh.transfer.mode)
        // Later work goes to the recovered database, and no further one is made.
        assertFalse(files.needsRecovery())
        assertEquals(BackupResult.Done, files.import(file, passphrase, BackupImportMode.Merge))
        assertEquals(BackupResult.Done, files.export(file, passphrase, true))
        assertEquals(1, recovery.made.size)
    }

    @Test
    fun aRecoveryThatDoesNotSucceedKeepsNothing() = runTest {
        val recovery = FakeRecovery()
        val files = files(data = null, recovery = recovery)
        recovery.next.read = ReadResult.WrongPassphrase

        assertEquals(BackupResult.WrongPassphrase, files.import(file, passphrase, BackupImportMode.Merge))
        recovery.next = FakeTransfer().apply { applied = ApplyResult.Failed(TransferFailure.Storage) }
        assertEquals(BackupResult.Failed, files.import(file, passphrase, BackupImportMode.Merge))

        assertEquals(2, recovery.made.size)
        assertTrue(recovery.made.all { it.discarded && !it.kept })
        assertTrue(files.needsRecovery())
        assertEquals(BackupResult.Failed, files.export(file, passphrase, true))
    }

    @Test
    fun savedDataThatOpensIsNeverRecoveredOver() = runTest {
        val recovery = FakeRecovery(unusable = false)
        assertFalse(files(recovery = recovery).needsRecovery())
        assertEquals(
            BackupResult.Failed,
            files(data = null, recovery = recovery).import(file, passphrase, BackupImportMode.Merge),
        )
        assertTrue(recovery.made.isEmpty())
    }

    @Test
    fun aWrittenExportStays() = runTest {
        assertEquals(BackupResult.Done, files().export(file, passphrase, includeRecordings = false))
        assertEquals(false, transfer.options?.includeRecordings)
        assertEquals(emptyList<FileRef>(), documents.discarded)
    }

    @Test
    fun aShortPassphraseWritesNothing() = runTest {
        assertEquals(BackupResult.Failed, files().export(file, "seven77".toCharArray(), true))
        assertEquals(null, transfer.options)
        assertEquals(listOf(file), documents.discarded)
    }

    @Test
    fun anExportThatDoesNotFinishLeavesNoFile() = runTest {
        transfer.exported = ExportResult.Failed(TransferFailure.Stream)
        assertEquals(BackupResult.Failed, files().export(file, passphrase, true))
        transfer.exported = ExportResult.Blocked(setOf(UnreadableArea.Places))
        assertEquals(BackupResult.Failed, files().export(file, passphrase, true))
        documents.writable = false
        assertEquals(BackupResult.Failed, files().export(file, passphrase, true))
        assertEquals(BackupResult.Failed, files(data = null).export(file, passphrase, true))
        assertEquals(4, documents.discarded.size)
    }

    @Test
    fun anImportAppliesTheChosenModeAndEnds() = runTest {
        assertEquals(BackupResult.Done, files().import(file, passphrase, BackupImportMode.Replace))
        assertEquals(ImportMode.Replace, transfer.mode)
        assertEquals(1, transfer.discards)
    }

    @Test
    fun anImportThatIsRefusedSaysWhy() = runTest {
        val cases = mapOf(
            ReadResult.WrongPassphrase to BackupResult.WrongPassphrase,
            ReadResult.Damaged to BackupResult.Damaged,
            ReadResult.NotAnExport to BackupResult.Damaged,
            ReadResult.NewerVersion(9) to BackupResult.Failed,
        )
        cases.forEach { (read, expected) ->
            transfer.read = read
            assertEquals(expected, files().import(file, passphrase, BackupImportMode.Merge))
        }
        transfer.read = null
        transfer.applied = ApplyResult.Blocked(setOf(UnreadableArea.Places))
        assertEquals(BackupResult.Failed, files().import(file, passphrase, BackupImportMode.Merge))
        assertEquals(1, transfer.discards)
    }
}
