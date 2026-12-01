package dev.smartdialer.feature.settings.data

import dev.smartdialer.domain.export.HistoryRestore
import dev.smartdialer.domain.export.ImportReport
import dev.smartdialer.domain.export.LeftOut
import dev.smartdialer.domain.export.MediaKind
import dev.smartdialer.domain.export.UnplacedPerson
import dev.smartdialer.feature.settings.MainDispatcherRule
import dev.smartdialer.feature.settings.R
import dev.smartdialer.feature.settings.ports.BackupFiles
import dev.smartdialer.feature.settings.ports.BackupImportMode
import dev.smartdialer.feature.settings.ports.BackupResult
import dev.smartdialer.feature.settings.watch
import dev.smartdialer.model.BackupSettings
import dev.smartdialer.model.FileRef
import dev.smartdialer.testing.data.FakeSettingsStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class BackupViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val file = FileRef("content://picked")
    private val cleared = CharArray(6) { ' ' }

    private class RecordingBackups : BackupFiles {
        override val simulated = false
        val passphrases = mutableListOf<String>()
        var withRecordings: Boolean? = null
        var mode: BackupImportMode? = null
        var result: BackupResult = BackupResult.Done
        var recovery = false

        override suspend fun needsRecovery() = recovery

        override suspend fun export(destination: FileRef, passphrase: CharArray, includeRecordings: Boolean) =
            result.also {
                passphrases += String(passphrase)
                withRecordings = includeRecordings
            }

        override suspend fun import(source: FileRef, passphrase: CharArray, mode: BackupImportMode) = result.also {
            passphrases += String(passphrase)
            this.mode = mode
        }
    }

    @Test
    fun anExportUsesThePassphraseOnceAndClearsIt() = runTest {
        val files = RecordingBackups()
        val model = BackupViewModel(files, FakeSettingsStore(BackupSettings()))
        watch(model.state)
        model.setIncludeRecordings(false)
        val passphrase = "secret".toCharArray()

        model.prepare(passphrase)
        model.export(file)

        assertEquals(listOf("secret"), files.passphrases)
        assertEquals(false, files.withRecordings)
        assertArrayEquals(cleared, passphrase)
        assertEquals(ExportStatus.Finished(BackupResult.Done, false), model.state.value.export)

        // Without a new passphrase nothing is written.
        model.export(file)
        assertEquals(1, files.passphrases.size)
        assertEquals(ExportStatus.Finished(BackupResult.Failed, false), model.state.value.export)
    }

    @Test
    fun anImportAsksForTheChosenMode() = runTest {
        val files = RecordingBackups().apply { result = BackupResult.WrongPassphrase }
        val model = BackupViewModel(files, FakeSettingsStore(BackupSettings()))
        watch(model.state)

        model.prepare("secret".toCharArray(), BackupImportMode.Replace)
        model.import(file)

        assertEquals(BackupImportMode.Replace, files.mode)
        val finished = ImportStatus.Finished(BackupResult.WrongPassphrase, BackupImportMode.Replace)
        assertEquals(finished, model.state.value.import)
    }

    @Test
    fun anIncompleteBackupIsShownUntilItIsRead() = runTest {
        val leftOut = LeftOut(missingFiles = 1, lostFiles = mapOf(MediaKind.Recording to 1))
        val files = RecordingBackups().apply { result = BackupResult.WrittenIncomplete(leftOut) }
        val model = BackupViewModel(files, FakeSettingsStore(BackupSettings()))
        watch(model.state)

        model.prepare("secret".toCharArray())
        model.export(file)

        assertEquals(ExportStatus.Finished(files.result, true), model.state.value.export)
        assertEquals(files.result, model.state.value.notice)
        model.acknowledge()
        assertNull(model.state.value.notice)
        // The row goes on saying it.
        assertEquals(ExportStatus.Finished(files.result, true), model.state.value.export)
    }

    @Test
    fun aCompleteBackupAsksForNoAttention() = runTest {
        val model = BackupViewModel(RecordingBackups(), FakeSettingsStore(BackupSettings()))
        watch(model.state)

        model.prepare("secret".toCharArray())
        model.export(file)

        assertNull(model.state.value.notice)
        assertFalse(model.state.value.recovery)
    }

    @Test
    fun unusableSavedDataIsSaid() = runTest {
        val files = RecordingBackups().apply { recovery = true }
        val model = BackupViewModel(files, FakeSettingsStore(BackupSettings()))
        watch(model.state)

        assertTrue(model.state.value.recovery)
    }

    @Test
    fun everyOmissionHasItsLine() {
        val lines = exportNotice(
            LeftOut(
                unreadable = 3,
                missingFiles = 1,
                unreadableFiles = 2,
                lostFiles = mapOf(MediaKind.Recording to 2, MediaKind.Greeting to 1),
                contactsUnread = true,
                peopleNotInContacts = 4,
                callHistoryUnread = true,
            ),
        )

        assertEquals(
            listOf(
                NoticeLine(R.string.settings_data_export_incomplete_intro),
                NoticeLine(R.string.settings_data_lost_greetings, 1),
                NoticeLine(R.string.settings_data_lost_recordings, 2),
                NoticeLine(R.string.settings_data_files_missing, 1),
                NoticeLine(R.string.settings_data_files_unreadable, 2),
                NoticeLine(R.string.settings_data_items_unreadable, 3),
                NoticeLine(R.string.settings_data_history_not_exported),
                NoticeLine(R.string.settings_data_contacts_not_exported),
                NoticeLine(R.string.settings_data_people_gone, 4),
            ),
            lines,
        )
    }

    @Test
    fun anImportNamesThoseItCouldNotPlaceAndTheCallsItCouldNotAdd() {
        val people = List(12) { UnplacedPerson("Person $it", ambiguous = false) } +
            UnplacedPerson(null, ambiguous = true)
        val report = ImportReport(unplaced = people, history = HistoryRestore(failed = 5))

        val lines = importNotice(BackupResult.Imported(report, intoNewDatabase = true))

        assertEquals(NoticeLine(R.string.settings_data_recovered_restart), lines[0])
        assertEquals(NoticeLine(R.string.settings_data_history_not_restored, 5), lines[1])
        assertEquals(NoticeLine(R.string.settings_data_people_unmatched, 12), lines[2])
        assertTrue("Person 9" in lines[3].names!!)
        assertFalse("Person 10" in lines[3].names!!)
        assertEquals(NoticeLine(R.string.settings_data_names_more, 2), lines[4])
        assertEquals(NoticeLine(R.string.settings_data_people_ambiguous, 1), lines[5])
        assertEquals(NoticeLine(R.string.settings_data_names_more, 1), lines[6])
        assertEquals(NoticeLine(R.string.settings_data_people_next), lines[7])
    }

    @Test
    fun callsRestoredWithoutTheirSimAreSaid() {
        val report = ImportReport(history = HistoryRestore(added = 9, unmatchedLines = 3))

        val lines = importNotice(BackupResult.Imported(report, intoNewDatabase = false))

        assertFalse(report.complete)
        assertEquals(listOf(NoticeLine(R.string.settings_data_history_lines_unmatched, 3)), lines)
    }

    @Test
    fun anAbandonedPassphraseIsCleared() = runTest {
        val model = BackupViewModel(null, FakeSettingsStore(BackupSettings()))
        val passphrase = "secret".toCharArray()

        model.prepare(passphrase)
        model.abandon()

        assertArrayEquals(cleared, passphrase)
        assertFalse(model.available)
    }
}
