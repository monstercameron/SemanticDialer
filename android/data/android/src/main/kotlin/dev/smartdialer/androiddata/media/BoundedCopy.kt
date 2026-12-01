package dev.smartdialer.androiddata.media

import java.io.InputStream
import java.io.OutputStream

private const val BUFFER_BYTES = 64 * 1024

/** The input held more than it was allowed to. */
internal class TooLargeException : Exception("The file is larger than allowed.")

/**
 * Copies [input] to [output], at most [limit] bytes, in small pieces, and returns how many were
 * copied. A size that a provider reports cannot be trusted, so the bytes themselves are counted.
 * [checkActive] runs before each piece and throws to stop a copy nobody waits for.
 *
 * @throws TooLargeException when there is more than [limit]; what was written must be discarded.
 */
internal fun copyAtMost(input: InputStream, output: OutputStream, limit: Long, checkActive: () -> Unit = {}): Long {
    val buffer = ByteArray(BUFFER_BYTES)
    var copied = 0L
    while (true) {
        checkActive()
        val read = input.read(buffer)
        if (read < 0) return copied
        copied += read
        if (copied > limit) throw TooLargeException()
        output.write(buffer, 0, read)
    }
}
