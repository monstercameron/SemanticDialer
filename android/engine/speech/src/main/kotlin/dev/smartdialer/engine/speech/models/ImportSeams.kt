package dev.smartdialer.engine.speech.models

import dev.smartdialer.model.FileRef
import java.io.File
import java.io.IOException
import java.io.InputStream

/** A file the user picked: its [name], its size if known, and a way to [open] it for reading. */
class PickedFile(val name: String, val sizeBytes: Long?, val open: () -> InputStream)

/** Looks into what the user picked. */
fun interface PickedFiles {
    /** The files that [sources] name, with those inside any picked folder. */
    @Throws(IOException::class)
    fun list(sources: List<FileRef>): List<PickedFile>
}

/** Room on the disk that holds a folder. */
interface StorageSpace {
    /** How many bytes the app could write into [directory]. */
    @Throws(IOException::class)
    fun availableBytes(directory: File): Long

    /** Asks the system to free what is needed for [bytes] more, such as other apps' caches. */
    @Throws(IOException::class)
    fun reserve(directory: File, bytes: Long)
}
