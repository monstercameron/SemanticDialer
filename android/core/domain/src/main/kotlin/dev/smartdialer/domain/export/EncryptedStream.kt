/*
 * The outer layer of the export file: a header, then the content in separately authenticated chunks
 * (docs/export-format.md). Only what Android and the JDK provide is used.
 *
 * Memory use does not grow with the file: one chunk is held at a time.
 */
package dev.smartdialer.domain.export

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.Normalizer
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** The fixed numbers of the file format. */
object ExportFormat {
    /**
     * The version this app writes and the newest it reads. Raise it for any change an older app
     * could misread or would silently drop, new fields included.
     */
    const val VERSION = 5

    /** PBKDF2 with HMAC-SHA-512. */
    const val KDF_PBKDF2_SHA512 = 1

    /** AES-256-GCM in chunks. */
    const val CIPHER_AES_256_GCM = 1

    /** The PBKDF2 rounds of a new file. The number used is stored in the file. */
    const val DEFAULT_ITERATIONS = 600_000

    /** The fewest rounds accepted. Fewer than the default are meant for tests only. */
    const val MIN_ITERATIONS = 1_000

    /** The most rounds accepted, so that a made-up file cannot keep the phone busy for hours. */
    const val MAX_ITERATIONS = 10_000_000

    const val DEFAULT_CHUNK_BYTES = 64 * 1024
    const val MIN_CHUNK_BYTES = 64
    const val MAX_CHUNK_BYTES = 1024 * 1024

    const val SALT_BYTES = 32

    /** The length of the whole header, after which the first chunk starts. */
    const val HEADER_BYTES = 116

    /** Where the header's parameters end and its key check begins. */
    internal const val PARAMETER_BYTES = 52
    internal const val HASH_BYTES = 32
    internal const val TAG_BYTES = 16
    internal const val LAST_CHUNK = Int.MIN_VALUE

    internal val MAGIC: ByteArray get() = "SDEXPORT".toByteArray(Charsets.US_ASCII)
}

/** Why a file cannot be read as an export. */
sealed class ExportFileException(message: String) : IOException(message)

class NotAnExportException : ExportFileException("This is not an export file.")

class NewerExportException(val version: Int) : ExportFileException("The file is of the newer version $version.")

class WrongPassphraseException : ExportFileException("The passphrase does not fit this file.")

/** The file is cut short, changed or not written as the format says. */
class DamagedExportException(message: String) : ExportFileException(message)

private const val TRANSFORMATION = "AES/GCM/NoPadding"
private const val MAC = "HmacSHA256"

private class Keys(val stream: SecretKeySpec, val check: ByteArray)

/** The same text typed with another keyboard gives the same key. */
private fun normalized(passphrase: CharArray): CharArray = if (passphrase.all { it.code < 128 }) {
    passphrase.copyOf()
} else {
    Normalizer.normalize(String(passphrase), Normalizer.Form.NFC).toCharArray()
}

/** Both keys depend on the passphrase and on every parameter in the header. */
private fun deriveKeys(passphrase: CharArray, salt: ByteArray, iterations: Int, parameters: ByteArray): Keys {
    val text = normalized(passphrase)
    val spec = PBEKeySpec(text, salt, iterations, 512)
    val master = try {
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA512").generateSecret(spec).encoded
    } finally {
        spec.clearPassword()
        text.fill('\u0000')
    }
    fun derive(purpose: String): ByteArray = Mac.getInstance(MAC).run {
        init(SecretKeySpec(master, MAC))
        update(purpose.toByteArray(Charsets.US_ASCII))
        doFinal(parameters)
    }
    return try {
        Keys(SecretKeySpec(derive("SDEXPORT stream"), "AES"), derive("SDEXPORT check"))
    } finally {
        master.fill(0)
    }
}

private fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)

/** Never repeats within a file, and the last chunk cannot pass for another or another for it. */
private fun nonce(chunk: Long, last: Boolean): ByteArray =
    ByteBuffer.allocate(12).position(3).putLong(chunk).put(if (last) 1.toByte() else 0.toByte()).array()

