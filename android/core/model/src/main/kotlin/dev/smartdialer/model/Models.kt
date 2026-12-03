package dev.smartdialer.model

import java.time.Instant

/** What an on-device model is used for. */
enum class ModelKind { LiveTranscription, Transcription, Voice, Summary, Decision }

/** A model the user imported. */
data class ModelInfo(
    val id: ModelId,
    val kind: ModelKind,
    val name: String,
    val sizeBytes: Long,
    val importedAt: Instant,
    /** The checksum of the imported content, as lowercase hex. */
    val sha256: String? = null,
)
