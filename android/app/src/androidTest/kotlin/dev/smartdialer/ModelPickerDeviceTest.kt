package dev.smartdialer

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.smartdialer.domain.speech.AudioChunk
import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.domain.speech.ModelCoordinator
import dev.smartdialer.engine.speech.models.CatalogFile
import dev.smartdialer.engine.speech.models.CatalogModel
import dev.smartdialer.engine.speech.models.InstalledModels
import dev.smartdialer.engine.speech.models.ModelCatalog
import dev.smartdialer.engine.speech.models.androidModelStore
import dev.smartdialer.engine.speech.stt.SttFailure
import dev.smartdialer.engine.speech.stt.androidSpeechToText
import dev.smartdialer.model.ModelId
import dev.smartdialer.model.ModelKind
import dev.smartdialer.model.Speaker
import dev.smartdialer.models.ForegroundModelStore
import dev.smartdialer.models.ImportKeepAlive
import dev.smartdialer.testing.DeviceDocuments
import dev.smartdialer.testing.MemoryDocumentsProvider
import dev.smartdialer.ui.nav.Page
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

/**
 * C-021. The real settings screen launches the picker contract; instrumentation supplies the
 * document URI that DocumentsUI would return. The real importer copies from a DocumentsProvider
 * and a newly constructed engine reads the same installation. Truncating the accepted fixture
 * exercises damaged-model reporting before native loading. Recognition needs a real model.
 */
@RunWith(AndroidJUnit4::class)
class ModelPickerDeviceTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context = PhoneDevice.context
    private val graph = PhoneDevice.graph
    private val coordinator = ModelCoordinator(MutableStateFlow(false))
    private val docs = DeviceDocuments()
    private val bytes = "Small model fixture for picker tests".encodeToByteArray()
    private val model = CatalogModel(
        ModelId("picker-fixture"),
        ModelKind.LiveTranscription,
        "Installed picker fixture",
        "",
        "",
        "",
        listOf(CatalogFile(FILE, bytes.size.toLong(), sha256(bytes))),
    )
    private val catalog = ModelCatalog(listOf(model))
    private var root: File? = null
    private var scenario: ActivityScenario<MainActivity>? = null
    private var adopted = false

    @Before
    fun setUp() {
        PhoneDevice.requireDialer()
        PhoneDevice.instrumentation.uiAutomation.adoptShellPermissionIdentity(Manifest.permission.MANAGE_DOCUMENTS)
        adopted = true
        root = Files.createTempDirectory(context.cacheDir.toPath(), "model-picker-").toFile()
        openSettings()
    }

    @After
    fun cleanUp() {
        try {
            scenario?.close()
            PhoneDevice.onMain { graph.settingsModelStoreForTest = null }
            docs.close()
        } finally {
            if (adopted) PhoneDevice.instrumentation.uiAutomation.dropShellPermissionIdentity()
            root?.let { assertTrue(it.deleteRecursively()) }
        }
    }

    @Test
    fun thePickerChecksTheDigestAndAFreshEngineReportsAChangedInstallationAsDamaged() {
        val source = docs.create(FILE, bytes.reversedArray())
        pick(source)
        waitForText(FILE, substring = true)
        assertTrue(InstalledModels(root(), catalog).list().isEmpty())
        assertTrue(root().listFiles().orEmpty().isEmpty())

        docs.write(source, bytes)
        pick(source)
        waitForText(model.name, substring = true)
        val installed = root().resolve(model.id.value).resolve(FILE)
        assertArrayEquals(bytes, installed.readBytes())

        // Reopen the page and store from disk, with no old view model or in-memory model list.
        scenario?.close()
        openSettings()
        waitForText(model.name, substring = true)
        assertEquals(model.id, InstalledModels(root(), catalog).list().single().id)
        installed.writeBytes(byteArrayOf(0))
        val engine = androidSpeechToText(
            context,
            coordinator,
            graph.dispatchers,
            recordings = { error("The live engine must not open a recording.") },
            modelsRoot = root(),
            catalog = catalog,
        )
        val failure = runBlocking {
            withTimeout(15_000) {
                try {
                    engine.live(flowOf(AudioChunk(FloatArray(1_600), 16_000)), Speaker.Them).toList()
                    error("The engine accepted a truncated model.")
                } catch (damaged: EngineException) {
                    damaged
                }
            }
        }
        assertEquals(EngineProblem.LoadFailed(model.kind), failure.problem)
        assertTrue(failure.cause is SttFailure.CorruptModel)
    }

    @Test
    fun cancellingThePickerAndCancellingACopyLeaveNoStagedModel() {
        pick(null)
        assertFalse(root().resolve(model.id.value).exists())
        val source = docs.create(FILE, bytes)
        val documentId = DocumentsContract.getDocumentId(source)
        val (read, write) = ParcelFileDescriptor.createPipe()
        MemoryDocumentsProvider.blockedReads[documentId] = read
        try {
            ParcelFileDescriptor.AutoCloseOutputStream(write).use { pipe ->
                pick(source)
                PhoneDevice.waitUntil("the importer to open the paused document") {
                    !MemoryDocumentsProvider.blockedReads.containsKey(documentId)
                }
                assertTrue(root().listFiles().orEmpty().any { it.name.endsWith("~partial") })
                openModelDialog()
                click(PhoneDevice.string("settings_data_cancel_import_action"))
                // Without cancellation these bytes complete a valid import.
                runCatching { pipe.write(bytes) }
            }
            PhoneDevice.waitUntil("the cancelled copy to remove its staging directory") {
                root().listFiles().orEmpty().isEmpty()
            }
            assertTrue(InstalledModels(root(), catalog).list().isEmpty())
        } finally {
            MemoryDocumentsProvider.blockedReads.remove(documentId)?.close()
        }
    }

    private fun root() = checkNotNull(root)

    private fun openSettings() {
        val importer = androidModelStore(context, graph.time, graph.dispatchers, root(), catalog) {
            coordinator.loaded.value
        }
        PhoneDevice.onMain {
            graph.settingsModelStoreForTest = ForegroundModelStore(importer, ImportKeepAlive(context))
        }
        scenario = ActivityScenario.launch<MainActivity>(
            Intent(Intent.ACTION_DIAL, Uri.parse("tel:"), context, MainActivity::class.java),
        ).also { it.onActivity { activity -> activity.openRealPageForTest(Page.OfflineData) } }
    }

    private fun pick(uri: Uri?) {
        openModelDialog()
        docs.pick(Intent.ACTION_OPEN_DOCUMENT, uri) { click(PhoneDevice.string("settings_data_pick_files_action")) }
    }

    private fun openModelDialog() = click(PhoneDevice.string("settings_data_model_live"))

    private fun click(text: String) {
        val button = hasText(text) and hasClickAction()
        compose.waitUntil(timeoutMillis = 15_000) { compose.onAllNodes(button).fetchSemanticsNodes().size == 1 }
        compose.onNode(button).performClick()
    }

    private fun waitForText(text: String, substring: Boolean) {
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.onAllNodes(hasText(text, substring = substring)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private companion object {
        const val FILE = "fixture.ort"

        fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}
