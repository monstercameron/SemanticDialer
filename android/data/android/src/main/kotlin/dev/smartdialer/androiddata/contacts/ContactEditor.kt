// Opens the contacts app, for the fields this app does not edit itself (see AndroidContactManager).

package dev.smartdialer.androiddata.contacts

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.Intents.Insert
import dev.smartdialer.androiddata.DataResult
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import kotlinx.coroutines.withContext

/** What became of a request to open the contacts app. */
enum class HandOff {
    Opened,

    /** There is no app that can do it. */
    NoContactsApp,

    /** There is no contact with that id. */
    NotAContact,

    /** Android did not allow it. */
    Refused,
}

/** What the contacts app is asked to work on. */
internal sealed interface EditorTarget {
    /** The list of contacts, to add to it. */
    data object NewContact : EditorTarget

    /** Whichever contact the user then picks, or a new one. */
    data object PickedContact : EditorTarget

    /** One contact. [rowId] is null when the contacts cannot be read. */
    data class Existing(val lookupKey: String, val rowId: Long?) : EditorTarget
}

internal data class EditorRequest(
    val action: String,
    val target: EditorTarget,
    /** Text to fill in, by Android's names for the fields. */
    val filled: Map<String, String> = emptyMap(),
)

internal fun newContactRequest(number: PhoneNumber?, name: String?) =
    EditorRequest(Intent.ACTION_INSERT, EditorTarget.NewContact, filled(number, name))

internal fun addNumberRequest(number: PhoneNumber) =
    EditorRequest(Intent.ACTION_INSERT_OR_EDIT, EditorTarget.PickedContact, filled(number, null))

internal fun editRequest(lookupKey: String, rowId: Long?) =
    EditorRequest(Intent.ACTION_EDIT, EditorTarget.Existing(lookupKey, rowId))

private fun filled(number: PhoneNumber?, name: String?) = buildMap {
    number?.raw?.takeIf { it.isNotBlank() }?.let { put(Insert.PHONE, it) }
    name?.takeIf { it.isNotBlank() }?.let { put(Insert.NAME, it) }
}

/**
 * Opens the phone's contacts app. Nothing is saved by this app, and what the user saves there
 * shows up through the repository by itself.
 */
class ContactEditor internal constructor(
    private val context: Context,
    private val contacts: AndroidContactRepository,
    private val dispatchers: AppDispatchers,
) {
    /** A new contact, with what is already known filled in. */
    suspend fun create(number: PhoneNumber? = null, name: String? = null): HandOff =
        open(newContactRequest(number, name))

    /** [number] added to a contact the user picks, or to a new one. */
    suspend fun addToContact(number: PhoneNumber): HandOff = open(addNumberRequest(number))

    /** The editor for one contact. It opens even when this app may not read the contacts. */
    suspend fun edit(person: PersonId): HandOff {
        if (!mayBeLookupKey(person)) return HandOff.NotAContact
        return when (val found = contacts.row(person)) {
            is DataResult.Ready -> {
                val row = found.value ?: return HandOff.NotAContact
                open(editRequest(row.lookupKey, row.rowId))
            }

            is DataResult.Unavailable -> open(editRequest(person.value, null))
        }
    }

    private suspend fun open(request: EditorRequest): HandOff = withContext(dispatchers.main) {
        try {
            context.startActivity(intent(request))
            HandOff.Opened
        } catch (missing: ActivityNotFoundException) {
            HandOff.NoContactsApp
        } catch (refused: SecurityException) {
            HandOff.Refused
        }
    }

    private fun intent(request: EditorRequest): Intent {
        val intent = Intent(request.action)
        when (val target = request.target) {
            EditorTarget.NewContact -> intent.setDataAndType(
                ContactsContract.Contacts.CONTENT_URI,
                ContactsContract.Contacts.CONTENT_TYPE,
            )

            EditorTarget.PickedContact -> intent.type = ContactsContract.Contacts.CONTENT_ITEM_TYPE

            is EditorTarget.Existing -> {
                val address: Uri = target.rowId
                    ?.let { ContactsContract.Contacts.getLookupUri(it, target.lookupKey) }
                    ?: Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_LOOKUP_URI, target.lookupKey)
                intent.setDataAndType(address, ContactsContract.Contacts.CONTENT_ITEM_TYPE)
                // Comes back here after saving instead of staying in the contacts app.
                intent.putExtra("finishActivityOnSaveCompleted", true)
            }
        }
        request.filled.forEach { (field, text) -> intent.putExtra(field, text) }
        return intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
