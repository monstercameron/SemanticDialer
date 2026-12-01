package dev.smartdialer.feature.sound

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException

private const val AUTHORITY = "dev.smartdialer.feature.sound.test.audio"
private const val FOLDER = "test-documents"

/** Audio documents served the way another app serves them: a content address, a type and a name. */
class TestAudioProvider : ContentProvider() {
    override fun onCreate() = true

    private fun file(uri: Uri) = File(File(requireNotNull(context).cacheDir, FOLDER), uri.lastPathSegment.orEmpty())

    override fun getType(uri: Uri) = "audio/wav"

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        val cursor = MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME))
        if (file(uri).isFile) cursor.addRow(arrayOf(uri.lastPathSegment))
        return cursor
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val file = file(uri)
        if (mode != "r" || !file.isFile) throw FileNotFoundException(uri.toString())
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        /** Makes the document [name] with [bytes] and returns its address. */
        fun publish(cache: File, name: String, bytes: ByteArray): Uri {
            val folder = File(cache, FOLDER).apply { mkdirs() }
            File(folder, name).writeBytes(bytes)
            return Uri.parse("content://$AUTHORITY/$name")
        }
    }
}
