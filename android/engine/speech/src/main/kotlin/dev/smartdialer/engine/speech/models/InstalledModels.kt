package dev.smartdialer.engine.speech.models

import dev.smartdialer.model.ModelInfo
import dev.smartdialer.model.ModelKind
import java.io.File
import java.io.IOException
import java.time.Instant

/** Written last into a model's folder: when it was imported, in milliseconds. */
internal const val IMPORT_MARKER = "imported"

/**
 * Reads which models are in [root] and changes nothing, so any process may use it, for example one
 * that only runs engines. A model counts when all its files are there with the right sizes. Their
 * checksums were checked when they were imported. These calls read the disk.
 */
class InstalledModels(private val root: File, private val catalog: ModelCatalog = ModelCatalog.builtIn) {
    fun list(): List<ModelInfo> = catalog.models.mapNotNull(::info)

    /** The folder holding the files of the model of [kind], named as in the catalog, or null. */
    fun directory(kind: ModelKind): File? {
        val model = catalog.forKind(kind) ?: return null
        return folder(model).takeIf { info(model) != null }
    }

    internal fun folder(model: CatalogModel, suffix: String = ""): File = File(root, model.id.value + suffix)

    internal fun info(model: CatalogModel): ModelInfo? {
        val folder = folder(model)
        if (model.files.any { File(folder, it.name).length() != it.sizeBytes }) return null
        val importedAt = try {
            File(folder, IMPORT_MARKER).readText().toLongOrNull() ?: return null
        } catch (_: IOException) {
            return null
        }
        return ModelInfo(
            id = model.id,
            kind = model.kind,
            name = model.name,
            sizeBytes = model.sizeBytes,
            importedAt = Instant.ofEpochMilli(importedAt),
            sha256 = model.sha256,
        )
    }
}
