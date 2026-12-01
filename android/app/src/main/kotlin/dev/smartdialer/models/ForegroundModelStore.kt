package dev.smartdialer.models

import dev.smartdialer.domain.speech.ImportProgress
import dev.smartdialer.domain.speech.ImportResult
import dev.smartdialer.domain.speech.ModelStore
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.ModelKind

/** Keeps the process alive while something long runs. */
internal interface KeepAlive {
    fun begin()

    /** Called once for each [begin]. */
    fun end()
}

/** [inner], with the process kept alive for as long as each import runs. */
internal class ForegroundModelStore(private val inner: ModelStore, private val keep: KeepAlive) : ModelStore by inner {
    override suspend fun import(
        sources: List<FileRef>,
        kind: ModelKind,
        onProgress: (ImportProgress) -> Unit,
    ): ImportResult {
        keep.begin()
        try {
            return inner.import(sources, kind, onProgress)
        } finally {
            keep.end()
        }
    }
}
