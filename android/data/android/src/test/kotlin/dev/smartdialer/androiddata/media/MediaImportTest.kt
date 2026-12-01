package dev.smartdialer.androiddata.media

import dev.smartdialer.model.FileRef
import dev.smartdialer.model.PortraitType
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.time.Duration

/** Stands in for the platform's decoders. */
private class FakeCodecs : MediaCodecs {
    var size: PixelSize? = PixelSize(400, 300)
    var videoInfo: VideoInfo? = VideoInfo(PixelSize(640, 480), Duration.ofSeconds(8))
    var rewritten: PixelSize? = PixelSize(400, 300)
    var writeFails = false

    override fun imageSize(file: File) = size

    override fun rewritePhoto(source: File, target: File, limits: MediaLimits): PixelSize? {
        if (writeFails) throw IOException("full")
        return rewritten?.also { target.writeText("rewritten") }
    }

    override fun video(file: File) = videoInfo
}

class MediaImportTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val codecs = FakeCodecs()
    private var usable = Long.MAX_VALUE
    private var clock = 1_000_000_000L
    private val directory by lazy { File(temporary.root, "portraits") }
    private val folder by lazy { MediaFolder(directory, "portrait/", now = { clock }) }
    private val limits = MediaLimits(photoBytes = 1000, gifBytes = 500, videoBytes = 2000, spareBytes = 100)
    private val importer by lazy { MediaImporter(folder, codecs, limits) { usable } }

    private fun import(bytes: ByteArray) = importer.import({ bytes.inputStream() })

    private fun imported(bytes: ByteArray) = import(bytes) as ImportResult.Imported

    private fun files() = directory.list().orEmpty().toList()

    private fun assertRefused(reason: ImportFailure, result: ImportResult) {
        assertEquals(ImportResult.Failed(reason), result)
        assertEquals("nothing is left behind", emptyList<String>(), files())
    }

    @Test
    fun `a photo is written again and kept as pending`() {
        val result = imported(MediaBytes.jpeg)

        assertEquals(MediaDetails(PortraitType.Photo, 400, 300), result.details)
        assertTrue(result.file.value.startsWith("portrait/"))
        assertTrue(result.file.value.endsWith(".webp"))
        assertEquals("rewritten", folder.find(result.file)?.readText())
        assertEquals(2, files().size)
        assertTrue(files().any { it.endsWith(".pending") })
    }

    @Test
    fun `a GIF and a video are copied as they are`() {
        val gif = imported(MediaBytes.gif)
        val video = imported(MediaBytes.iso("isom"))

        assertEquals(PortraitType.Gif, gif.details.type)
        assertArrayEquals(MediaBytes.gif, folder.find(gif.file)?.readBytes())
        assertEquals(MediaDetails(PortraitType.Video, 640, 480, Duration.ofSeconds(8)), video.details)
        assertArrayEquals(MediaBytes.iso("isom"), folder.find(video.file)?.readBytes())
    }

    @Test
    fun `each kind has its own size limit`() {
        assertRefused(ImportFailure.TooLarge, import(MediaBytes.jpeg.copyOf(1001)))
        assertRefused(ImportFailure.TooLarge, import(MediaBytes.gif.copyOf(501)))
        assertRefused(ImportFailure.TooLarge, import(MediaBytes.iso("isom").copyOf(2001)))
    }

    @Test
    fun `pictures with too many pixels are refused`() {
        codecs.size = PixelSize(20_000, 20_000)
        assertRefused(ImportFailure.TooLarge, import(MediaBytes.jpeg))
        codecs.size = PixelSize(3000, 3000)
        assertRefused(ImportFailure.TooLarge, import(MediaBytes.gif))
    }

    @Test
    fun `videos that are too large or long are refused`() {
        codecs.videoInfo = VideoInfo(PixelSize(8000, 4000), Duration.ofSeconds(1))
        assertRefused(ImportFailure.TooLarge, import(MediaBytes.iso("isom")))
        codecs.videoInfo = VideoInfo(PixelSize(640, 480), Duration.ofMinutes(11))
        assertRefused(ImportFailure.TooLong, import(MediaBytes.iso("isom")))
    }

    @Test
    fun `what cannot be decoded is refused`() {
        assertRefused(ImportFailure.Unsupported, import("just text".toByteArray()))
        assertRefused(ImportFailure.Unsupported, import(ByteArray(0)))
        codecs.videoInfo = null
        assertRefused(ImportFailure.Unsupported, import(MediaBytes.iso("isom")))
        codecs.rewritten = null
        assertRefused(ImportFailure.Unsupported, import(MediaBytes.jpeg))
        codecs.size = null
        assertRefused(ImportFailure.Unsupported, import(MediaBytes.gif))
    }

    @Test
    fun `a file that cannot be opened or read is unreadable`() {
        assertRefused(ImportFailure.Unreadable, importer.import({ null }))
        assertRefused(ImportFailure.Unreadable, importer.import({ throw SecurityException() }))
        val broken = object : InputStream() {
            override fun read(): Int = throw IOException("gone")
        }
        assertRefused(ImportFailure.Unreadable, importer.import({ broken }))
    }

    @Test
    fun `a nearly full phone is not filled`() {
        usable = 99
        assertRefused(ImportFailure.NoSpace, import(MediaBytes.gif))
        usable = 150
        assertRefused(ImportFailure.NoSpace, import(MediaBytes.gif))
        usable = 100_000
        codecs.writeFails = true
        // The write failed with room to spare, so space is not blamed.
        assertRefused(ImportFailure.Unreadable, import(MediaBytes.jpeg))
    }

    @Test
    fun `a stopped import leaves nothing`() {
        assertThrows(InterruptedException::class.java) {
            importer.import({ MediaBytes.gif.inputStream() }) { throw InterruptedException() }
        }
        assertEquals(emptyList<String>(), files())
    }

    @Test
    fun `details are read from the kept copy and are gone with it`() {
        val video = imported(MediaBytes.iso("isom"))
        assertEquals(video.details, importer.details(video.file))

        folder.delete(video.file)

        assertNull(importer.details(video.file))
        assertEquals(emptyList<String>(), files())
    }

    @Test
    fun `only a video with a sound track can be heard`() {
        val silent = imported(MediaBytes.iso("isom")).file
        assertNull(importer.soundFile(silent))
        assertNull(importer.soundFile(imported(MediaBytes.gif).file))

        codecs.videoInfo = VideoInfo(PixelSize(640, 480), Duration.ofSeconds(8), hasSound = true)
        val heard = imported(MediaBytes.iso("isom"))

        assertEquals(true, heard.details.hasSound)
        assertEquals(folder.find(heard.file), importer.soundFile(heard.file))
        folder.delete(heard.file)
        assertNull(importer.soundFile(heard.file))
    }

    @Test
    fun `references outside the folder are never resolved or deleted`() {
        imported(MediaBytes.gif)
        val secret = temporary.newFile("secret.txt")

        listOf("portrait/../secret.txt", "secret.txt", "portrait/", "other/x.gif").forEach {
            assertNull(folder.find(FileRef(it)))
            folder.delete(FileRef(it))
        }
        assertTrue(secret.exists())
        assertEquals(2, files().size)
    }

    @Test
    fun `another folder's reference means nothing`() {
        val gif = imported(MediaBytes.gif)
        val sample = MediaFolder(directory, "sample:portrait/")

        assertNull(sample.find(gif.file))
    }

    @Test
    fun `sweeping deletes old pending files that nothing uses`() {
        val used = imported(MediaBytes.gif).file
        val unused = imported(MediaBytes.gif).file
        clock += MediaFolder.GRACE_MILLIS
        val fresh = imported(MediaBytes.gif).file

        folder.sweep(setOf(used))

        assertTrue(folder.find(used) != null)
        assertNull(folder.find(unused))
        assertTrue("a copy still being saved stays", folder.find(fresh) != null)
        assertEquals(listOf(fresh.value.removePrefix("portrait/") + ".pending"), files().filter { "pending" in it })
    }

    @Test
    fun `sweeping never deletes a settled file`() {
        val settled = imported(MediaBytes.gif).file
        folder.settle(settled)
        clock += 10 * MediaFolder.GRACE_MILLIS

        folder.sweep(emptySet())

        assertTrue(folder.find(settled) != null)
    }

    @Test
    fun `a replaced file left by a stopped app is swept`() {
        val replaced = imported(MediaBytes.gif).file
        folder.settle(replaced)
        folder.markPending(replaced)
        clock += MediaFolder.GRACE_MILLIS

        folder.sweep(emptySet())

        assertEquals(emptyList<String>(), files())
    }

    @Test
    fun `sweeping removes old unfinished copies`() {
        val part = folder.newPart().apply {
            writeText("half")
            setLastModified(clock)
        }
        folder.sweep(emptySet())
        assertTrue(part.exists())

        clock += MediaFolder.GRACE_MILLIS
        folder.sweep(emptySet())

        assertTrue(!part.exists())
    }

    @Test
    fun `a sample folder starts empty`() {
        val first = imported(MediaBytes.gif).file
        val again = MediaFolder(directory, "portrait/", ephemeral = true)

        assertNull(again.find(first))
        assertEquals(emptyList<String>(), files())
    }
}
