// Reading the favorites and the call log. The widgets read for themselves, so that they work in a
// process Android has only just started for them.

package dev.smartdialer.platform.widget

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.provider.CallLog.Calls
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.PhoneLookup
import android.util.Log
import java.io.IOException
import kotlin.math.max
import kotlin.math.min

/** The most phone numbers read for the favorites, several for each of them. */
private const val MOST_NUMBERS = 200

/** The most call log rows read; calls in a row share a line. */
private const val MOST_CALLS = 100

/** The side of a contact's picture, in pixels. */
private const val PICTURE_SIZE = 96

/**
 * Every list function gives null when the phone gives no answer, and may throw. Not for the main
 * thread, except [numberOf], which reads one row.
 */
internal class WidgetData(private val context: Context) : EntryNumbers {
    fun mayReadContacts(): Boolean = granted(Manifest.permission.READ_CONTACTS)

    fun mayReadCalls(): Boolean = granted(Manifest.permission.READ_CALL_LOG)

    private fun granted(permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    fun favoriteNumbers(): List<FavoriteNumber>? = context.contentResolver.query(
        Phone.CONTENT_URI,
        arrayOf(
            Phone._ID,
            Phone.CONTACT_ID,
            Phone.DISPLAY_NAME_PRIMARY,
            Phone.NUMBER,
            Phone.IS_SUPER_PRIMARY,
            Phone.IS_PRIMARY,
            Phone.PHOTO_THUMBNAIL_URI,
        ),
        "${Phone.STARRED} = 1",
        null,
        "${Phone.SORT_KEY_PRIMARY}, ${Phone.CONTACT_ID}, ${Phone._ID}",
    )?.use { rows ->
        rows.take(MOST_NUMBERS) {
            FavoriteNumber(
                row = getLong(0),
                contact = getLong(1),
                name = getString(2),
                number = getString(3).orEmpty(),
                superPrimary = getInt(4) != 0,
                primary = getInt(5) != 0,
                photo = getString(6),
            )
        }
    }

    fun recentCalls(): List<LoggedCall>? = context.contentResolver.query(
        Calls.CONTENT_URI.buildUpon()
            .appendQueryParameter(Calls.LIMIT_PARAM_KEY, MOST_CALLS.toString())
            .build(),
        arrayOf(Calls._ID, Calls.NUMBER, Calls.NUMBER_PRESENTATION, Calls.TYPE, Calls.DATE),
        "${Calls.TYPE} != ?",
        arrayOf(Calls.VOICEMAIL_TYPE.toString()),
        "${Calls.DATE} DESC",
    )?.use { rows ->
        rows.take(MOST_CALLS) {
            LoggedCall(getLong(0), shownNumber(getString(1), getInt(2)), recentKind(getInt(3)), getLong(4))
        }
    }

    /** The contact's name for [number], or null without one or without leave to look. */
    fun nameOf(number: String): String? {
        if (!mayReadContacts()) return null
        return try {
            context.contentResolver.query(
                Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number)),
                arrayOf(PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { rows -> if (rows.moveToFirst()) rows.getString(0)?.takeIf { it.isNotBlank() } else null }
        } catch (failed: RuntimeException) {
            Log.w(TAG, "A name could not be read: ${failed.javaClass.simpleName}")
            null
        }
    }

    override fun numberOf(source: EntrySource, row: Long): String? = when (source) {
        // Only someone who is still a favorite.
        EntrySource.Favorite -> if (!mayReadContacts()) {
            null
        } else {
            context.contentResolver.query(
                Phone.CONTENT_URI,
                arrayOf(Phone.NUMBER),
                "${Phone._ID} = ? AND ${Phone.STARRED} = 1",
                arrayOf(row.toString()),
                null,
            )?.use { rows -> if (rows.moveToFirst()) rows.getString(0) else null }
        }

        EntrySource.Recent -> if (!mayReadCalls()) {
            null
        } else {
            context.contentResolver.query(
                Calls.CONTENT_URI,
                arrayOf(Calls.NUMBER, Calls.NUMBER_PRESENTATION),
                "${Calls._ID} = ?",
                arrayOf(row.toString()),
                null,
            )?.use { rows -> if (rows.moveToFirst()) shownNumber(rows.getString(0), rows.getInt(1)) else null }
        }
    }

    /** A contact's picture cut round, or null when there is none to be had. */
    fun picture(address: String): Bitmap? = try {
        context.contentResolver.openInputStream(Uri.parse(address))?.use(BitmapFactory::decodeStream)?.let(::round)
    } catch (failed: IOException) {
        null
    } catch (failed: RuntimeException) {
        null
    }

    private fun round(picture: Bitmap): Bitmap {
        val size = PICTURE_SIZE
        val scale = size.toFloat() / max(1, min(picture.width, picture.height))
        val shader = BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        shader.setLocalMatrix(
            Matrix().apply {
                setScale(scale, scale)
                postTranslate((size - picture.width * scale) / 2, (size - picture.height * scale) / 2)
            },
        )
        val result = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader }
        Canvas(result).drawCircle(size / 2f, size / 2f, size / 2f, paint)
        return result
    }

    private fun <T> Cursor.take(most: Int, read: Cursor.() -> T): List<T> = buildList {
        while (size < most && moveToNext()) add(read())
    }
}

/** The number to show and call, or null when it is withheld, unknown or not given. */
internal fun shownNumber(number: String?, presentation: Int): String? =
    // Old logs wrote these in place of a withheld number.
    number?.takeIf {
        presentation == Calls.PRESENTATION_ALLOWED && it.isNotBlank() && it !in setOf("-1", "-2", "-3")
    }

internal fun recentKind(type: Int): RecentKind = when (type) {
    Calls.OUTGOING_TYPE -> RecentKind.Outgoing
    Calls.MISSED_TYPE -> RecentKind.Missed
    Calls.REJECTED_TYPE -> RecentKind.Rejected
    Calls.BLOCKED_TYPE -> RecentKind.Blocked
    else -> RecentKind.Incoming
}
