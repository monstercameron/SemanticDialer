package dev.smartdialer

import android.Manifest
import android.content.ContentUris
import android.content.Intent
import android.net.Uri
import android.provider.CallLog.Calls
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.PhoneLookup
import android.provider.ContactsContract.RawContacts
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import dev.smartdialer.androiddata.AndroidData
import dev.smartdialer.domain.data.ContactChangeResult
import dev.smartdialer.domain.data.ContactDraft
import dev.smartdialer.domain.data.ContactProblem
import dev.smartdialer.domain.data.EditableEmail
import dev.smartdialer.domain.data.EditableNumber
import dev.smartdialer.domain.data.VcardExport
import dev.smartdialer.domain.data.followMerge
import dev.smartdialer.domain.export.HistoryCall
import dev.smartdialer.domain.export.HistoryKind
import dev.smartdialer.domain.export.HistoryPresentation
import dev.smartdialer.domain.export.HistoryRestore
import dev.smartdialer.model.Contact
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.settings.phoneStores
import dev.smartdialer.testing.AppInstance
import dev.smartdialer.testing.DeviceDocuments
import dev.smartdialer.testing.MemoryDocumentsProvider
import dev.smartdialer.ui.nav.Page
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Duration
import java.time.Instant
import java.util.UUID

/**
 * C-016. Contacts edits and aggregation go through ContactsProvider, and call history restore
 * goes through CallLogProvider. A stale edit and a write-refusing document exercise refusal
 * without revoking permissions from the instrumented process. vCard import is delegated to
 * Android's Contacts app. Run that case on an empty local-only AOSP Contacts profile with
 * `-e localVcard true` so the imported fixture cannot be synced into a real address book.
 */
