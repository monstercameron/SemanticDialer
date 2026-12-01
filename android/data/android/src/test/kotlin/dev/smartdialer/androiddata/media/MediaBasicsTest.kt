package dev.smartdialer.androiddata.media

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class MediaBasicsTest {
    @Test
    fun `formats are recognised by their first bytes`() {
        assertEquals(MediaFormat.Jpeg, sniffMedia(MediaBytes.jpeg))
        assertEquals(MediaFormat.Png, sniffMedia(MediaBytes.png))
        assertEquals(MediaFormat.Gif, sniffMedia(MediaBytes.gif))
        assertEquals(MediaFormat.Webp, sniffMedia(MediaBytes.webp(animated = false)))
        assertEquals(MediaFormat.AnimatedWebp, sniffMedia(MediaBytes.webp(animated = true)))
        assertEquals(MediaFormat.Heif, sniffMedia(MediaBytes.iso("heic")))
        assertEquals(MediaFormat.Avif, sniffMedia(MediaBytes.iso("avif")))
        assertEquals(MediaFormat.Mp4, sniffMedia(MediaBytes.iso("isom")))
        assertEquals(MediaFormat.Mp4, sniffMedia(MediaBytes.iso("qt  ")))
        assertEquals(MediaFormat.Webm, sniffMedia(MediaBytes.webm))
    }

    @Test
    fun `other and cut off files are not taken`() {
        assertNull(sniffMedia(ByteArray(0)))
        assertNull(sniffMedia("<svg xmlns='http://www.w3.org/2000/svg'/>".toByteArray()))
        assertNull(sniffMedia("%PDF-1.7".toByteArray()))
        assertNull(sniffMedia(MediaBytes.gif.copyOf(4)))
        assertNull(sniffMedia("RIFF....WAVEfmt ".toByteArray()))
    }

    @Test
    fun `a file name is made safe to show`() {
        assertEquals("beach.jpg", shownFileName("  beach.jpg "))
        assertEquals("a b.png", shownFileName("a‮ b\n.png"))
        assertNull(shownFileName(null))
        assertNull(shownFileName(" ‏\n "))
    }

    @Test
    fun `a long file name is cut in the middle, whole characters kept`() {
        val long = "a".repeat(200) + ".jpeg"
        val shown = checkNotNull(shownFileName(long))
        assertEquals(80, shown.length)
        assertTrue(shown.startsWith("aaaa") && shown.endsWith(".jpeg") && "…" in shown)

        val faces = checkNotNull(shownFileName("x" + "😀".repeat(100)))
        assertTrue(faces.length <= 80)
        faces.forEachIndexed { i, c ->
            if (c.isHighSurrogate()) assertTrue(faces[i + 1].isLowSurrogate())
            if (c.isLowSurrogate()) assertTrue(faces[i - 1].isHighSurrogate())
        }
    }

    @Test
    fun `a large picture is made to fit its edge and area`() {
        assertEquals(PixelSize(3200, 1600), fitWithin(PixelSize(8000, 4000), 3200, 100_000_000))
        val squared = fitWithin(PixelSize(8000, 8000), 3200, 7_000_000)
        assertTrue(squared.pixels <= 7_000_000)
        assertEquals(squared.width, squared.height)
    }

    @Test
    fun `a small picture is never enlarged`() {
        assertEquals(PixelSize(10, 20), fitWithin(PixelSize(10, 20), 3200, 7_000_000))
        assertEquals(PixelSize(10, 20), coverSize(PixelSize(10, 20), 1000, 2000, 7_000_000))
    }

    @Test
    fun `decoding covers the view and no more`() {
        assertEquals(PixelSize(400, 200), coverSize(PixelSize(4000, 2000), 100, 200, 7_000_000))
        assertTrue(coverSize(PixelSize(20_000, 20_000), 20_000, 20_000, 4_000_000).pixels <= 4_000_000)
    }

    @Test
    fun `a very thin picture keeps at least one pixel`() {
        assertEquals(PixelSize(1, 100), fitWithin(PixelSize(2, 100_000), 100, 7_000_000))
    }

    @Test
    fun `copies everything up to the limit`() {
        val bytes = ByteArray(200_000) { it.toByte() }
        val out = ByteArrayOutputStream()

        assertEquals(200_000L, copyAtMost(bytes.inputStream(), out, 200_000))
        assertArrayEquals(bytes, out.toByteArray())
    }

    @Test
    fun `stops past the limit`() {
        assertThrows(TooLargeException::class.java) {
            copyAtMost(ByteArray(200_000).inputStream(), ByteArrayOutputStream(), 199_999)
        }
    }

    @Test
    fun `stops when nobody waits`() {
        var pieces = 0
        val out = ByteArrayOutputStream()
        assertThrows(InterruptedException::class.java) {
            copyAtMost(ByteArray(1_000_000).inputStream(), out, 2_000_000) {
                if (++pieces > 2) throw InterruptedException()
            }
        }
        assertTrue(out.size() < 1_000_000)
    }
}

/** The beginnings of files, long enough to be recognised. */
internal object MediaBytes {
    private fun padded(vararg parts: ByteArray, length: Int = 64): ByteArray {
        val head = parts.fold(ByteArray(0)) { all, part -> all + part }
        return head.copyOf(maxOf(length, head.size))
    }

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    val jpeg = padded(bytes(0xFF, 0xD8, 0xFF, 0xE0))
    val png = padded(bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
    val gif = padded("GIF89a".toByteArray())
    val webm = padded(bytes(0x1A, 0x45, 0xDF, 0xA3))

    fun webp(animated: Boolean) = padded(
        "RIFF".toByteArray(),
        bytes(0, 0, 0, 0),
        "WEBPVP8X".toByteArray(),
        bytes(10, 0, 0, 0),
        bytes(if (animated) 0x02 else 0x10),
    )

    fun iso(brand: String) = padded(bytes(0, 0, 0, 24), "ftyp$brand".toByteArray())
}
