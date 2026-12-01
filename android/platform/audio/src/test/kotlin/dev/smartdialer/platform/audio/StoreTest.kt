package dev.smartdialer.platform.audio

import dev.smartdialer.domain.export.MediaKind
import dev.smartdialer.domain.recording.AudioSide
import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.model.FileRef
import dev.smartdialer.platform.audio.store.EncryptedMediaStore
import dev.smartdialer.platform.audio.store.SealedFile
import dev.smartdialer.platform.audio.store.SealedOutputStream
import dev.smartdialer.platform.audio.store.SidesWriter
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

private const val CHUNK = 64

class SealedAudioTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val wrapper = FakeKeyWrapper()
    private val plain = ByteArray(CHUNK * 3 + 10) { (it % 251).toByte() }

    private fun sealed(content: ByteArray = plain, name: String = "name"): File {
        val file = folder.newFile()
        SealedOutputStream(file.outputStream(), wrapper, name, CHUNK).use { it.write(content) }
        return file
    }

    private fun read(file: File, name: String = "name"): Pair<ByteArray, Boolean> =
        SealedFile(file, wrapper, name).use { it.stream().readBytes() to it.whole }

    /** Bytes before the first chunk: magic, chunk size, key length and the wrapped key. */
    private val header = 8 + 4 + 2 + 33
    private val stride = 4 + CHUNK + 16

    @Test
    fun givesBackWhatWasWritten() {
        for (size in listOf(0, 1, CHUNK - 1, CHUNK, CHUNK + 1, CHUNK * 2, CHUNK * 3 + 10)) {
            val content = plain.copyOf(size)
            val (back, whole) = read(sealed(content))
            assertArrayEquals(content, back)
            assertTrue("$size bytes", whole)
        }
    }

    @Test
    fun readsFromAnyPlace() {
        SealedFile(sealed(), wrapper, "name").use {
            val into = ByteArray(20)
            assertEquals(14, it.read(CHUNK * 2L - 14, into, 0, 20))
            assertEquals(20, it.read(CHUNK * 1L, into, 0, 20))
            assertArrayEquals(plain.copyOfRange(CHUNK, CHUNK + 20), into)
            assertEquals(-1, it.read(it.length, into, 0, 1))
        }
    }

    @Test
    fun keepsNothingReadableOnDisk() {
        val secret = "the caller said this".repeat(10).toByteArray()
        val stored = sealed(secret).readBytes()
        assertTrue(!String(stored, Charsets.ISO_8859_1).contains("the caller said"))
        assertTrue(!stored.contentEquals(sealed(secret).readBytes()))
    }

    @Test
    fun aFileCutShortKeepsItsWholeChunks() {
        val full = sealed().readBytes()
        for (cut in listOf(header + stride * 2, header + stride * 2 + 3, header + stride * 3 + 9, full.size - 1)) {
            val file = folder.newFile().apply { writeBytes(full.copyOf(cut)) }
            val (back, whole) = read(file)
            val chunks = (cut - header) / stride
            assertArrayEquals(plain.copyOf(minOf(chunks, 3) * CHUNK), back)
            assertEquals(false, whole)
        }
    }

    @Test
    fun aWriterThatNeverClosedLeavesReadableSound() {
        val file = folder.newFile()
        val out = SealedOutputStream(file.outputStream(), wrapper, "name", CHUNK)
        out.write(plain)
        val (back, whole) = read(file)
        assertArrayEquals(plain.copyOf(CHUNK * 3), back)
        assertEquals(false, whole)
        out.close()
    }

    @Test
    fun noticesChanges() {
        val full = sealed().readBytes()
        fun changed(change: (ByteArray) -> ByteArray) = folder.newFile().apply { writeBytes(change(full.copyOf())) }
        val flipped = changed { it.also { bytes -> bytes[header + 10] = (bytes[header + 10] + 1).toByte() } }
        assertThrows(IOException::class.java) { read(flipped) }
        assertThrows(IOException::class.java) { read(changed { it + 0 }) }
        // Two chunks swapped.
        val swapped = changed {
            val first = it.copyOfRange(header, header + stride)
            it.copyInto(it, header, header + stride, header + stride * 2)
            first.copyInto(it, header + stride)
            it
        }
        assertThrows(IOException::class.java) { read(swapped) }
    }

    @Test
    fun aFileCannotStandInForAnother() {
        assertThrows(IOException::class.java) { read(sealed(), "another") }
    }

    @Test
    fun theStoreKeepsItsOwnFilesOnly() {
        val store = EncryptedMediaStore(File(folder.root, "audio"), wrapper)
        val file = store.newFile(MediaKind.Recording)
        assertTrue(store.owns(file))
        assertNull(store.read(file))
        assertNull(store.size(file))
        store.write(file).use { it.write(plain) }
        assertEquals(plain.size.toLong(), store.size(file))
        assertArrayEquals(plain, store.read(file)!!.use { it.readBytes() })
        assertTrue(store.isWhole(file))
        assertThrows(IOException::class.java) { store.write(file) }
        assertTrue(store.delete(file))
        assertTrue(store.delete(file))
        assertNull(store.read(file))
        val outside = FileRef("../" + file.value)
        assertEquals(false, store.delete(outside))
        assertNull(store.read(outside))
        assertThrows(IllegalArgumentException::class.java) { store.write(outside) }
    }
}

class SidesWriterTest {
    private val out = ByteArrayOutputStream()

    private fun chunk(side: AudioSide, vararg bytes: Byte) = CallAudioChunk(bytes, 16_000, side = side)

    private fun body() = out.toByteArray().drop(44)

    @Test
    fun interleavesTheSidesAndPadsTheShorterAtTheEnd() {
        SidesWriter(out, listOf(AudioSide.Them, AudioSide.Me), 16_000).use {
            it.add(chunk(AudioSide.Me, 3, 0))
            it.add(chunk(AudioSide.Them, 1, 0, 2, 0))
        }
        assertEquals(listOf<Byte>(1, 0, 3, 0, 2, 0, 0, 0), body())
    }

    @Test
    fun doesNotWaitForeverForASideThatFallsBehind() {
        val writer = SidesWriter(out, listOf(AudioSide.Them, AudioSide.Me), 16_000)
        writer.add(CallAudioChunk(ByteArray(16_000 * 2 * 3) { 1 }, 16_000, side = AudioSide.Them))
        // Two seconds may wait; the third is written with silence beside it.
        assertEquals(16_000 * 4, body().size)
        assertEquals(setOf(AudioSide.Me), writer.silentSides)
        writer.close()
        assertEquals(16_000 * 4 * 3, body().size)
        assertEquals(3, writer.duration.seconds)
    }

    @Test
    fun refusesSoundThatDoesNotBelong() {
        val writer = SidesWriter(out, listOf(AudioSide.Them), 16_000)
        assertThrows(IOException::class.java) { writer.add(chunk(AudioSide.Me, 1, 0)) }
        assertThrows(IOException::class.java) { writer.add(CallAudioChunk(ByteArray(2), 8_000, side = AudioSide.Them)) }
    }
}
