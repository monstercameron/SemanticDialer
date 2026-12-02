package dev.smartdialer.domain.export

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

private const val CHUNK = 64
private const val ROUNDS = ExportFormat.MIN_ITERATIONS
private val passphrase = "correct horse".toCharArray()

private fun content(size: Int) = ByteArray(size) { (it * 31 + it / 251).toByte() }

private fun sealed(
    plain: ByteArray,
    secret: CharArray = passphrase,
    chunk: Int = CHUNK,
    iterations: Int = ROUNDS,
): ByteArray {
    val out = ByteArrayOutputStream()
    ExportOutputStream(out, secret, iterations, chunk).apply {
        write(plain)
        finish()
    }
    return out.toByteArray()
}

private fun opened(file: ByteArray, secret: CharArray = passphrase): ByteArray =
    ExportInputStream(ByteArrayInputStream(file), secret).readBytes()

private fun assertRefused(file: ByteArray, why: String) {
    try {
        opened(file)
    } catch (_: ExportFileException) {
        return
    }
    throw AssertionError("Read although $why")
}

/** The chunks of a file, each with its length word. */
private fun chunks(file: ByteArray): List<ByteArray> {
    val found = mutableListOf<ByteArray>()
    var at = ExportFormat.HEADER_BYTES
    while (at < file.size) {
        val length = ByteBuffer.wrap(file, at, 4).int and Int.MAX_VALUE
        found.add(file.copyOfRange(at, at + 4 + length))
        at += 4 + length
    }
    return found
}

private fun joined(file: ByteArray, chunks: List<ByteArray>) =
    chunks.fold(file.copyOf(ExportFormat.HEADER_BYTES)) { all, next -> all + next }

/** The header with its checksum made right again, as someone making up a file would. */
private fun rehashed(file: ByteArray, change: (ByteBuffer) -> Unit): ByteArray {
    val copy = file.copyOf()
    change(ByteBuffer.wrap(copy))
    val end = ExportFormat.HEADER_BYTES - 32
    MessageDigest.getInstance("SHA-256").digest(copy.copyOf(end)).copyInto(copy, end)
    return copy
}

class EncryptedStreamTest {
    @Test
    fun everyLengthAroundTheChunksComesBack() {
        listOf(0, 1, CHUNK - 1, CHUNK, CHUNK + 1, 2 * CHUNK - 1, 2 * CHUNK, 5 * CHUNK + 7).forEach { size ->
            val file = sealed(content(size))

            assertArrayEquals("$size bytes", content(size), opened(file))
        }
    }

    @Test
    fun writingAndReadingInPiecesMakesNoDifference() {
        val plain = content(1000)
        val out = ByteArrayOutputStream()
        val stream = ExportOutputStream(out, passphrase, ROUNDS, CHUNK)
        stream.write(plain[0].toInt())
        var at = 1
        var step = 1
        while (at < plain.size) {
            val take = minOf(step, plain.size - at)
            stream.write(plain, at, take)
            at += take
            step = (step * 3) % 200 + 1
        }
        stream.finish()
        // One byte at a time from the source, as a slow stream gives them.
        val slow = object : FilterInputStream(ByteArrayInputStream(out.toByteArray())) {
            override fun read(b: ByteArray, off: Int, len: Int) = super.read(b, off, minOf(len, 1))
        }
        val reader = ExportInputStream(slow, passphrase)

        assertEquals(plain[0].toInt() and 0xFF, reader.read())
        assertArrayEquals(plain.copyOfRange(1, plain.size), reader.readBytes())
        assertEquals(-1, reader.read())
    }

    @Test
    fun aLargeFileFlowsThroughOneChunkAtATime() {
        val total = 32 * 1024 * 1024
        val block = content(10_000)
        var arrived = 0L
        val file = ByteArrayOutputStream()
        val counting = object : OutputStream() {
            override fun write(b: Int) = error("Chunks are written whole.")

            override fun write(b: ByteArray, off: Int, len: Int) {
                arrived += len
                file.write(b, off, len)
            }
        }
        val out = ExportOutputStream(counting, passphrase, ROUNDS)
        var sent = 0
        while (sent < total) {
            out.write(block)
            sent += block.size
            // Never more than a chunk waits to be written.
            assertTrue(sent - arrived <= ExportFormat.DEFAULT_CHUNK_BYTES)
        }
        out.finish()

        var taken = 0L
        val source = object : FilterInputStream(ByteArrayInputStream(file.toByteArray())) {
            override fun read(b: ByteArray, off: Int, len: Int) =
                super.read(b, off, len).also { if (it > 0) taken += it }
        }
        val reader = ExportInputStream(source, passphrase)
        val buffer = ByteArray(block.size)
        var read = 0L
        while (true) {
            var filled = 0
            while (filled < buffer.size) {
                val next = reader.read(buffer, filled, buffer.size - filled)
                if (next < 0) break
                filled += next
            }
            if (filled == 0) break
            assertArrayEquals(block, buffer)
            read += filled
            assertTrue(taken - read <= 2 * ExportFormat.DEFAULT_CHUNK_BYTES)
        }
        assertEquals(sent.toLong(), read)
    }