/**
 * Encrypts what is written to it into [sink]. The file is complete only after [finish]; one that
 * was never finished is refused when read. [sink] is not closed.
 */
class ExportOutputStream(
    private val sink: OutputStream,
    passphrase: CharArray,
    iterations: Int = ExportFormat.DEFAULT_ITERATIONS,
    chunkBytes: Int = ExportFormat.DEFAULT_CHUNK_BYTES,
    random: SecureRandom = SecureRandom(),
) : OutputStream() {
    private val key: SecretKeySpec
    private val cipher = Cipher.getInstance(TRANSFORMATION)
    private val buffer: ByteArray
    private var filled = 0
    private var chunks = 0L
    private var finished = false

    init {
        require(passphrase.isNotEmpty()) { "A passphrase is needed." }
        require(iterations in ExportFormat.MIN_ITERATIONS..ExportFormat.MAX_ITERATIONS) { "Iterations out of range." }
        require(chunkBytes in ExportFormat.MIN_CHUNK_BYTES..ExportFormat.MAX_CHUNK_BYTES) { "Chunk out of range." }
        buffer = ByteArray(chunkBytes)
        val salt = ByteArray(ExportFormat.SALT_BYTES).also(random::nextBytes)
        val parameters = ByteBuffer.allocate(ExportFormat.PARAMETER_BYTES)
            .put(ExportFormat.MAGIC)
            .putShort(ExportFormat.VERSION.toShort())
            .put(ExportFormat.KDF_PBKDF2_SHA512.toByte())
            .putInt(iterations)
            .put(salt)
            .put(ExportFormat.CIPHER_AES_256_GCM.toByte())
            .putInt(chunkBytes)
            .array()
        val keys = deriveKeys(passphrase, salt, iterations, parameters)
        key = keys.stream
        val checked = parameters + keys.check
        sink.write(checked + sha256(checked))
    }

    override fun write(b: Int) {
        write(byteArrayOf(b.toByte()), 0, 1)
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        check(!finished) { "The file is already finished." }
        if (off < 0 || len < 0 || len > b.size - off) throw IndexOutOfBoundsException()
        var from = off
        var left = len
        while (left > 0) {
            // A full chunk is sent only once more follows, as the last one is marked.
            if (filled == buffer.size) send(last = false)
            val take = minOf(left, buffer.size - filled)
            System.arraycopy(b, from, buffer, filled, take)
            filled += take
            from += take
            left -= take
        }
    }

    private fun send(last: Boolean) {
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(ExportFormat.TAG_BYTES * 8, nonce(chunks, last)))
        val sealed = cipher.doFinal(buffer, 0, filled)
        val length = if (last) sealed.size or ExportFormat.LAST_CHUNK else sealed.size
        sink.write(ByteBuffer.allocate(4).putInt(length).array())
        sink.write(sealed)
        chunks++
        filled = 0
    }

    /** Writes the last chunk and flushes. Only this makes the file complete. */
    fun finish() {
        check(!finished) { "The file is already finished." }
        send(last = true)
        finished = true
        sink.flush()
    }

    /** Does not finish the file: only [finish] says that everything was written. */
    override fun close() = Unit
}

/**
 * Reads what [ExportOutputStream] wrote. Making one reads the header. Bytes are given out only from
 * chunks that proved unchanged, and the end is reported only after the last chunk, with nothing
 * following it. Whatever is wrong throws an [ExportFileException]; a failure of [source] itself
 * throws whatever it throws. [source] is not closed.
 *
 * Bytes read before the end are genuine but may be followed by damage, so act on them only after
 * reaching the end.
 */
class ExportInputStream(private val source: InputStream, passphrase: CharArray) : InputStream() {
    val version: Int
    private val key: SecretKeySpec
    private val chunkBytes: Int
    private val cipher = Cipher.getInstance(TRANSFORMATION)
    private var plain = ByteArray(0)
    private var position = 0
    private var chunks = 0L
    private var ended = false
    private var failure: ExportFileException? = null

