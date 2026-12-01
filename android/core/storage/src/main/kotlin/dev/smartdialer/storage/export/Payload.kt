/*
 * The content inside the encrypted stream: a series of frames, each a type byte, a length and that
 * many bytes (docs/export-format.md). The order is one manifest, the files, the records, one end.
 */
package dev.smartdialer.storage.export

import dev.smartdialer.domain.export.DamagedExportException
import dev.smartdialer.domain.export.ExportOptions
import dev.smartdialer.storage.db.Codec
import dev.smartdialer.storage.db.Fields
import dev.smartdialer.storage.db.child
import dev.smartdialer.storage.db.flag
import dev.smartdialer.storage.db.long
import dev.smartdialer.storage.db.text
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant

internal object FrameType {
    const val MANIFEST = 1
    const val FILE_BEGIN = 2
    const val FILE_DATA = 3
    const val FILE_END = 4
    const val RECORD = 5
    const val END = 6
}

/** The most bytes of a file in one frame. */
internal const val DATA_FRAME_BYTES = 64 * 1024

/** The most bytes of any other frame, so that a made-up length cannot ask for all the memory. */
internal const val LARGEST_FRAME = 16 * 1024 * 1024

/** The first frame: what the file is. */
internal data class Manifest(val createdAt: Instant, val options: ExportOptions, val fileBytes: Long)

internal class PayloadWriter(output: OutputStream) {
    private val out = DataOutputStream(output)
    private val counts = sortedMapOf<String, Long>()
    private var files = 0L

    private fun frame(type: Int, bytes: ByteArray, length: Int = bytes.size) {
        check(length <= LARGEST_FRAME) { "An item is too large to export." }
        out.writeByte(type)
        out.writeInt(length)
        out.write(bytes, 0, length)
    }

    private fun fields(type: Int, fields: Fields) = frame(type, Codec.write(fields))

    fun manifest(manifest: Manifest) = fields(
        FrameType.MANIFEST,
        mapOf(
            "createdAt" to listOf(manifest.createdAt.epochSecond, manifest.createdAt.nano.toLong()),
            "recordings" to manifest.options.includeRecordings,
            "transcripts" to manifest.options.includeTranscripts,
            "fileBytes" to manifest.fileBytes,
        ),
    )

    fun beginFile(id: String, kind: String) = fields(FrameType.FILE_BEGIN, mapOf("id" to id, "kind" to kind))

    fun data(bytes: ByteArray, length: Int) = frame(FrameType.FILE_DATA, bytes, length)

    fun endFile(length: Long) {
        fields(FrameType.FILE_END, mapOf("length" to length))
        files++
    }

    fun record(type: String, data: Fields) {
        fields(FrameType.RECORD, mapOf("type" to type, "data" to data))
        counts[type] = (counts[type] ?: 0L) + 1
    }

    fun end() {
        fields(FrameType.END, mapOf("files" to files, "records" to counts))
        out.flush()
    }
}

internal class Frame(val type: Int, val bytes: ByteArray) {
    fun fields(): Fields = readingFile { Codec.read(bytes) }
}

/** What [block] makes of something read from the file; any failure to make it means damage. */
internal fun <T> readingFile(block: () -> T): T = try {
    block()
} catch (e: DamagedExportException) {
    throw e
} catch (e: Exception) {
    throw DamagedExportException("An item cannot be understood (${e.javaClass.simpleName}).")
}

internal class PayloadReader(private val input: InputStream) {
    private val data = DataInputStream(input)

    fun next(): Frame = try {
        val type = data.readUnsignedByte()
        val length = data.readInt()
        val most = if (type == FrameType.FILE_DATA) DATA_FRAME_BYTES else LARGEST_FRAME
        if (length !in 0..most) throw DamagedExportException("A frame has an impossible length.")
        Frame(type, ByteArray(length).also { data.readFully(it) })
    } catch (_: EOFException) {
        throw DamagedExportException("The content stops early.")
    }

    fun manifest(): Manifest {
        val frame = next()
        if (frame.type != FrameType.MANIFEST) throw DamagedExportException("No manifest.")
        val fields = frame.fields()
        return readingFile {
            val (seconds, nanos) = (fields.getValue("createdAt") as List<*>).map { it as Long }
            Manifest(
                Instant.ofEpochSecond(seconds, nanos),
                ExportOptions(fields.flag("recordings"), fields.flag("transcripts")),
                fields.long("fileBytes"),
            )
        }
    }

    /** Checks the end frame against what was read, and that nothing follows it. */
    fun end(frame: Frame, files: Long, records: Map<String, Long>) {
        val fields = frame.fields()
        readingFile {
            require(fields.long("files") == files) { "A file is missing." }
            val expected = fields.child("records")
            require(expected.keys == records.keys && records.all { expected.long(it.key) == it.value }) {
                "A record is missing."
            }
            require(fields.keys == setOf("files", "records")) { "Unknown end." }
        }
        // Reaching the end of the stream is also what proves that the file was not cut short.
        if (input.read() != -1) throw DamagedExportException("Something follows the end.")
    }

    fun record(frame: Frame): Pair<String, Fields> {
        val fields = frame.fields()
        return readingFile { fields.text("type") to fields.child("data") }
    }
}
