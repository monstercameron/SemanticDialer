// Stand-ins for sample pages. They keep everything in memory and touch no file.

package dev.smartdialer.feature.settings.ports

import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.speech.DeleteResult
import dev.smartdialer.domain.speech.ImportProgress
import dev.smartdialer.domain.speech.ImportResult
import dev.smartdialer.domain.speech.ModelStore
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.ModelId
import dev.smartdialer.model.ModelInfo
import dev.smartdialer.model.ModelKind
import dev.smartdialer.model.SAMPLE_ID_PREFIX
import dev.smartdialer.model.VoiceId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.Instant

/** A model store that reads no file: an import only marks a kind as imported. */
internal class SampleModelStore : ModelStore {
    private val imported = MutableStateFlow<List<ModelInfo>>(emptyList())

    override fun models(): Flow<List<ModelInfo>> = imported.asStateFlow()

    override suspend fun import(
        sources: List<FileRef>,
        kind: ModelKind,
        onProgress: (ImportProgress) -> Unit,
    ): ImportResult {
        // The name is never shown: a sample page says that no file was read.
        val model = ModelInfo(ModelId("${SAMPLE_ID_PREFIX}model-${kind.name}"), kind, kind.name, 0, Instant.EPOCH)
        val replaced = imported.value.any { it.id == model.id }
        imported.update { all -> all.filterNot { it.id == model.id } + model }
        return ImportResult.Imported(model, replaced)
    }

    override suspend fun delete(id: ModelId): DeleteResult {
        val before = imported.value
        imported.update { all -> all.filterNot { it.id == id } }
        return if (before.any { it.id == id }) DeleteResult.Deleted else DeleteResult.NotFound
    }
}

/** Export and import that only say they happened. */
internal object SimulatedBackups : BackupFiles {
    override val simulated = true

    override suspend fun export(destination: FileRef, passphrase: CharArray, includeRecordings: Boolean) =
        BackupResult.Done

    override suspend fun import(source: FileRef, passphrase: CharArray, mode: BackupImportMode) = BackupResult.Done
}

/** The invented voice of the sample. */
internal val sampleVoices = VoiceList {
    listOf(AssistantVoice(VoiceId("${SAMPLE_ID_PREFIX}On-device voice 1"), "On-device voice 1"))
}

/** What exists before the app provides anything: stand-ins for the sample, nothing for real data. */
internal class StandInPorts : SettingsPorts {
    private val sampleModels = SampleModelStore()

    override fun models(origin: DataOrigin): ModelStore? = sampleModels.takeIf { origin == DataOrigin.Sample }

    override fun backups(origin: DataOrigin): BackupFiles? = SimulatedBackups.takeIf { origin == DataOrigin.Sample }

    override fun voices(origin: DataOrigin): VoiceList =
        if (origin == DataOrigin.Sample) sampleVoices else VoiceList { emptyList() }
}
