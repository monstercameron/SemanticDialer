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
                    id = ModelId("moonshine-v2-small-streaming-en-26.11.02"),
                    kind = ModelKind.LiveTranscription,
                    name = "Moonshine v2 Small Streaming, English",
                    source = "https://download.moonshine.ai/model/small-streaming-en/quantized_26_11_02/",
                    license = "MIT",
                    attribution = "Copyright (c) 2025 Useful Sensors, Inc. (dba Moonshine AI)",
                    files = listOf(
                        CatalogFile(
                            "adapter.ort",
                            2_870_320,
                            "100d4806a3ba19b739fa9ae5c952e4d5267983090eea4a085e08d3e0bfd6875b",
                        ),
                        CatalogFile(
                            "cross_kv.ort",
                            5_356_496,
                            "aa0ed033b7065ef744c36dce00228c708b43f2f2410e8ec782a960105c8595f7",
                        ),
                        CatalogFile(
                            "decoder_kv.ort",
                            82_043_616,
                            "e4fae3869851b861177b5e1619c77ec9262365b2747ec322298d11753e88b38d",
                        ),
                        CatalogFile(
                            "encoder.ort",
                            44_148_536,
                            "f61486dc7b017cee99196366dcc977a173f45f2f387b0b7977695d0f0565d234",
                        ),
                        CatalogFile(
                            "frontend.model.ort",
                            26_992,
                            "4a8d5ef7e99a5e3011dbf09ffac4176056587f2aec20f885d606b9f55fbed408",
                        ),
                        CatalogFile(
                            "frontend.weights.ort",
                            7_769_416,
                            "5379f3dfebe849c6cbacf84f0aa7441956f9572efe1720d44aa267e7dff93056",
                        ),
                        CatalogFile(
                            "streaming_config.json",
                            512,
                            "26f02b6afb22d60871a5efd85c3d38e569cc0ddb6c5eb6e93d3260152ae8a47a",
                        ),
                        CatalogFile(
                            "tokenizer.bin",
                            249_974,
                            "6884b35fd6377d4c4d32336a0bc152f36b64d1e45b6503683cdc238250a8472d",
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
                // Only these four: the archive's espeak-ng-data folder is GPL and is never imported.
                CatalogModel(
                    id = ModelId("kokoro-multi-lang-v1.0"),
                    kind = ModelKind.Voice,
                    name = "Kokoro v1.0",
                    source = "https://github.com/k2-fsa/sherpa-onnx/releases/tag/tts-models",
                    license = "Apache-2.0",
                    attribution = "Kokoro-82M by hexgrad; ONNX export by sherpa-onnx. Training audio includes " +
                        "Koniwa tnc (CC BY 3.0) and SIWIS (CC BY 4.0).",
                    files = listOf(
                        CatalogFile(
                            "model.onnx",
                            325_560_556,
                            "b40f62b166ac8164b0627ef48a0b358eda0985e272fb03ef5252e7206305da11",
                        ),
                        CatalogFile(
                            "voices.bin",
                            28_200_960,
                            "1c5a5b983d3d50d8586d437a51f3faa2da7919ce76a013c081e65671a3447c29",
                        ),
                        CatalogFile(
                            "tokens.txt",
                            687,
                            "6ebb6bb288f20f3ae8d004d3c2ca27697da27c037d75e81a60e2a6a663f95425",
                        ),
                        CatalogFile(
                            "lexicon-us-en.txt",
                            5_956_885,
                            "7daaab53a181be9885b853a8582bf1838186317e5dadacbcef9c426d6fa0da14",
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
            ),
        )
    }
}

internal fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it.toInt() and 0xff) }
