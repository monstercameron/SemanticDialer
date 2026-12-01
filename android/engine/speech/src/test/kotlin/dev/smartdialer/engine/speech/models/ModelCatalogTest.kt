package dev.smartdialer.engine.speech.models

import dev.smartdialer.model.ModelKind
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

class ModelCatalogTest {
    private val catalog = ModelCatalog.builtIn

    /** Where each model's files are in the downloaded `models` folder. */
    private fun downloaded(models: File, kind: ModelKind, name: String): File {
        val folder = when (kind) {
            ModelKind.LiveTranscription -> "stt/moonshine-v2-small-streaming-en-quantized_26_11_02"
            ModelKind.Transcription -> "stt/parakeet-tdt-0.6b-v3-int8/sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8"
            ModelKind.Voice -> "tts/extracted-kokoro-multi-lang-v1_0/kokoro-multi-lang-v1_0"
            ModelKind.Summary -> "summary"
        }
        val path = if (name == "silero_vad.onnx") "runtimes/silero-vad" else folder
        return File(models, "$path/$name")
    }

    @Test
    fun thereIsOneModelForEachKindOfTheDocumentedSize() {
        // docs/planning/inference.md section 3; Parakeet includes the Silero model.
        val sizes = mapOf(
            ModelKind.LiveTranscription to 142_465_862L,
            ModelKind.Transcription to 670_576_784L + 643_854L,
            ModelKind.Voice to 359_719_088L,
            ModelKind.Summary to 2_588_147_712L,
        )
        assertEquals(sizes, catalog.models.associate { it.kind to it.sizeBytes })
    }

    @Test
    fun theVoiceTakesOnlyItsFourFiles() {
        assertEquals(
            listOf("model.onnx", "voices.bin", "tokens.txt", "lexicon-us-en.txt"),
            catalog.forKind(ModelKind.Voice)!!.files.map { it.name },
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun aFileNameCannotLeaveItsFolder() {
        CatalogFile("../x", 1, "0".repeat(64))
    }

    @Test
    fun theCatalogMatchesTheDownloadedFiles() {
        val models = File(System.getProperty("smartdialer.modelsDir").orEmpty())
        val computeChecksums = System.getProperty("smartdialer.verifyModels") == "true"
        val files = catalog.models.flatMap { model ->
            model.files.map { it to downloaded(models, model.kind, it.name) }
        }
        // A computer without the models skips this, unless the full check was asked for.
        if (!computeChecksums) assumeTrue(files.all { it.second.isFile })
        for ((wanted, file) in files) {
            assertEquals("Size of $file", wanted.sizeBytes, file.length())
            if (computeChecksums) assertEquals("SHA-256 of $file", wanted.sha256, sha256(file))
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 20)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().toHex()
    }
}