    @Test
    fun theFileShowsNeitherContentNorPassphraseAndIsNeverTheSame() {
        val plain = "a very private note ".repeat(20).toByteArray()

        val first = sealed(plain)
        val second = sealed(plain)

        assertEquals("SDEXPORT", String(first, 0, 8))
        assertFalse(String(first, Charsets.ISO_8859_1).contains("private"))
        assertFalse(String(first, Charsets.ISO_8859_1).contains(String(passphrase)))
        assertFalse(first.copyOfRange(15, 47).contentEquals(second.copyOfRange(15, 47)))
        assertFalse(chunks(first)[0].contentEquals(chunks(second)[0]))
        assertEquals("correct horse", String(passphrase))
    }

    @Test
    fun aWrongPassphraseIsToldApartFromDamage() {
        val file = sealed(content(200))

        listOf("correct horsf", "Correct horse", "x", "").forEach {
            assertThrows(WrongPassphraseException::class.java) { opened(file, it.toCharArray()) }
        }
        val damaged = file.copyOf().also { it[20]++ }
        assertThrows(DamagedExportException::class.java) { opened(damaged) }
        assertThrows(IllegalArgumentException::class.java) {
            ExportOutputStream(ByteArrayOutputStream(), CharArray(0), ROUNDS)
        }
    }

    @Test
    fun theSameLettersTypedDifferentlyOpenTheFile() {
        val composed = "café".toCharArray()
        val decomposed = "café".toCharArray()
        val file = sealed(content(10), composed)

        assertArrayEquals(content(10), opened(file, decomposed))
    }

    @Test
    fun otherFilesAndNewerVersionsAreRecognised() {
        listOf(ByteArray(0), "SDEXPOR".toByteArray(), "PK not ours at all".toByteArray()).forEach {
            assertThrows(NotAnExportException::class.java) { opened(it) }
        }
        // Whatever follows the version of a newer file.
        val next = ExportFormat.VERSION + 1
        val newer = "SDEXPORT".toByteArray() + byteArrayOf(0, next.toByte(), 99)
        val failure = assertThrows(NewerExportException::class.java) { opened(newer) }
        assertEquals(next, failure.version)
        val none = "SDEXPORT".toByteArray() + byteArrayOf(0, 0) + ByteArray(200)
        assertThrows(DamagedExportException::class.java) { opened(none) }
    }

    @Test
    fun anyChangedBitIsRefused() {
        val file = sealed(content(3 * CHUNK + 5))

        for (at in file.indices) {
            for (bit in listOf(0, 7)) {
                val changed = file.copyOf().also { it[at] = (it[at].toInt() xor (1 shl bit)).toByte() }
                // The key check is only reached with a right checksum, so a change is never taken for a wrong passphrase.
                val failure = assertThrows(ExportFileException::class.java) { opened(changed) }
                assertFalse("Byte $at", failure is WrongPassphraseException)
            }
        }
    }

    @Test
    fun anyShorterOrLongerFileIsRefused() {
        val file = sealed(content(3 * CHUNK))

        for (length in 0 until file.size) assertRefused(file.copyOf(length), "cut to $length bytes")
        assertRefused(file + 0, "a byte was added")
        assertRefused(file + chunks(file).last(), "a chunk was added")
        assertRefused(file + file, "another file follows")
    }

    @Test
    fun chunksCannotBeDroppedMovedRepeatedOrBorrowed() {
        val file = sealed(content(4 * CHUNK + 3))
        val own = chunks(file)
        val other = chunks(sealed(content(4 * CHUNK + 3)))
        assertEquals(5, own.size)
        assertArrayEquals(file, joined(file, own))

        assertRefused(joined(file, own.drop(1)), "the first chunk is gone")
        assertRefused(joined(file, own.take(2) + own.drop(3)), "a middle chunk is gone")
        assertRefused(joined(file, own.dropLast(1)), "the last chunk is gone")
        assertRefused(joined(file, listOf(own[1], own[0]) + own.drop(2)), "chunks changed places")
        assertRefused(joined(file, own.take(2) + own[1] + own.drop(2)), "a chunk is repeated")
        assertRefused(joined(file, listOf(other[0]) + own.drop(1)), "a chunk is from another file")
        // Marking an earlier chunk as the last would cut the file short.
        val marked = own[1].copyOf().also { it[0] = (it[0].toInt() or 0x80).toByte() }
        assertRefused(joined(file, listOf(own[0], marked)), "an earlier chunk poses as the last")
    }

