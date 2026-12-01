package dev.smartdialer.feature.sound

import dev.smartdialer.feature.sound.device.PickedSounds
import dev.smartdialer.feature.sound.device.ToneOrigin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URI

private val song = ByteArray(20_000) { (it % 251).toByte() }

class PickedSoundsTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val folder by lazy { File(temp.root, "picked") }
    private val sounds by lazy { PickedSounds(folder, largest = 30_000) }

    private fun files() = folder.list().orEmpty().sorted()

    @Test
    fun aCopyOutlivesItsSource() {
        val source = temp.newFile("My song.mp3").apply { writeBytes(song) }

        val tone = checkNotNull(sounds.add("My song") { source.inputStream() })
        source.delete()

        assertEquals("My song", tone.name)
        assertEquals(ToneOrigin.File, tone.origin)
        assertTrue(tone.uri.startsWith("file:"))
        assertArrayEquals(song, File(URI(tone.uri)).readBytes())
        assertEquals(listOf(tone), PickedSounds(folder).list())
    }

    @Test
    fun nothingIsListedBeforeTheFirstCopy() {
        assertEquals(emptyList<Any>(), sounds.list())
    }

    @Test
    fun pickingTheSameSoundAgainKeepsOneCopyWithItsNewName() {
        val first = checkNotNull(sounds.add("Old") { song.inputStream() })
        val again = checkNotNull(sounds.add("New ♪ / name") { song.inputStream() })

        assertEquals(first.uri, again.uri)
        assertEquals(listOf(again), sounds.list())
        assertEquals("New ♪ / name", again.name)
        assertEquals(2, files().size)
    }

    @Test
    fun differentSoundsWithOneNameAreBothKept() {
        val first = checkNotNull(sounds.add("Song") { song.inputStream() })
        val second = checkNotNull(sounds.add("Song") { byteArrayOf(1, 2, 3).inputStream() })

        assertNotEquals(first.uri, second.uri)
        assertEquals(2, sounds.list().size)
    }

    @Test
    fun aSoundWithoutANameIsStillNamed() {
        assertTrue(checkNotNull(sounds.add("") { song.inputStream() }).name.isNotBlank())
    }

    @Test
    fun aFileThatCannotBeCopiedLeavesNothing() {
        val failing = object : InputStream() {
            private var left = 100

            override fun read(): Int = if (left-- > 0) 1 else throw IOException("Gone")
        }

        assertNull(sounds.add("Gone") { failing })
        assertNull(sounds.add("Closed") { null })
        assertNull(sounds.add("Refused") { throw SecurityException() })
        assertNull(sounds.add("Empty") { ByteArray(0).inputStream() })
        assertNull(sounds.add("Huge") { ByteArray(30_001).inputStream() })
        assertEquals(emptyList<String>(), files())
    }

    @Test
    fun theLargestAllowedFileIsKept() {
        assertEquals("Long", sounds.add("Long") { ByteArray(30_000).inputStream() }?.name)
    }

    @Test
    fun anAbandonedPartIsClearedAway() {
        folder.mkdirs()
        val old = File(folder, "copy1.part").apply { writeText("half") }
        old.setLastModified(1_000)
        val fresh = File(folder, "copy2.part").apply { writeText("being written") }

        sounds.add("Song") { song.inputStream() }

        assertEquals(false, old.exists())
        assertEquals(true, fresh.exists())
        assertEquals(1, sounds.list().size)
    }

    @Test
    fun removingDeletesThatCopyAndItsName() {
        val first = checkNotNull(sounds.add("One") { song.inputStream() })
        val second = checkNotNull(sounds.add("Two") { byteArrayOf(1).inputStream() })

        assertTrue(sounds.remove(first.uri))

        assertEquals(listOf(second), sounds.list())
        assertEquals(false, File(URI(first.uri)).exists())
        assertEquals(2, files().size)
        assertTrue(sounds.remove(first.uri))
    }

    @Test
    fun onlyACopyCanBeRemoved() {
        val outside = temp.newFile("outside.audio").apply { writeBytes(song) }
        val tone = checkNotNull(sounds.add("Song") { song.inputStream() })
        val sneaky = tone.uri.substringBeforeLast('/') + "/../outside.audio"

        sounds.remove(outside.toURI().toString())
        sounds.remove(sneaky)

        assertEquals(true, outside.exists())
        assertEquals(listOf(tone), sounds.list())
    }
}
