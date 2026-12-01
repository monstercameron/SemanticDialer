// The app's own copies of the sound files the user picked.

package dev.smartdialer.feature.sound.device

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

/** The largest file that is copied. A ringtone is far smaller; a whole album is not one. */
internal const val LARGEST_SOUND_BYTES = 50L * 1024 * 1024

private const val AUDIO = ".audio"
private const val NAME = ".name"
private const val PART = ".part"

/** A part this old was left behind by a copy that never ended. */
private const val ABANDONED_MILLIS = 60 * 60 * 1000L

/** How much of a file's digest names its copy. */
private const val ID_BYTES = 16

/**
 * Copies of picked sounds in [folder], which holds nothing else. A copy is named after its content,
 * so picking a file again gives the same address, and the name the user knows it by is kept beside
 * it. It blocks, so call it off the main thread.
 */
internal class PickedSounds(private val folder: File, private val largest: Long = LARGEST_SOUND_BYTES) {
    /** The copies there are. */
    fun list(): List<DeviceTone> = copies().map { tone(it) }

    /**
     * Copies what [open] gives, to be called [name]. Null when it cannot be read or kept, is empty or
     * is too large; nothing is left behind then.
     */
    // A file that another app hands over can fail in many ways, and each only means "not added".
    @Suppress("TooGenericExceptionCaught")
    fun add(name: String, open: () -> InputStream?): DeviceTone? {
        var part: File? = null
        return try {
            folder.mkdirs()
            removeAbandoned()
            val copy = File.createTempFile("copy", PART, folder).also { part = it }
            val id = open()?.use { copyOf(it, copy) } ?: return null
            val target = File(folder, id + AUDIO)
            nameOf(target).writeText(name)
            if (target.isFile || copy.renameTo(target)) {
                tone(target)
            } else {
                nameOf(target).delete()
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            part?.delete()
        }
    }

    /**
     * Removes the copy at [uri]. True when there is no such copy any more. Only an address that [list]
     * or [add] gave names a copy, so nothing outside the folder can be removed.
     */
    fun remove(uri: String): Boolean {
        val copy = copies().firstOrNull { address(it) == uri } ?: return true
        if (!copy.delete() && copy.exists()) return false
        nameOf(copy).delete()
        return true
    }

    private fun copies(): List<File> = folder.listFiles().orEmpty().filter { it.isFile && it.name.endsWith(AUDIO) }

    private fun nameOf(copy: File) = File(folder, copy.name.removeSuffix(AUDIO) + NAME)

    private fun address(copy: File) = copy.toURI().toString()

    private fun tone(copy: File): DeviceTone {
        val saved = nameOf(copy).takeIf { it.isFile }?.readText()
        val name = if (saved.isNullOrBlank()) copy.name.removeSuffix(AUDIO) else saved
        return DeviceTone(address(copy), name, ToneOrigin.File)
    }

    /** Writes [source] into [target] and returns the id of its content. */
    private fun copyOf(source: InputStream, target: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        target.outputStream().use { out ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = source.read(buffer)
                if (read < 0) break
                total += read
                if (total > largest) throw IOException("The file is too large.")
                out.write(buffer, 0, read)
                digest.update(buffer, 0, read)
            }
            // On the disk before it gets the name that makes it a copy.
            out.fd.sync()
        }
        if (total == 0L) throw IOException("The file is empty.")
        return digest.digest().take(ID_BYTES).joinToString("") { "%02x".format(it) }
    }

    private fun removeAbandoned() {
        val before = System.currentTimeMillis() - ABANDONED_MILLIS
        folder.listFiles().orEmpty()
            .filter { it.name.endsWith(PART) && it.lastModified() < before }
            .forEach { it.delete() }
    }
}
