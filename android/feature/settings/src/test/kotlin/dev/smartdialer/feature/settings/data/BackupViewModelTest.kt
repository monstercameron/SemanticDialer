package dev.smartdialer.feature.settings.data

import dev.smartdialer.feature.settings.MainDispatcherRule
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
        var result = BackupResult.Done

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
    fun anAbandonedPassphraseIsCleared() = runTest {
        val model = BackupViewModel(null, FakeSettingsStore(BackupSettings()))
        val passphrase = "secret".toCharArray()

        model.prepare(passphrase)
        model.abandon()

        assertArrayEquals(cleared, passphrase)
        assertFalse(model.available)
    }
}
