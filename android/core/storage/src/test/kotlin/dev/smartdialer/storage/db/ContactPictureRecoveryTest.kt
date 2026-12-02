package dev.smartdialer.storage.db

import dev.smartdialer.domain.data.ContactChangeResult
import dev.smartdialer.domain.data.ContactDraft
import dev.smartdialer.domain.data.ContactManager
import dev.smartdialer.domain.data.ContactPictureIntent
import dev.smartdialer.domain.data.ContactPictureJournal
import dev.smartdialer.domain.data.ContactPictureSync
import dev.smartdialer.domain.data.ContactPictureWrite
import dev.smartdialer.domain.data.defaultPortrait
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.PortraitType
import dev.smartdialer.model.PresetArt
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactPictureRecoveryTest {
    private val person = PersonId("portrait-contact")
    private val preset = defaultPortrait(person).copy(type = PortraitType.Preset)
    private val enabled = preset.copy(useAsContactPicture = true)
    private val replacement = enabled.copy(preset = PresetArt.Plum)
    private val original = byteArrayOf(7)
    private val newPhoto = byteArrayOf(9)

    private enum class Boundary {
        BeforeIntent,
        IntentCommitted,
        BeforeProvider,
        ProviderCommitted,
        BeforeLocalCommit,
        LocalCommitted,
    }

    private class ProcessStopped : RuntimeException()

    private class Contacts(var photo: ByteArray?, private val stopAt: Boundary) : ContactManager {
        var stopped = false
        var writes = 0
        private val applied = mutableSetOf<String>()

        override suspend fun writePortraitPicture(intent: ContactPictureIntent): ContactPictureWrite {
            if (!stopped && stopAt == Boundary.BeforeProvider) throw ProcessStopped()
            if (applied.add(intent.operation)) {
                if (intent.onlyIfOwned) check(photo != null)
                photo = intent.picture
                writes++
                if (!stopped && stopAt == Boundary.ProviderCommitted) throw ProcessStopped()
            }
            return ContactPictureWrite.Applied
        }

        override suspend fun draft(id: PersonId): ContactDraft? = null

        override suspend fun save(draft: ContactDraft): ContactChangeResult = error("Unused")

        override suspend fun merge(people: List<PersonId>): ContactChangeResult = error("Unused")

        override suspend fun exportVcard(destination: String): Nothing = error("Unused")
    }

    @Test
    fun enableReplacementDisableAndResetRecoverAtEveryBoundary() = runTest {
        val edits = listOf(preset to enabled, enabled to replacement, enabled to preset, enabled to null)
        for ((before, after) in edits) {
            for (boundary in Boundary.entries) {
                val rig = Rig(this, MemoryEnvironment()).open(MIGRATIONS.dropLast(1))
                rig.reopen()
                rig.repositories.portraits.save(before)
                val intended = newPhoto.takeIf { after?.useAsContactPicture == true }
                val previous = original.takeIf { before.useAsContactPicture }
                val contacts = Contacts(previous, boundary)
                val journal = rig.storage.contactPictureJournal
                val faulted = faultAt(rig, journal, boundary)
                val sync = ContactPictureSync({ faulted }, contacts)

                val error = runCatching {
                    sync.change(before, after, intended, onlyIfOwned = previous != null && intended != null)
                }.exceptionOrNull()
                assertTrue(error is ProcessStopped)
                assertEquals(
                    if (boundary == Boundary.LocalCommitted) after ?: defaultPortrait(person) else before,
                    rig.repositories.portraits.portrait(person).first(),
                )

                rig.reopen()
                val reopened = rig.storage.contactPictureJournal
                val pending = reopened.read(person)
                if (boundary == Boundary.BeforeIntent || boundary == Boundary.LocalCommitted) {
                    assertNull(pending)
                } else {
                    checkNotNull(pending)
                    assertEquals(after, pending.portrait)
                    assertArrayEquals(intended, pending.picture)
                }
                contacts.stopped = true
                val startup = ContactPictureSync({ reopened }, contacts)
                startup.reconcile()
                startup.reconcile()

                val began = boundary != Boundary.BeforeIntent
                val portrait = if (began) after ?: defaultPortrait(person) else before
                assertEquals(portrait, rig.repositories.portraits.portrait(person).first())
                assertArrayEquals(if (began) intended else previous, contacts.photo)
                assertEquals(if (began) 1 else 0, contacts.writes)
                assertTrue(reopened.pending().isEmpty())
                rig.storage.close()
            }
        }
    }

    private fun faultAt(rig: Rig, journal: ContactPictureJournal, boundary: Boundary): ContactPictureJournal =
        object : ContactPictureJournal by journal {
            override suspend fun begin(intent: ContactPictureIntent, expected: Portrait) {
                if (boundary == Boundary.BeforeIntent) throw ProcessStopped()
                journal.begin(intent, expected)
                if (boundary == Boundary.IntentCommitted) throw ProcessStopped()
            }

            override suspend fun finish(intent: ContactPictureIntent) {
                if (boundary == Boundary.BeforeLocalCommit) {
                    // Throw inside the transaction after both changes, before SQLite commits either.
                    rig.beforeCommit = { throw ProcessStopped() }
                }
                try {
                    journal.finish(intent)
                } finally {
                    rig.beforeCommit = {}
                }
                if (boundary == Boundary.LocalCommitted) throw ProcessStopped()
            }
        }
}
