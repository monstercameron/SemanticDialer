/*
 * Files encrypted at rest. Each has its own random AES-256 key, sealed by a key that never leaves
 * the phone's keystore. The content is sealed in separate chunks with AES-GCM, so that a file can be
 * read from any place, and one that was cut short keeps everything before the cut.
 *
 *   header: "SDSEAL01", chunk size (int), sealed key length (short), sealed key
 *   chunks: length with the last-chunk flag (int), ciphertext with its tag
 *
 * The header and the file's name are authenticated with every chunk.
 */
package dev.smartdialer.platform.audio.store

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Seals each file's key. */
interface AudioKeyWrapper {
    fun wrap(key: ByteArray): ByteArray

    /** Throws when the wrapping key is gone or the value was changed. */
    fun unwrap(wrapped: ByteArray): ByteArray
}

internal const val DEFAULT_CHUNK_BYTES = 32 * 1024
private const val MAX_CHUNK_BYTES = 1024 * 1024
private const val MAX_WRAPPED_BYTES = 1024
private const val KEY_BYTES = 32
private const val TAG_BYTES = 16
private const val LAST = Int.MIN_VALUE
private const val TRANSFORMATION = "AES/GCM/NoPadding"
private val MAGIC = "SDSEAL01".toByteArray()

/** Never repeats within a file, and the last chunk cannot pass for another or another for it. */
private fun parameters(chunk: Long, last: Boolean): GCMParameterSpec {
    val nonce = ByteBuffer.allocate(12)
    nonce.putLong(3, chunk)
    nonce.put(11, if (last) 1 else 0)
    return GCMParameterSpec(TAG_BYTES * 8, nonce.array())
}

/**
 * Encrypts into [sink] under a new key. [close] writes the last chunk, which marks the file whole,
 * and closes the sink. After a failed write nothing more is added.
 */
internal class SealedOutputStream(
    private val sink: OutputStream,
    wrapper: AudioKeyWrapper,
    name: String,
    private val chunkBytes: Int = DEFAULT_CHUNK_BYTES,
    random: SecureRandom = SecureRandom(),
    private val sync: () -> Unit = {},
) : OutputStream() {
    private val key: SecretKeySpec
    private val associated: ByteArray
    private val cipher = Cipher.getInstance(TRANSFORMATION)
    private val buffer = ByteArray(chunkBytes)
    private var filled = 0
    private var chunks = 0L
    private var closed = false
    private var broken = false

    init {
        require(chunkBytes in 1..MAX_CHUNK_BYTES) { "Chunk out of range." }
        val raw = ByteArray(KEY_BYTES).also(random::nextBytes)
        val header = try {
            key = SecretKeySpec(raw, "AES")
            val wrapped = wrapper.wrap(raw)
            require(wrapped.size in 1..MAX_WRAPPED_BYTES) { "The sealed key has an unexpected length." }
            ByteBuffer.allocate(MAGIC.size + 4 + 2 + wrapped.size)
                .put(MAGIC).putInt(chunkBytes).putShort(wrapped.size.toShort()).put(wrapped).array()
        } finally {
            raw.fill(0)
        }
        associated = header + name.toByteArray()
        sink.write(header)
        sink.flush()
    }

    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

    override fun write(b: ByteArray, off: Int, len: Int) {
        if (closed || broken) throw IOException("The file takes no more.")
        if (off < 0 || len < 0 || len > b.size - off) throw IndexOutOfBoundsException()
        var from = off
        var left = len
        while (left > 0) {
            // A full chunk is sent only once more follows, as the last one is marked.
            if (filled == chunkBytes) send(last = false)
            val take = minOf(left, chunkBytes - filled)
            System.arraycopy(b, from, buffer, filled, take)
            filled += take
            from += take
            left -= take
        }
    }

    private fun send(last: Boolean) {
        try {
            cipher.init(Cipher.ENCRYPT_MODE, key, parameters(chunks, last))
            cipher.updateAAD(associated)
            val sealed = cipher.doFinal(buffer, 0, filled)
            val length = if (last) sealed.size or LAST else sealed.size
            sink.write(ByteBuffer.allocate(4).putInt(length).array())
            sink.write(sealed)
            sink.flush()
        } catch (failed: Exception) {
            broken = true
            throw failed
        }
        chunks++
        filled = 0
    }

    override fun close() {
        if (closed) return
        closed = true
        sink.use {
            if (!broken) {
                send(last = true)
                sync()
            }
        }
    }
}

/**
 * A sealed file opened for reading from any place. Bytes are given out only from chunks that proved
 * unchanged. A file cut short gives what it has, with [whole] false; one changed in any other way
 * throws an [IOException].
 */
