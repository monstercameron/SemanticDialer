package dev.smartdialer.domain.data

import dev.smartdialer.model.PersonId
import dev.smartdialer.model.Portrait
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/** A confirmed edit waiting to be applied to both stores. A null picture removes the owned photo. */
class ContactPictureIntent(
    val operation: String,
    val person: PersonId,
    val portrait: Portrait?,
    val picture: ByteArray?,
    val onlyIfOwned: Boolean,
)

/** The device-local encrypted journal. Finishing applies the portrait and erases the intent atomically. */
interface ContactPictureJournal {
    suspend fun pending(): List<PersonId>

    suspend fun read(person: PersonId): ContactPictureIntent?

    suspend fun begin(intent: ContactPictureIntent, expected: Portrait)

    suspend fun finish(intent: ContactPictureIntent)

    suspend fun discard(intent: ContactPictureIntent)
}

sealed interface ContactPictureWrite {
    data object Applied : ContactPictureWrite

    /** An external change superseded the photo this operation would write or replace. */
    data object OwnershipChanged : ContactPictureWrite

    /** The provider definitively refused the write. */
    data class Refused(val problem: ContactProblem) : ContactPictureWrite

    /** The provider may have committed before it stopped responding. */
    data object Uncertain : ContactPictureWrite
}

/** Serializes the editor and startup replay over the same journal. */
class ContactPictureSync(
    private val journal: suspend () -> ContactPictureJournal?,
    private val contacts: ContactManager,
) {
    private val writing = Mutex()

    suspend fun change(
        expected: Portrait,
        portrait: Portrait?,
        picture: ByteArray?,
        onlyIfOwned: Boolean = false,
    ): ContactPictureWrite = writing.withLock {
        val store = checkNotNull(journal())
        if (store.read(expected.person) != null) return@withLock ContactPictureWrite.Uncertain
        val intent = ContactPictureIntent(UUID.randomUUID().toString(), expected.person, portrait, picture, onlyIfOwned)
        store.begin(intent, expected)
        apply(store, intent, recovering = false)
    }

    /** Retries a pending choice before the editor reads it. */
    suspend fun reconcile(person: PersonId): ContactPictureWrite = writing.withLock {
        val store = checkNotNull(journal())
        val intent = store.read(person) ?: return@withLock ContactPictureWrite.Applied
        apply(store, intent, recovering = true)
    }

    suspend fun reconcile() = writing.withLock {
        val store = journal() ?: return@withLock
        for (person in store.pending()) {
            try {
                store.read(person)?.let { apply(store, it, recovering = true) }
            } catch (stopped: CancellationException) {
                throw stopped
            } catch (_: Exception) {
                // Keep the intent for the next try and continue with other contacts.
            }
        }
    }

    /** The gallery may clean up media once no interrupted replacement can still refer to it. */
    suspend fun whenIdle(work: suspend () -> Unit) = writing.withLock {
        if (journal()?.pending()?.isEmpty() == true) work()
    }

    private suspend fun apply(
        store: ContactPictureJournal,
        intent: ContactPictureIntent,
        recovering: Boolean,
    ): ContactPictureWrite {
        val result = contacts.writePortraitPicture(intent)
        when (result) {
            ContactPictureWrite.Applied -> store.finish(intent)

            ContactPictureWrite.OwnershipChanged -> store.discard(intent)

            ContactPictureWrite.Uncertain -> Unit

            is ContactPictureWrite.Refused -> {
                // A permission change can hide a provider commit during recovery.
                if (!recovering || result.problem !in setOf(ContactProblem.NoPermission, ContactProblem.Failed)) {
                    store.discard(intent)
                }
            }
        }
        return result
    }
}
