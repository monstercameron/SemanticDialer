package dev.smartdialer.feature.settings.data

import androidx.lifecycle.viewModelScope
import dev.smartdialer.domain.speech.DeleteResult
import dev.smartdialer.domain.speech.ImportRejection
import dev.smartdialer.domain.speech.ImportResult
import dev.smartdialer.domain.speech.ModelStore
import dev.smartdialer.feature.settings.common.SettingsViewModel
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.ModelInfo
import dev.smartdialer.model.ModelKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Why the last thing asked of a model did not happen. */
internal sealed interface ModelProblem {
    data class Rejected(val reason: ImportRejection) : ModelProblem

    data class NotDeleted(val result: DeleteResult) : ModelProblem
}

/** The last thing that finished, to say aloud once. */
internal enum class ModelEvent { Imported, Deleted, Failed }

/** One kind of model. */
internal data class ModelRow(
    val model: ModelInfo? = null,
    /** How much of a running import is done, from 0 to 1, or null when none is running. */
    val progress: Float? = null,
    val problem: ModelProblem? = null,
)

internal data class ModelsState(
    /** A row for each kind, or null when there is no model store. */
    val rows: Map<ModelKind, ModelRow>?,
    val event: Pair<ModelKind, ModelEvent>? = null,
)

private data class Work(
    val progress: Map<ModelKind, Float> = emptyMap(),
    val problems: Map<ModelKind, ModelProblem> = emptyMap(),
    val event: Pair<ModelKind, ModelEvent>? = null,
)

/**
 * Imports and deletes models through [store]. An import goes on while the user is on other pages.
 */
internal class ModelsViewModel(private val store: ModelStore?) : SettingsViewModel() {
    private val work = MutableStateFlow(Work())
    private val imports = HashMap<ModelKind, Job>()
    private val models = store?.models()?.catch { emit(emptyList()) } ?: flowOf(emptyList())

    val state: StateFlow<ModelsState> = combine(models, work) { all, now -> stateOf(all, now) }
        .asState(stateOf(emptyList(), Work()))

    private fun stateOf(all: List<ModelInfo>, now: Work): ModelsState {
        if (store == null) return ModelsState(null)
        val rows = ModelKind.entries.associateWith { kind ->
            ModelRow(
                model = all.filter { it.kind == kind }.maxByOrNull { it.importedAt },
                progress = now.progress[kind],
                problem = now.problems[kind],
            )
        }
        return ModelsState(rows, now.event)
    }

    /** Copies in the model of [kind] from what the user picked. Does nothing while one is running. */
    fun import(kind: ModelKind, sources: List<FileRef>) {
        val models = store ?: return
        val previous = imports[kind]
        if (sources.isEmpty() || previous?.isActive == true) return
        starting(kind)
        imports[kind] = viewModelScope.launch {
            // A stopped import may still be clearing up, and must not take this one's progress along.
            previous?.join()
            starting(kind)
            try {
                val result = try {
                    models.import(sources, kind) { done ->
                        if (done.bytesTotal > 0) report(kind, done.bytesDone.toFloat() / done.bytesTotal)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    ImportResult.Rejected(ImportRejection.Unreadable)
                }
                when (result) {
                    is ImportResult.Imported -> finished(kind, ModelEvent.Imported)
                    is ImportResult.Rejected -> failed(kind, ModelProblem.Rejected(result.reason))
                }
            } finally {
                work.update { it.copy(progress = it.progress - kind) }
            }
        }
    }

    /** Stops a running import. Nothing of it is kept, and any earlier copy stays. */
    fun cancel(kind: ModelKind) {
        imports[kind]?.cancel()
    }

    fun delete(kind: ModelKind) {
        val models = store ?: return
        viewModelScope.launch {
            val result = try {
                models.models().first().filter { it.kind == kind }
                    .map { models.delete(it.id) }
                    .firstOrNull { it != DeleteResult.Deleted } ?: DeleteResult.Deleted
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                DeleteResult.Failed
            }
            if (result == DeleteResult.Deleted) {
                finished(kind, ModelEvent.Deleted)
            } else {
                failed(kind, ModelProblem.NotDeleted(result))
            }
        }
    }

    private fun starting(kind: ModelKind) = work.update {
        it.copy(progress = it.progress + (kind to 0f), problems = it.problems - kind, event = null)
    }

    /** Called on any thread. A late report must not bring back a finished import. */
    private fun report(kind: ModelKind, fraction: Float) = work.update {
        if (kind in it.progress) it.copy(progress = it.progress + (kind to fraction.coerceIn(0f, 1f))) else it
    }

    private fun finished(kind: ModelKind, event: ModelEvent) =
        work.update { it.copy(problems = it.problems - kind, event = kind to event) }

    private fun failed(kind: ModelKind, problem: ModelProblem) = work.update {
        it.copy(problems = it.problems + (kind to problem), event = kind to ModelEvent.Failed)
    }
}
