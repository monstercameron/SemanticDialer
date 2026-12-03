package dev.smartdialer.engine.speech.models

import dev.smartdialer.model.ModelId
import dev.smartdialer.model.ModelKind
import java.security.MessageDigest

/** One file of a model, exactly as it must be: its [name], its size and its SHA-256. */
data class CatalogFile(val name: String, val sizeBytes: Long, val sha256: String) {
    init {
        // The name becomes a file name in the app's storage, so it may not lead anywhere else.
        require(name.matches(FILE_NAME) && !name.startsWith('.')) { "Not a plain file name: $name" }
        require(sizeBytes > 0) { "A model file is not empty: $name" }
        require(sha256.matches(SHA_256)) { "Not a lowercase SHA-256: $name" }
    }

    private companion object {
        val FILE_NAME = Regex("[A-Za-z0-9._-]+")
        val SHA_256 = Regex("[0-9a-f]{64}")
    }
}

/**
 * A model the app accepts. [source], [license] and [attribution] are for showing to the user as
 * text; the app never opens the source.
 */
data class CatalogModel(
    /** Also the name of the model's folder, so a new version of a model needs a new id. */
    val id: ModelId,
    val kind: ModelKind,
    val name: String,
    val source: String,
    val license: String,
    val attribution: String,
    val files: List<CatalogFile>,
) {
    init {
        require(id.value.matches(Regex("[a-z0-9][a-z0-9._-]*"))) { "Not usable as a folder name: ${id.value}" }
        require(files.isNotEmpty() && files.distinctBy { it.name }.size == files.size) {
            "A model needs files with different names: ${id.value}"
        }
    }

    val sizeBytes: Long get() = files.sumOf { it.sizeBytes }

    /** The checksum of the whole model: that of its only file, or else of the list of its files. */
    val sha256: String
        get() = files.singleOrNull()?.sha256
            ?: files.sortedBy { it.name }.joinToString("") { "${it.name}:${it.sha256}\n" }
                .let { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).toHex() }
}

/** Every model the app accepts, one for each kind. Nothing outside it is ever imported. */
class ModelCatalog(val models: List<CatalogModel>) {
    init {
        require(models.distinctBy { it.kind }.size == models.size) { "One model for each kind." }
        require(models.distinctBy { it.id }.size == models.size) { "Model ids must differ." }
    }

    fun forKind(kind: ModelKind): CatalogModel? = models.firstOrNull { it.kind == kind }

    fun byId(id: ModelId): CatalogModel? = models.firstOrNull { it.id == id }

    companion object {
        /**
         * The models downloaded for this app. Sizes and checksums are those of the `MANIFEST.md`
         * files in the `models` folder. Moonshine publishes no SHA-256, so its values were computed
         * from the downloaded files, whose CRC32C matched the publisher's.
         */
        val builtIn = ModelCatalog(
            listOf(
                CatalogModel(
                    id = ModelId("parakeet-tdt-0.6b-v3-litertlm"),
                    kind = ModelKind.LiveTranscription,
                    name = "Parakeet TDT 0.6B v3 (LiteRT)",
                    source = "https://huggingface.co/litert-community/parakeet-tdt-0.6b-v3",
                    license = "CC BY 4.0 (https://creativecommons.org/licenses/by/4.0/)",
                    attribution = "Parakeet TDT 0.6B v3 by NVIDIA; LiteRT-LM streaming bundle by litert-community.",
                    files = listOf(
                        CatalogFile(
                            "parakeet_tdt_0.6b_v3_5s_i8_stateful.litertlm",
                            614_588_752,
                            "66c5a74cf6c2c1d2b990901f6cece5bb53e3214dbceafa0989900a6f0eeb3504",
                        ),
                    ),
                ),
                CatalogModel(
                    id = ModelId("parakeet-tdt-0.6b-v3-int8"),
                    kind = ModelKind.Transcription,
                    name = "Parakeet TDT 0.6B v3",
                    source = "https://github.com/k2-fsa/sherpa-onnx/releases/tag/asr-models",
                    license = "CC BY 4.0 (https://creativecommons.org/licenses/by/4.0/); Silero VAD: MIT",
                    attribution = "Parakeet TDT 0.6B v3 by NVIDIA, licensed under CC BY 4.0. Converted to " +
                        "ONNX and quantized to int8 by the sherpa-onnx project. Silero VAD by the Silero team.",
                    files = listOf(
                        CatalogFile(
                            "encoder.int8.onnx",
                            652_282_294,
                            "1afbe69c1ffdabee94755f42e4daf1d93549131a3da11356bda84fcef0f2c479",
                        ),
                        CatalogFile(
                            "decoder.int8.onnx",
                            11_845_274,
                            "0222a86147299d4dee90edf95b6d13827edb42ad8b7c9cf0b2582f030937c0b5",
                        ),
                        CatalogFile(
                            "joiner.int8.onnx",
                            6_355_277,
                            "cbd02f3696e9944970111fb439d9c3fd365a80374565f13f2b9c7007d253fc98",
                        ),
                        CatalogFile(
                            "tokens.txt",
                            93_939,
                            "d58544679ea4bc6ac563d1f545eb7d474bd6cfa467f0a6e2c1dc1c7d37e3c35d",
                        ),
                        // Finds the speech in a recording, to cut it into pieces Parakeet can take.
                        CatalogFile(
                            "silero_vad.onnx",
                            643_854,
                            "9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6",
                        ),
                    ),
                ),
                CatalogModel(
                    id = ModelId("kokoro-82m-gpu-litertlm"),
                    kind = ModelKind.Voice,
                    name = "Kokoro 82M (LiteRT GPU)",
                    source = "https://huggingface.co/litert-community/Kokoro-82M",
                    license = "Apache-2.0",
                    attribution = "Kokoro-82M by hexgrad; LiteRT-LM GPU bundle by litert-community.",
                    files = listOf(
                        CatalogFile(
                            "kokoro_int8_gpu_fp16.litertlm",
                            294_750_530,
                            "1ef178b127ec48c737daf17eabb4cea5f6b3ffbc510aced270fe5c267bbeac52",
                        ),
                    ),
                ),
                CatalogModel(
                    id = ModelId("gemma-4-e2b-it-2e12bfd"),
                    kind = ModelKind.Summary,
                    name = "Gemma 4 E2B",
                    source = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm",
                    license = "Apache-2.0",
                    attribution = "Gemma 4 E2B by Google; LiteRT-LM build by litert-community.",
                    files = listOf(
                        CatalogFile(
                            "gemma-4-E2B-it.litertlm",
                            2_588_147_712,
                            "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c",
                        ),
                    ),
                ),
                CatalogModel(
                    id = ModelId("jev-style-2b-decision-v4.2-q4km"),
                    kind = ModelKind.Decision,
                    name = "Jev-Style 2B v4.2 (Q4_K_M)",
                    source = "https://huggingface.co/chaoliangUNSW/Jev-Style-2B-Decision-v4.2-GGUF",
                    license = "Apache-2.0",
                    attribution = "Jev-Style-2B-Decision-v4.2 by Chaoliang Yan (Qwen3.5-2B fine-tune), Apache-2.0.",
                    files = listOf(
                        CatalogFile(
                            "Jev-Style-2B-Decision-v4.2-Q4_K_M.gguf",
                            1_274_396_128,
                            "70e6bf86783bcc5ebcf37f0eb6db7dd92a25ed16dc017ba1411e0695c9cd073e",
                        ),
                    ),
                ),
            ),
        )
    }
}

internal fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it.toInt() and 0xff) }
