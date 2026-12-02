// Opens other apps to write messages, import contacts or edit additional contact fields.

package dev.smartdialer.feature.everyday

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.Intents.Insert
import androidx.compose.runtime.staticCompositionLocalOf

/** Opens the app that can do what a page asks. */
internal fun interface ExternalApps {
    /** False when nothing on the phone could be opened. */
    fun open(request: ExternalRequest): Boolean
}

/** The intent for [request]. Nothing is saved or sent by this app. */
internal fun intentFor(request: ExternalRequest): Intent = when (request) {
    is ExternalRequest.NewContact -> Intent(Intent.ACTION_INSERT).apply {
        setDataAndType(ContactsContract.Contacts.CONTENT_URI, ContactsContract.Contacts.CONTENT_TYPE)
        request.number?.let { putExtra(Insert.PHONE, it.raw) }
    }

    is ExternalRequest.AddToContact -> Intent(Intent.ACTION_INSERT_OR_EDIT).apply {
        type = ContactsContract.Contacts.CONTENT_ITEM_TYPE
        putExtra(Insert.PHONE, request.number.raw)
    }

    is ExternalRequest.EditContact -> Intent(Intent.ACTION_EDIT).apply {
        // The person's id is the contact's lookup key, which is already written for an address.
        val address = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_LOOKUP_URI, request.person.value)
        setDataAndType(address, ContactsContract.Contacts.CONTENT_ITEM_TYPE)
        // Comes back here after saving instead of staying in the contacts app.
        putExtra("finishActivityOnSaveCompleted", true)
    }

    // Built from parts, so that # in a number is not read as the start of a fragment.
    is ExternalRequest.SendText ->
        Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", request.number.raw, null))

    is ExternalRequest.SendEmail ->
        Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", request.address, null))

    is ExternalRequest.ImportContacts -> Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(Uri.parse(request.document), VCARD_TYPE)
        // The contacts app may read the one file the user picked.
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

/** The type of a file of contacts. */
internal const val VCARD_TYPE = "text/x-vcard"

/** [ExternalApps] on a phone. [context] is the activity's. */
internal class AndroidExternalApps(private val context: Context) : ExternalApps {
    override fun open(request: ExternalRequest): Boolean = try {
        context.startActivity(intentFor(request))
        true
    } catch (missing: ActivityNotFoundException) {
        false
    } catch (refused: SecurityException) {
        false
    }
}

/** Replaced by tests, so that they open no other app. Null means the phone's own apps. */
internal val LocalExternalApps = staticCompositionLocalOf<ExternalApps?> { null }
