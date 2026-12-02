package dev.smartdialer.androiddata

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Photo
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.RawContacts
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import dev.smartdialer.domain.data.ContactPictureIntent
import dev.smartdialer.domain.data.ContactPictureWrite
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.model.PersonId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.util.UUID

/** Uses only a temporary contact created by this test. */
@RunWith(AndroidJUnit4::class)
class ContactPictureDeviceTest {
    @get:Rule
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.WRITE_CONTACTS,
    )

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val resolver = context.contentResolver

    @Test
    fun removingThePortraitRevealsTheOriginalPhoto() = runBlocking(Dispatchers.IO) {
        val raw = checkNotNull(
            resolver.insert(
                RawContacts.CONTENT_URI,
                ContentValues().apply {
                    putNull(RawContacts.ACCOUNT_NAME)
                    putNull(RawContacts.ACCOUNT_TYPE)
                },
            ),
        )
        try {
            val rawId = ContentUris.parseId(raw)
            add(rawId, StructuredName.CONTENT_ITEM_TYPE) {
                put(StructuredName.DISPLAY_NAME, "Portrait test ${UUID.randomUUID()}")
            }
            val original = add(rawId, Photo.CONTENT_ITEM_TYPE) {
                put(Photo.PHOTO, photo(Color.GREEN))
                put(Data.IS_PRIMARY, 1)
                put(Data.IS_SUPER_PRIMARY, 1)
            }
            val lookup = checkNotNull(RawContacts.getContactLookupUri(resolver, raw))
            val id = personId(lookup)
            val originalId = ContentUris.parseId(original)
            assertEquals(originalId, selectedPhoto(lookup))

            val owners = mutableMapOf<Long, String>()
            val dispatchers = AppDispatchers(Dispatchers.Main, Dispatchers.IO, Dispatchers.Default)
            AndroidData(context, dispatchers, pictureOwner = { row, create ->
                if (create) owners.getOrPut(row) { UUID.randomUUID().toString() } else owners[row]
            }).use { phone ->
                val manager = phone.contacts.manager
                val enable = ContactPictureIntent(UUID.randomUUID().toString(), id, null, photo(Color.RED), false)
                assertEquals(ContactPictureWrite.Applied, manager.writePortraitPicture(enable))
                val enabledPhoto = selectedPhoto(lookup)
                assertNotEquals(originalId, enabledPhoto)
                assertEquals(ContactPictureWrite.Applied, manager.writePortraitPicture(enable))
                assertEquals(enabledPhoto, selectedPhoto(lookup))

                val replace = ContactPictureIntent(UUID.randomUUID().toString(), id, null, photo(Color.BLUE), true)
                assertEquals(ContactPictureWrite.Applied, manager.writePortraitPicture(replace))
                val replacedPhoto = selectedPhoto(lookup)
                assertNotEquals(enabledPhoto, replacedPhoto)
                assertEquals(ContactPictureWrite.Applied, manager.writePortraitPicture(replace))
                assertEquals(replacedPhoto, selectedPhoto(lookup))

                val remove = ContactPictureIntent(UUID.randomUUID().toString(), id, null, null, false)
                assertEquals(ContactPictureWrite.Applied, manager.writePortraitPicture(remove))
                assertEquals(ContactPictureWrite.Applied, manager.writePortraitPicture(remove))
                assertEquals(originalId, selectedPhoto(lookup))
            }
        } finally {
            resolver.delete(raw, null, null)
        }
        Unit
    }

    private fun personId(lookup: Uri): PersonId =
        checkNotNull(resolver.query(lookup, arrayOf(Contacts.LOOKUP_KEY), null, null, null)).use { rows ->
            check(rows.moveToFirst())
            PersonId(rows.getString(0))
        }

    private fun selectedPhoto(lookup: Uri): Long =
        checkNotNull(resolver.query(lookup, arrayOf(Contacts.PHOTO_ID), null, null, null)).use { rows ->
            check(rows.moveToFirst() && !rows.isNull(0))
            rows.getLong(0)
        }

    private fun add(raw: Long, kind: String, values: ContentValues.() -> Unit) = checkNotNull(
        resolver.insert(
            Data.CONTENT_URI,
            ContentValues().apply {
                put(Data.RAW_CONTACT_ID, raw)
                put(Data.MIMETYPE, kind)
                values()
            },
        ),
    )

    private fun photo(color: Int): ByteArray {
        val picture = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        return try {
            picture.eraseColor(color)
            ByteArrayOutputStream().also { check(picture.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
                .toByteArray()
        } finally {
            picture.recycle()
        }
    }
}
