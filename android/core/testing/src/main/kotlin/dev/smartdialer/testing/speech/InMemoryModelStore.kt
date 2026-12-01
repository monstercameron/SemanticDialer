package dev.smartdialer.testing.speech

import dev.smartdialer.domain.speech.DeleteResult
import dev.smartdialer.domain.speech.ImportProgress
import dev.smartdialer.domain.speech.ImportRejection
import dev.smartdialer.domain.speech.ImportResult
import dev.smartdialer.domain.speech.ModelStore
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.ModelId
import dev.smartdialer.model.ModelInfo
import dev.smartdialer.model.ModelKind
import dev.smartdialer.model.SAMPLE_ID_PREFIX
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant

/**
 * A model store that copies no files. An import takes [steps] reports, [stepMillis] apart, and makes
 * one model of each kind. [inUse] names the kinds loaded now.
 */
class InMemoryModelStore(
    private val now: () -> Instant,
    private val stepMillis: Long = 0,
    private val steps: Int = 4,
    private val sizeBytes: Long = 1_000,
    private val inUse: () -> Set<ModelKind> = { emptySet() },
) : ModelStore {
    /** When set, imports are rejected for this reason. */
    var rejection: ImportRejection? = null

    private val imported = MutableStateFlow<List<ModelInfo>>(emptyList())

    override fun models(): Flow<List<ModelInfo>> = imported.asStateFlow()

    override suspend fun import(
        sources: List<FileRef>,
        kind: ModelKind,
        onProgress: (ImportProgress) -> Unit,
    ): ImportResult {
        rejection?.let { return ImportResult.Rejected(it) }
        if (sources.isEmpty()) return ImportResult.Rejected(ImportRejection.UnknownFiles)
        val id = ModelId("${SAMPLE_ID_PREFIX}model-${kind.name}")
        val replaces = imported.value.any { it.id == id }
        if (replaces && kind in inUse()) return ImportResult.Rejected(ImportRejection.InUse)
        for (step in 1..steps) {
            delay(stepMillis)
            onProgress(ImportProgress(sizeBytes * step / steps, sizeBytes))
        }
        val model = ModelInfo(id, kind, "Sample ${kind.name} model", sizeBytes, now())
        imported.value = imported.value.filterNot { it.id == id } + model
        return ImportResult.Imported(model, replaces)
    }

    override suspend fun delete(id: ModelId): DeleteResult {
        val model = imported.value.firstOrNull { it.id == id } ?: return DeleteResult.NotFound
        if (model.kind in inUse()) return DeleteResult.InUse
        imported.value -= model
        return DeleteResult.Deleted
    }
}