    init {
        val magic = ByteArray(ExportFormat.MAGIC.size)
        if (fill(magic) != magic.size || !magic.contentEquals(ExportFormat.MAGIC)) throw NotAnExportException()
        val versionBytes = exactly(2)
        version = ByteBuffer.wrap(versionBytes).short.toInt() and 0xFFFF
        // Nothing past the version is assumed about a newer file.
        if (version > ExportFormat.VERSION) throw NewerExportException(version)
        if (version < 1) throw DamagedExportException("No such version.")
        val rest = exactly(ExportFormat.HEADER_BYTES - magic.size - 2)
        val header = magic + versionBytes + rest
        val checked = header.copyOf(header.size - ExportFormat.HASH_BYTES)
        if (!sha256(checked).contentEquals(header.copyOfRange(checked.size, header.size))) {
            throw DamagedExportException("The header is damaged.")
        }
        val parameters = header.copyOf(ExportFormat.PARAMETER_BYTES)
        val fields = ByteBuffer.wrap(parameters, magic.size + 2, ExportFormat.PARAMETER_BYTES - magic.size - 2)
        val kdf = fields.get().toInt()
        val iterations = fields.int
        val salt = ByteArray(ExportFormat.SALT_BYTES).also { fields.get(it) }
        val algorithm = fields.get().toInt()
        chunkBytes = fields.int
        if (kdf != ExportFormat.KDF_PBKDF2_SHA512 ||
            algorithm != ExportFormat.CIPHER_AES_256_GCM ||
            iterations !in ExportFormat.MIN_ITERATIONS..ExportFormat.MAX_ITERATIONS ||
            chunkBytes !in ExportFormat.MIN_CHUNK_BYTES..ExportFormat.MAX_CHUNK_BYTES
        ) {
            throw DamagedExportException("The header names something this format does not have.")
        }
        if (passphrase.isEmpty()) throw WrongPassphraseException()
        val keys = deriveKeys(passphrase, salt, iterations, parameters)
        if (!MessageDigest.isEqual(keys.check, checked.copyOfRange(ExportFormat.PARAMETER_BYTES, checked.size))) {
            throw WrongPassphraseException()
        }
        key = keys.stream
    }

    /** Reads until [into] is full or the source ends, and returns how much was read. */
    private fun fill(into: ByteArray): Int {
        var count = 0
        while (count < into.size) {
            val read = source.read(into, count, into.size - count)
            if (read < 0) break
            count += read
        }
        return count
    }

    private fun exactly(size: Int): ByteArray {
        val bytes = ByteArray(size)
        if (fill(bytes) != size) throw DamagedExportException("The file is cut short.")
        return bytes
    }

    private fun nextChunk() {
        val word = ByteBuffer.wrap(exactly(4)).int
        val last = word and ExportFormat.LAST_CHUNK != 0
        val length = word and ExportFormat.LAST_CHUNK.inv()
        val full = chunkBytes + ExportFormat.TAG_BYTES
        val fits = if (last) length in ExportFormat.TAG_BYTES..full else length == full
        if (!fits) throw DamagedExportException("A chunk has an impossible length.")
        val sealed = exactly(length)
        val opened = try {
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(ExportFormat.TAG_BYTES * 8, nonce(chunks, last)))
            cipher.doFinal(sealed)
        } catch (_: GeneralSecurityException) {
            throw DamagedExportException("A chunk was changed.")
        }
        if (last && source.read() != -1) throw DamagedExportException("Something follows the end of the file.")
        plain = opened
        position = 0
        chunks++
        ended = last
    }

    /** False at the end of the file. */
    private fun ready(): Boolean {
        failure?.let { throw it }
        while (position == plain.size) {
            if (ended) return false
            try {
                nextChunk()
            } catch (e: ExportFileException) {
                // A damaged file stays damaged, whoever asks again.
                failure = e
                throw e
            }
        }
        return true
    }

    override fun read(): Int = if (ready()) plain[position++].toInt() and 0xFF else -1

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (off < 0 || len < 0 || len > b.size - off) throw IndexOutOfBoundsException()
        if (len == 0) return 0
        if (!ready()) return -1
        val take = minOf(len, plain.size - position)
        System.arraycopy(plain, position, b, off, take)
        position += take
        return take
    }
}
