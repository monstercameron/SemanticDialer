package dev.smartdialer.domain.speech

import dev.smartdialer.model.FileRef
import dev.smartdialer.model.ModelId
import dev.smartdialer.model.ModelInfo
import dev.smartdialer.model.ModelKind
import kotlinx.coroutines.flow.Flow

/** The models the user imported. Nothing is ever downloaded. */
interface ModelStore {
    /** The imported models, each complete and verified. */
    fun models(): Flow<List<ModelInfo>>

    /**
     * Copies a model of [kind] into the app from the files or folders the user picked, checking each
     * file against the app's catalog. Importing a model that is already there replaces it.
     *
     * A model appears only when all of it passed. A rejected or cancelled import leaves nothing
     * behind and keeps any earlier copy. [onProgress] may be called on any thread.
     */
    suspend fun import(
        sources: List<FileRef>,
        kind: ModelKind,
        onProgress: (ImportProgress) -> Unit = {},
    ): ImportResult

    /** Removes a model's files. The user's own source files are never touched. */
    suspend fun delete(id: ModelId): DeleteResult
}

/** How much of an import has been copied and checked. */
data class ImportProgress(val bytesDone: Long, val bytesTotal: Long)

/** What became of an import. */
sealed interface ImportResult {
    /** The model is ready to use. [replaced] says that an earlier copy was there. */
    data class Imported(val model: ModelInfo, val replaced: Boolean = false) : ImportResult

    /** Nothing was imported. */
    data class Rejected(val reason: ImportRejection) : ImportResult
}

/** Why nothing was imported. File names are those of the catalog or of the picked files. */
sealed interface ImportRejection {
    /** The pick holds nothing the catalog knows for this kind. Unknown files are never loaded. */
    data object UnknownFiles : ImportRejection

    /** Some of the model's files were not picked. */
    data class MissingFiles(val names: List<String>) : ImportRejection

    /** A file's size or checksum differs from the catalog's. */
    data class DamagedFile(val name: String) : ImportRejection

    /** The phone lacks room. */
    data class NotEnoughSpace(val neededBytes: Long, val availableBytes: Long) : ImportRejection

    /** A picked file could not be read, or the copy could not be written. */
    data object Unreadable : ImportRejection

    /** The model that would be replaced is loaded now. */
    data object InUse : ImportRejection
}

/** What became of a request to delete a model. */
enum class DeleteResult {
    Deleted,

    /** The model is loaded now. */
    InUse,

    /** There is no such model. */
    NotFound,

    /** Its files could not be removed. */
    Failed,
}