@RunWith(AndroidJUnit4::class)
class ProviderWriteDeviceTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context = PhoneDevice.context
    private val graph = PhoneDevice.graph
    private val resolver = context.contentResolver
    private val names = mutableSetOf<String>()
    private val token = UUID.randomUUID().toString()
    private val docs = DeviceDocuments()
    private var history: HistoryCall? = null
    private var screen: ActivityScenario<MainActivity>? = null
    private var contactsOpened = false
    private var adopted = false

    @After
    fun cleanUp() {
        try {
            if (contactsOpened) {
                val device = UiDevice.getInstance(PhoneDevice.instrumentation)
                if (device.currentPackageName == "com.android.contacts") device.pressBack()
            }
            screen?.close()
            names.forEach { name -> rawIds(name).forEach(::deleteRaw) }
            history?.let { call ->
                callRows(call).forEach { id ->
                    resolver.delete(Calls.CONTENT_URI, "${Calls._ID} = ?", arrayOf(id.toString()))
                }
            }
        } finally {
            try {
                docs.close()
            } finally {
                if (adopted) PhoneDevice.instrumentation.uiAutomation.dropShellPermissionIdentity()
            }
        }
    }

    @Test
    fun editingAndAggregatingContactsPreservesBothNumbersAndTheAppChoices() = runBlocking {
        requireContacts()
        AndroidData(context, graph.dispatchers).use { phone ->
            val manager = phone.contacts.manager
            val firstName = name("Contact")
            val editedName = name("Edited")
            val secondName = name("Other")
            val original = person(manager.save(ContactDraft(name = firstName, numbers = listOf(EditableNumber(FIRST)))))
            val oldRaw = rawIds(firstName).single()
            val draft = checkNotNull(manager.draft(original))
            assertEquals(FIRST, draft.numbers.single().number)
            val updatedNumber = draft.numbers.single().copy(number = EDITED)
            val edited = person(manager.save(draft.copy(name = editedName, numbers = listOf(updatedNumber))))
            assertEquals(oldRaw, rawIds(editedName).single())
            assertNull(phone.contacts.lookup(PhoneNumber(FIRST)))
            assertEquals(editedName, phone.contacts.lookup(PhoneNumber(EDITED))?.name)
            val other = person(manager.save(ContactDraft(name = secondName, numbers = listOf(EditableNumber(SECOND)))))
            val otherRaw = rawIds(secondName).single()
            assertNotEquals(aggregateOf(oldRaw), aggregateOf(otherRaw))

            val app = AppInstance.open(context, "contact-merge-$token")
            try {
                val repositories = app.repositories(phone)
                repositories.personPrefs.update(edited) { it.copy(note = "kept from the edited contact") }
                repositories.personPrefs.update(other) { it.copy(note = "kept from the second contact") }
                val merged = person(manager.merge(listOf(edited, other)))
                repositories.followMerge(listOf(edited, other), merged)

                assertEquals(aggregateOf(oldRaw), aggregateOf(otherRaw))
                assertEquals(
                    setOf(EDITED, SECOND),
                    checkNotNull(manager.draft(merged)).numbers.map { it.number }.toSet(),
                )
                assertEquals(
                    "kept from the edited contact\nkept from the second contact",
                    repositories.personPrefs.prefs(merged).first().note,
                )
            } finally {
                app.close()
            }
        }
    }

    @Test
    fun aDeletedContactCannotBeEditedAndAnUnwritableVcardIsReported() = runBlocking {
        requireContacts()
        allowDocuments()
        AndroidData(context, graph.dispatchers).use { phone ->
            val manager = phone.contacts.manager
            val savedName = name("Removed")
            val id = person(manager.save(ContactDraft(name = savedName, numbers = listOf(EditableNumber(FIRST)))))
            val saved = checkNotNull(manager.draft(id))
            deleteRaw(rawIds(savedName).single())
            val changed = name("Should not return")
            assertEquals(ContactChangeResult.Refused(ContactProblem.NotFound), manager.save(saved.copy(name = changed)))
            assertTrue(rawIds(changed).isEmpty())

            val destination = docs.create("${MemoryDocumentsProvider.UNWRITABLE}$token.vcf")
            assertTrue(manager.exportVcard(destination.toString()) is VcardExport.Failed)
            assertEquals(0, docs.read(destination).size)
        }
    }

    @Test
    fun exportedVcardCanBeImportedBackThroughTheContactsApp() {
        requireContacts()
        assumeTrue(
            "Use -e localVcard true on an empty local-only AOSP Contacts profile.",
            PhoneDevice.asked("localVcard"),
        )
        val handler = PhoneDevice.shell(
            "cmd package resolve-activity --brief -a android.intent.action.VIEW " +
                "-d content://dev.smartdialer.test.documents/document/example.vcf -t text/x-vcard",
        )
        assumeTrue("This image lacks the AOSP vCard importer.", "com.android.contacts/" in handler)
        val empty = resolver.query(Contacts.CONTENT_URI, arrayOf(Contacts._ID), null, null, null)
            ?.use { !it.moveToFirst() } == true
        assumeTrue("The vCard round trip requires an empty address book.", empty)
        allowDocuments()
        val name = name("Round-trip vCard")
        val email = "round-trip@example.com"
        val file = docs.create("$token.vcf")
        runBlocking {
            AndroidData(context, graph.dispatchers).use { phone ->
                val manager = phone.contacts.manager
                val draft = ContactDraft(
                    name = name,
                    numbers = listOf(EditableNumber(FIRST)),
                    emails = listOf(EditableEmail(email)),
                )
                person(manager.save(draft))
                assertEquals(VcardExport.Written(contacts = 1, skipped = 0), manager.exportVcard(file.toString()))
                val vcard = docs.read(file).decodeToString()
                assertTrue("Export omitted the vCard.", "BEGIN:VCARD" in vcard && "END:VCARD" in vcard)
                assertTrue("Export omitted the display name.", vcard.lineSequence().any { it.startsWith("FN:$name") })
                assertTrue(
                    "Export omitted the number.",
                    vcard.lineSequence().any { line ->
                        line.startsWith("TEL") &&
                            PhoneDevice.digits(line.substringAfter(':')) == PhoneDevice.digits(FIRST)
                    },
                )
                assertTrue(
                    "Export omitted the email address.",
                    vcard.lineSequence().any { it.startsWith("EMAIL") && it.substringAfter(':') == email },
                )
                deleteRaw(rawIds(name).single())
            }
        }
        assertTrue(rawIds(name).isEmpty())
        screen = ActivityScenario.launch<MainActivity>(
            Intent(Intent.ACTION_DIAL, Uri.parse("tel:"), context, MainActivity::class.java),
        ).also { it.onActivity { activity -> activity.openRealPageForTest(Page.Contacts) } }
        val menu = PhoneDevice.string("everyday_history_more_description")
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.onAllNodes(hasContentDescription(menu)).fetchSemanticsNodes().isNotEmpty()
        }
        contactsOpened = true
        docs.pick(Intent.ACTION_OPEN_DOCUMENT, file) {
            compose.onNodeWithContentDescription(menu).performClick()
            compose.onNode(hasText(PhoneDevice.string("everyday_book_import")) and hasClickAction()).performClick()
        }
        val device = UiDevice.getInstance(PhoneDevice.instrumentation)
        PhoneDevice.waitUntil("Contacts to import the card") {
            device.findObject(By.pkg("com.android.contacts").res("android", "button1"))?.click()
            rawIds(name).size == 1
        }
        runBlocking {
            AndroidData(context, graph.dispatchers).use { phone ->
                val imported = phone.contacts.lookup(PhoneNumber(FIRST))
                assertNotNull(imported)
                assertEquals(name, imported?.name)
                assertEquals(listOf(email), (imported as Contact).emails)
            }
        }
    }

    @Test
    fun historyRestoreWritesThePlatformFieldsAndRetryAddsNoDuplicate() = runBlocking {
        PhoneDevice.requireDialer(Manifest.permission.READ_CALL_LOG, Manifest.permission.WRITE_CALL_LOG)
        val call = HistoryCall(
            FIRST,
            HistoryPresentation.Allowed,
            HistoryKind.Outgoing,
            Instant.ofEpochMilli(System.currentTimeMillis() - 60_000),
            Duration.ofSeconds(37),
        )
        assumeTrue("A call with the exact fixture key already exists.", callRows(call).isEmpty())
        history = call
        AndroidData(context, graph.dispatchers).use { phone ->
            val store = phoneStores(context, phone, graph.dispatchers).calls
            assertEquals(HistoryRestore(added = 1), store.add(listOf(call), emptySet()))
            val id = callRows(call).single()
            val columns = arrayOf(Calls.TYPE, Calls.NUMBER_PRESENTATION, Calls.DURATION, Calls.NEW, Calls.IS_READ)
            val row = resolver.query(Calls.CONTENT_URI, columns, "${Calls._ID} = ?", arrayOf(id.toString()), null)
            checkNotNull(row).use {
                assertTrue(it.moveToFirst())
                assertEquals(Calls.OUTGOING_TYPE, it.getInt(0))
                assertEquals(Calls.PRESENTATION_ALLOWED, it.getInt(1))
                assertEquals(call.duration.seconds, it.getLong(2))
                assertEquals(0, it.getInt(3))
                assertEquals(1, it.getInt(4))
            }
            assertEquals(HistoryRestore(alreadyThere = 1), store.add(listOf(call), emptySet()))
            assertEquals(listOf(id), callRows(call))
        }
    }

    private fun requireContacts() {
        PhoneDevice.requireDialer(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS)
        val available = listOf(FIRST, EDITED, SECOND).all { number ->
            val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            resolver.query(uri, arrayOf(PhoneLookup._ID), null, null, null)?.use { !it.moveToFirst() } == true
        }
        assumeTrue("A fixture number is already used by a contact or the provider is unavailable.", available)
    }

    private fun name(label: String): String = "$label $token".also(names::add)

    private fun allowDocuments() {
        PhoneDevice.instrumentation.uiAutomation.adoptShellPermissionIdentity(Manifest.permission.MANAGE_DOCUMENTS)
        adopted = true
    }

    private fun person(result: ContactChangeResult): PersonId {
        assertTrue("Provider operation failed: $result", result is ContactChangeResult.Done)
        return checkNotNull((result as ContactChangeResult.Done).person)
    }

    private fun rawIds(name: String): List<Long> = ids(
        Data.CONTENT_URI,
        Data.RAW_CONTACT_ID,
        "${Data.MIMETYPE} = ? AND ${Data.DATA1} = ?",
        arrayOf(StructuredName.CONTENT_ITEM_TYPE, name),
    )

    private fun aggregateOf(raw: Long): Long = ids(
        ContentUris.withAppendedId(RawContacts.CONTENT_URI, raw),
        RawContacts.CONTACT_ID,
        null,
        null,
    ).single()

    private fun deleteRaw(id: Long) {
        val uri = ContentUris.withAppendedId(RawContacts.CONTENT_URI, id).buildUpon()
            .appendQueryParameter(ContactsContract.CALLER_IS_SYNCADAPTER, "true")
            .build()
        assertEquals(1, resolver.delete(uri, null, null))
    }

    private fun callRows(call: HistoryCall): List<Long> = ids(
        Calls.CONTENT_URI,
        Calls._ID,
        "${Calls.NUMBER} = ? AND ${Calls.DATE} = ?",
        arrayOf(call.number, call.startedAt.toEpochMilli().toString()),
    )

    private fun ids(uri: Uri, column: String, where: String?, args: Array<String>?): List<Long> =
        checkNotNull(resolver.query(uri, arrayOf(column), where, args, null)).use { result ->
            buildList { while (result.moveToNext()) add(result.getLong(0)) }
        }

    private companion object {
        const val FIRST = "+12025550182"
        const val EDITED = "+12025550184"
        const val SECOND = "+12025550185"
    }
}