internal class SealedFile(file: File, wrapper: AudioKeyWrapper, name: String) : RandomBytes {
    private val input = RandomAccessFile(file, "r")
    private val layout: Layout
    private var cached: Pair<Long, ByteArray>? = null

    init {
        var parsed: Layout? = null
        try {
            parsed = parse(wrapper, name)
        } finally {
            if (parsed == null) input.close()
        }
        layout = checkNotNull(parsed)
    }

    private class Layout(
        val key: SecretKeySpec,
        val associated: ByteArray,
        val headerBytes: Long,
        val chunkBytes: Int,
        val chunks: Long,
        val length: Long,
        val whole: Boolean,
    )

    override val length: Long get() = layout.length

    /** False for a file whose writing did not finish. */
    val whole: Boolean get() = layout.whole

    private fun parse(wrapper: AudioKeyWrapper, name: String): Layout {
        val size = input.length()
        val fixed = ByteArray(MAGIC.size + 4 + 2)
        if (size < fixed.size) throw IOException("Not a sealed file.")
        input.readFully(fixed)
        if (!fixed.copyOf(MAGIC.size).contentEquals(MAGIC)) throw IOException("Not a sealed file.")
        val fields = ByteBuffer.wrap(fixed, MAGIC.size, 6)
        val chunkBytes = fields.int
        val wrappedBytes = fields.short.toInt()
        if (chunkBytes !in 1..MAX_CHUNK_BYTES || wrappedBytes !in 1..MAX_WRAPPED_BYTES) {
            throw IOException("A damaged header.")
        }
        if (size < fixed.size + wrappedBytes) throw IOException("Cut short in its header.")
        val wrapped = ByteArray(wrappedBytes).also(input::readFully)
        val raw = try {
            wrapper.unwrap(wrapped)
        } catch (failed: Exception) {
            throw IOException("The file's key cannot be opened.", failed)
        }
        val key = try {
            SecretKeySpec(raw, "AES")
        } finally {
            raw.fill(0)
        }
        val header = fixed + wrapped
        val stride = 4L + chunkBytes + TAG_BYTES
        val body = size - header.size
        val full = body / stride
        val rest = body % stride
        var chunks = full
        var length = full * chunkBytes
        var whole = false
        if (rest >= 4) {
            input.seek(header.size + full * stride)
            val word = input.readInt()
            val sealed = word and LAST.inv()
            if (word and LAST != 0 && sealed in TAG_BYTES..chunkBytes + TAG_BYTES) {
                if (rest > 4L + sealed) throw IOException("Something follows the end of the file.")
                if (rest == 4L + sealed) {
                    chunks++
                    length += sealed - TAG_BYTES
                    whole = true
                }
            }
        }
        if (rest == 0L && full > 0) {
            input.seek(header.size + (full - 1) * stride)
            whole = input.readInt() and LAST != 0
        }
        return Layout(key, header + name.toByteArray(), header.size.toLong(), chunkBytes, chunks, length, whole)
    }

    private fun chunk(index: Long): ByteArray {
        cached?.let { if (it.first == index) return it.second }
        val stride = 4L + layout.chunkBytes + TAG_BYTES
        input.seek(layout.headerBytes + index * stride)
        val word = input.readInt()
        val last = word and LAST != 0
        val sealed = word and LAST.inv()
        val final = index == layout.chunks - 1
        val full = layout.chunkBytes + TAG_BYTES
        val fits = if (final && layout.whole) {
            last && sealed in TAG_BYTES..full
        } else {
            !last && sealed == full
        }
        if (!fits) throw IOException("A chunk was changed.")
        val bytes = ByteArray(sealed).also(input::readFully)
        val plain = try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, layout.key, parameters(index, last))
            cipher.updateAAD(layout.associated)
            cipher.doFinal(bytes)
        } catch (failed: GeneralSecurityException) {
            throw IOException("A chunk was changed.", failed)
        }
        cached = index to plain
        return plain
    }

    override fun read(position: Long, into: ByteArray, offset: Int, count: Int): Int {
        require(position >= 0 && offset >= 0 && count >= 0 && count <= into.size - offset)
        if (position >= layout.length) return -1
        val plain = chunk(position / layout.chunkBytes)
        val from = (position % layout.chunkBytes).toInt()
        val take = minOf(count, plain.size - from)
        System.arraycopy(plain, from, into, offset, take)
        return take
    }

    /** The whole content from the start. Closing it closes this. */
    fun stream(): InputStream = object : InputStream() {
        private var position = 0L

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            val read = this@SealedFile.read(position, b, off, len)
            if (read > 0) position += read
            return read
        }

        override fun close() = this@SealedFile.close()
    }

    override fun close() = input.close()
}