    @Test
    fun aFileThatWasNeverFinishedIsRefused() {
        val out = ByteArrayOutputStream()
        ExportOutputStream(out, passphrase, ROUNDS, CHUNK).use { it.write(content(5 * CHUNK)) }

        assertRefused(out.toByteArray(), "it was not finished")
    }

    @Test
    fun onceDamagedAStreamStaysDamaged() {
        val file = sealed(content(3 * CHUNK)).let { it.copyOf(it.size - 1) }
        val reader = ExportInputStream(ByteArrayInputStream(file), passphrase)

        assertThrows(DamagedExportException::class.java) { reader.readBytes() }
        assertThrows(DamagedExportException::class.java) { reader.read() }
    }

    @Test
    fun aMadeUpHeaderCannotAskForEndlessWorkOrMemory() {
        val file = sealed(content(10))
        val changes: List<(ByteBuffer) -> Unit> = listOf(
            { it.put(10, 2) },
            { it.putInt(11, Int.MAX_VALUE) },
            { it.putInt(11, 1) },
            { it.putInt(11, -5) },
            { it.put(47, 9) },
            { it.putInt(48, Int.MAX_VALUE) },
            { it.putInt(48, 0) },
        )

        changes.forEach { change ->
            assertThrows(DamagedExportException::class.java) { opened(rehashed(file, change)) }
        }
        // A parameter changed within its range no longer fits the key check.
        assertThrows(WrongPassphraseException::class.java) { opened(rehashed(file) { it.putInt(11, ROUNDS + 1) }) }
    }

    @Test
    fun aNewFileUsesTheStrongDefaults() {
        val file = ByteArrayOutputStream()
        ExportOutputStream(file, passphrase).finish()
        val header = ByteBuffer.wrap(file.toByteArray())

        assertEquals(600_000, ExportFormat.DEFAULT_ITERATIONS)
        assertEquals(600_000, header.getInt(11))
        assertEquals(65_536, header.getInt(48))
        assertEquals(0, opened(file.toByteArray()).size)
    }

    @Test
    fun aFailureOfTheSourceIsNotCalledDamage() {
        val failing = object : InputStream() {
            override fun read(): Int = throw IOException("gone")
        }

        val failure = assertThrows(IOException::class.java) { ExportInputStream(failing, passphrase) }

        assertFalse(failure is ExportFileException)
    }

    /** Reads a file using only what docs/export-format.md says, with a PBKDF2 of its own. */
    @Test
    fun theFileIsAsTheDocumentDescribesIt() {
        val plain = content(2 * CHUNK + 9)
        val secret = "påsswörd".toCharArray()
        val file = sealed(plain, secret)
        val header = ByteBuffer.wrap(file)
        val iterations = header.getInt(11)
        val salt = file.copyOfRange(15, 47)

        assertEquals(5, header.getShort(8).toInt())
        assertEquals(1, header.get(10).toInt())
        assertEquals(1, header.get(47).toInt())
        assertEquals(CHUNK, header.getInt(48))

        fun hmac(key: ByteArray, algorithm: String, vararg parts: ByteArray): ByteArray =
            Mac.getInstance(algorithm).run {
                init(SecretKeySpec(key, algorithm))
                parts.forEach(::update)
                doFinal()
            }
        // PBKDF2-HMAC-SHA512, one block of 64 bytes.
        val password = String(secret).toByteArray(Charsets.UTF_8)
        var round = hmac(password, "HmacSHA512", salt, byteArrayOf(0, 0, 0, 1))
        val master = round.copyOf()
        repeat(iterations - 1) {
            round = hmac(password, "HmacSHA512", round)
            round.forEachIndexed { i, byte -> master[i] = (master[i].toInt() xor byte.toInt()).toByte() }
        }
        val parameters = file.copyOf(52)
        val key = hmac(master, "HmacSHA256", "SDEXPORT stream".toByteArray(), parameters)
        val check = hmac(master, "HmacSHA256", "SDEXPORT check".toByteArray(), parameters)

        assertArrayEquals(check, file.copyOfRange(52, 84))
        assertArrayEquals(MessageDigest.getInstance("SHA-256").digest(file.copyOf(84)), file.copyOfRange(84, 116))
        val read = chunks(file).mapIndexed { index, chunk ->
            val last = chunk[0] < 0
            val nonce = ByteBuffer.allocate(12).putLong(3, index.toLong()).put(11, if (last) 1 else 0).array()
            Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
                doFinal(chunk, 4, chunk.size - 4)
            }
        }
        assertArrayEquals(plain, read.reduce(ByteArray::plus))
    }
}
