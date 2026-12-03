// Exports voicemail or call-recording audio to Android's shared Downloads/SmartDialer folder
// via MediaStore.Downloads (requires no storage permission on Android 10+).

package dev.smartdialer.feature.records.common

import android.content.ContentValues
import android.content.Context
import android.media.MediaDataSource
import android.os.Environment
import android.provider.MediaStore
import dev.smartdialer.feature.records.SealedAudio
import dev.smartdialer.feature.records.player.AppAudioFiles
import dev.smartdialer.model.FileRef
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private const val DOWNLOAD_SUBDIR = "SmartDialer"
private const val BUFFER_BYTES = 16 * 1024
private const val MAX_NAME_CHARS = 48

private val FILE_TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")

internal data class AudioFormat(val extension: String, val mimeType: String)

internal fun sanitizeDownloadName(raw: String): String {
    val cleaned = raw
        .trim()
        .replace(Regex("[^A-Za-z0-9._-]+"), "_")
        .trim('_', '.', '-')
        .take(MAX_NAME_CHARS)
    return cleaned.ifEmpty { "audio" }
}

/** Detects container format from magic header bytes so voicemails (AMR/OGG/MP3/M4A) and WAVs get the right extension. */
internal fun detectAudioFormat(header: ByteArray, length: Int, fallbackExtension: String = "wav"): AudioFormat {
    if (length >= 12 &&
        header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte() &&
        header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte() &&
        header[8] == 'W'.code.toByte() && header[9] == 'A'.code.toByte() &&
        header[10] == 'V'.code.toByte() && header[11] == 'E'.code.toByte()
    ) {
        return AudioFormat("wav", "audio/wav")
    }
    if (length >= 5 &&
        header[0] == '#'.code.toByte() && header[1] == '!'.code.toByte() &&
        header[2] == 'A'.code.toByte() && header[3] == 'M'.code.toByte() &&
        header[4] == 'R'.code.toByte()
    ) {
        return AudioFormat("amr", "audio/amr")
    }
    if (length >= 4 &&
        header[0] == 'O'.code.toByte() && header[1] == 'g'.code.toByte() &&
        header[2] == 'g'.code.toByte() && header[3] == 'S'.code.toByte()
    ) {
        return AudioFormat("ogg", "audio/ogg")
    }
    if (length >= 8 &&
        header[4] == 'f'.code.toByte() && header[5] == 't'.code.toByte() &&
        header[6] == 'y'.code.toByte() && header[7] == 'p'.code.toByte()
    ) {
        return AudioFormat("m4a", "audio/mp4")
    }
    if (length >= 3 &&
        header[0] == 'I'.code.toByte() && header[1] == 'D'.code.toByte() && header[2] == '3'.code.toByte()
    ) {
        return AudioFormat("mp3", "audio/mpeg")
    }
    if (length >= 2 && (header[0].toInt() and 0xFF) == 0xFF && (header[1].toInt() and 0xE0) == 0xE0) {
        return AudioFormat("mp3", "audio/mpeg")
    }
    if (length >= 4 &&
        header[0] == 'f'.code.toByte() && header[1] == 'L'.code.toByte() &&
        header[2] == 'a'.code.toByte() && header[3] == 'C'.code.toByte()
    ) {
        return AudioFormat("flac", "audio/flac")
    }
    return when (fallbackExtension.lowercase()) {
        "amr" -> AudioFormat("amr", "audio/amr")
        "ogg" -> AudioFormat("ogg", "audio/ogg")
        "mp3" -> AudioFormat("mp3", "audio/mpeg")
        "m4a" -> AudioFormat("m4a", "audio/mp4")
        else -> AudioFormat("wav", "audio/wav")
    }
}

/**
 * Copies [audio] (encrypted call recording, carrier voicemail, or app-stored message) into
 * `Downloads/SmartDialer/` and returns the saved display name, or null on failure.
 */
internal suspend fun saveAudioToDownloads(
    context: Context,
    audio: FileRef,
    sealed: SealedAudio?,
    baseName: String,
    timestamp: Instant,
    zone: ZoneId = ZoneId.systemDefault(),
): String? = withContext(Dispatchers.IO) {
    val app = context.applicationContext
    val file = sealed?.find(audio) ?: AppAudioFiles(app.filesDir).find(audio) ?: return@withContext null
    val source = sealed?.open(file)
    try {
        val header = ByteArray(16)
        val headerLen = if (source != null) {
            source.readAt(0L, header, 0, header.size).coerceAtLeast(0)
        } else {
            FileInputStream(file).use { it.read(header).coerceAtLeast(0) }
        }
        val fallbackExt = file.extension.ifBlank { "wav" }
        val format = detectAudioFormat(header, headerLen, fallbackExt)
        val stamp = FILE_TIME_FORMAT.format(timestamp.atZone(zone))
        val displayName = "${sanitizeDownloadName(baseName)}_$stamp.${format.extension}"

        val resolver = app.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, displayName)
            put(MediaStore.Downloads.MIME_TYPE, format.mimeType)
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$DOWNLOAD_SUBDIR")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return@withContext null
        try {
            resolver.openOutputStream(uri)?.use { out ->
                if (source != null) {
                    copyFromDataSource(source, out)
                } else {
                    copyFromFile(file, out)
                }
                out.flush()
            } ?: throw IOException("Could not open download output stream.")
            val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
            displayName
        } catch (failed: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            null
        }
    } catch (_: Exception) {
        null
    } finally {
        runCatching { source?.close() }
    }
}

private fun copyFromDataSource(source: MediaDataSource, out: OutputStream) {
    val buf = ByteArray(BUFFER_BYTES)
    var position = 0L
    while (true) {
        val read = source.readAt(position, buf, 0, buf.size)
        if (read <= 0) break
        out.write(buf, 0, read)
        position += read
    }
}

private fun copyFromFile(file: File, out: OutputStream) {
    FileInputStream(file).use { input ->
        val buf = ByteArray(BUFFER_BYTES)
        while (true) {
            val read = input.read(buf)
            if (read <= 0) break
            out.write(buf, 0, read)
        }
    }
}
