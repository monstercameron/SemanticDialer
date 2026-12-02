/*
 * Changing the phone's contacts: creating, editing, merging and exporting them. The contacts stay in
 * Android's own store; nothing here keeps a copy.
 */
package dev.smartdialer.domain.data

import dev.smartdialer.model.Contact
import dev.smartdialer.model.NumberKind
import dev.smartdialer.model.PersonId

/** One number of a contact being edited. */
data class EditableNumber(
    val number: String,
    val kind: NumberKind = NumberKind.Mobile,
    /** The user's own name for the kind, kept while [kind] is left alone. */
    val customLabel: String? = null,
    /** The stored entries this stands for; the same number saved twice is shown once. None for a new one. */
    val rows: List<Long> = emptyList(),
)

/** One email address and its writable provider rows. */
data class EditableEmail(val address: String, val rows: List<Long> = emptyList())

/** A contact as it is being written. [id] is null for a new one. */
data class ContactDraft(
    val id: PersonId? = null,
    val name: String = "",
    val numbers: List<EditableNumber> = emptyList(),
    val emails: List<EditableEmail> = emptyList(),
    /** Only rows seen when the editor opened may be removed or changed. */
    val originalEmailRows: Set<Long> = emails.flatMap { it.rows }.toSet(),
)

/** Why the contacts were not changed. */
enum class ContactProblem {
    NoPermission,

    /** The contact is not there any more. */
    NotFound,

    /** Everything about the contact belongs to an app or account that allows no changes. */
    ReadOnly,

    /** There is no name, number or email address. */
    Empty,

    /** Android kept the contacts apart. */
    NotMerged,

    Failed,
}

sealed interface ContactChangeResult {
    /** [person] is the contact's id now, which a change may have given a new one; null if unknown. */
    data class Done(val person: PersonId?) : ContactChangeResult

    data class Refused(val problem: ContactProblem) : ContactChangeResult
}

sealed interface VcardExport {
    /** [contacts] were written; [skipped] could not be read. */
    data class Written(val contacts: Int, val skipped: Int) : VcardExport

    /** The file is not complete. */
    data class Failed(val problem: ContactProblem) : VcardExport
}

/** What can be done to the phone's contacts. Every function is main-safe and none throws for a refusal. */
interface ContactManager {
    /** The contact as it can be edited, or null when it cannot be read. */
    suspend fun draft(id: PersonId): ContactDraft?

    /** Saves a new contact, or the changes to an existing one. */
    suspend fun save(draft: ContactDraft): ContactChangeResult

    /** Joins these contacts into one, as the contacts app's "merge" does. It can be undone there. */
    suspend fun merge(people: List<PersonId>): ContactChangeResult

    /** Writes every contact as vCards to the document at [destination], an address the user picked. */
    suspend fun exportVcard(destination: String): VcardExport

    /**
     * Shows [picture], the bytes of an image file, as the contact's picture without discarding
     * other photos. Pass null to remove only the unchanged photo this app wrote. Use [onlyIfOwned]
     * when refreshing an opted-in portrait so an external photo change takes precedence.
     * A new write requires the user's confirmation because other apps can see the result.
     */
    suspend fun setPicture(id: PersonId, picture: ByteArray?, onlyIfOwned: Boolean = false): ContactChangeResult =
        ContactChangeResult.Refused(ContactProblem.Failed)

    /** Applies a journaled photo edit. The same operation can be sent again after interruption. */
    suspend fun writePortraitPicture(intent: ContactPictureIntent): ContactPictureWrite =
        when (val result = setPicture(intent.person, intent.picture, intent.onlyIfOwned)) {
            is ContactChangeResult.Done -> ContactPictureWrite.Applied
            is ContactChangeResult.Refused -> ContactPictureWrite.Refused(result.problem)
        }
}

/**
 * The contacts that look like the same one saved twice: they share a name, ignoring case and extra
 * spaces, or a phone number. Only a suggestion: a family can share a number.
 */
fun likelyDuplicates(contacts: List<Contact>): List<List<Contact>> {
    // Each contact points towards the first of its group.
    val parent = IntArray(contacts.size) { it }
    fun root(index: Int): Int {
        var at = index
        while (parent[at] != at) {
            parent[at] = parent[parent[at]]
            at = parent[at]
        }
        return at
    }
    val seen = HashMap<String, Int>()
    val spaces = Regex("\\s+")
    contacts.forEachIndexed { index, contact ->
        val name = contact.name.trim().lowercase().replace(spaces, " ")
        val keys = contact.numbers.map { "number:${national(it.number)}" }.filter { it != "number:" } +
            listOfNotNull("name:$name".takeIf { name.isNotEmpty() })
        keys.forEach { key ->
            val first = seen.getOrPut(key) { index }
            val mine = root(index)
            val theirs = root(first)
            if (mine != theirs) parent[maxOf(mine, theirs)] = minOf(mine, theirs)
        }
    }
    return contacts.indices.groupBy(::root).values.filter { it.size > 1 }.map { group -> group.map(contacts::get) }
}
