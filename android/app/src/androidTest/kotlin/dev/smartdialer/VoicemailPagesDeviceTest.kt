package dev.smartdialer

import android.app.role.RoleManager
import android.content.ContentValues
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.VoicemailContract.Voicemails
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.nio.ByteOrder
import dev.smartdialer.feature.records.R as Records

/**
 * The installed app's Messages pages over Android's own voicemail store.
 *
 * [withoutThePhoneAppRole] only looks, and runs where the app is not the phone app. The other test
 * changes the phone while it runs: the app takes the phone app role, adds one invented voicemail of
 * its own, plays and deletes it, and the role is put back. So it runs only when asked:
 * `-e voicemailPath true`, on an emulator or a spare phone. Nothing is called.
 */
@RunWith(AndroidJUnit4::class)
class VoicemailPagesDeviceTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val resolver get() = context.contentResolver
    private val ownVoicemail: Uri get() = Voicemails.buildSourceUri(context.packageName)

    private var screen: ActivityScenario<MainActivity>? = null
    private var previousHolders: List<String>? = null

    @After
    fun putThePhoneBack() {
        screen?.close()
        val holders = previousHolders ?: return
        // While the app still has the role, which lets it remove what it added.
        resolver.delete(ownVoicemail, "${Voicemails.NUMBER} = ?", arrayOf(NUMBER))
        shell("cmd role remove-role-holder $ROLE ${context.packageName}")
        holders.filter { it != context.packageName }.forEach { shell("cmd role add-role-holder $ROLE $it") }
    }

    @Test
    fun withoutThePhoneAppRole() {
        assumeFalse("The app is the phone app here.", isPhoneApp())

        openMessages()

        val refused = context.getString(Records.string.records_voicemail_not_default)
        scrollTo(context.getString(Records.string.records_voicemail_call))
        waitFor(refused)
        compose.onNodeWithText(context.getString(Records.string.records_voicemail_call)).assertIsDisplayed()
        compose.onNodeWithText(refused).assertExists()
    }

    @Test
    fun aVoicemailIsListedPlayedAndDeletedOnlyAfterConfirming() {
        val asked = InstrumentationRegistry.getArguments().getString(ARGUMENT) == "true"
        assumeTrue("Run with -e $ARGUMENT true to change the phone app for this test.", asked)
        previousHolders = shell("cmd role get-role-holders $ROLE").split(';', '\n', ' ')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        shell("cmd role add-role-holder $ROLE ${context.packageName}")
        waitUntil { isPhoneApp() }
        val row = addVoicemail()

        openMessages()

        // Listed, with the words that came with it.
        scrollTo(WORDS)
        compose.onNodeWithText(WORDS).performClick()

        // Played, which marks it as read.
        val play = context.getString(Records.string.records_player_play_description)
        val pause = context.getString(Records.string.records_player_pause_description)
        waitUntil { compose.onAllNodes(described(play)).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(0, column(row, Voicemails.IS_READ))
        compose.onNodeWithContentDescription(play).performClick()
        waitUntil { column(row, Voicemails.IS_READ) == 1 }
        waitUntil { compose.onAllNodes(described(pause)).fetchSemanticsNodes().isNotEmpty() }

        // Asked about first, and kept when the user says so.
        val delete = context.getString(Records.string.records_message_delete_description)
        val title = context.getString(Records.string.records_voicemail_delete_title)
        compose.onNodeWithContentDescription(delete).performClick()
        compose.onNodeWithText(title).assertIsDisplayed()
        compose.onNodeWithText(context.getString(Records.string.records_voicemail_delete_keep)).performClick()
        compose.waitForIdle()
        assertEquals(true, isThere(row))

        compose.onNodeWithContentDescription(delete).performClick()
        compose.onNodeWithText(title).assertIsDisplayed()
        // The dialog's button says the same word; the icon only describes itself with it.
        compose.onNodeWithText(delete).performClick()
        waitUntil { !isThere(row) }
    }

    private fun openMessages() {
        screen = ActivityScenario.launch(MainActivity::class.java)
        val tab = hasText(context.getString(Records.string.records_messages_title)) and
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
        waitUntil { compose.onAllNodes(tab).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(tab).performClick()
    }

    private fun described(words: String) = SemanticsMatcher("described as $words") { node ->
        node.config.getOrElseNullable(SemanticsProperties.ContentDescription) { null }?.contains(words) == true
    }

    /** Scrolls the list to [text], once the list holds it. */
    private fun scrollTo(text: String) = waitUntil {
        try {
            compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text, substring = true))
            true
        } catch (_: AssertionError) {
            false
        }
    }

    private fun waitFor(text: String) {
        waitUntil { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun waitUntil(done: () -> Boolean) = compose.waitUntil(timeoutMillis = WAIT_MILLIS, condition = done)

    private fun isPhoneApp(): Boolean = checkNotNull(context.getSystemService(RoleManager::class.java)).isRoleHeld(ROLE)

    /** Adds a short silent voicemail as its own source would, with words of its own. */
    private fun addVoicemail(): Uri {
        val values = ContentValues().apply {
            put(Voicemails.NUMBER, NUMBER)
            put(Voicemails.DATE, System.currentTimeMillis())
            put(Voicemails.DURATION, SECONDS)
            put(Voicemails.IS_READ, 0)
            put(Voicemails.SOURCE_PACKAGE, context.packageName)
            put(Voicemails.MIME_TYPE, "audio/x-wav")
            put(Voicemails.TRANSCRIPTION, WORDS)
        }
        val row = checkNotNull(resolver.insert(ownVoicemail, values))
        checkNotNull(resolver.openOutputStream(row)).use { it.write(silence()) }
        resolver.update(row, ContentValues().apply { put(Voicemails.HAS_CONTENT, 1) }, null, null)
        return row
    }

    private fun column(row: Uri, name: String): Int? = resolver.query(row, arrayOf(name), null, null, null)
        ?.use { if (it.moveToFirst()) it.getInt(0) else null }

    /** Deleted rows may stay, marked, until their source removes them. */
    private fun isThere(row: Uri): Boolean = column(row, Voicemails.DELETED) == 0

    /** A WAV file of silence: 16-bit, one channel, 8,000 samples a second. */
    private fun silence(): ByteArray {
        val data = SECONDS * RATE * 2
        return ByteBuffer.allocate(HEADER + data).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(HEADER - 8 + data)
            put("WAVEfmt ".toByteArray())
            putInt(16)
            putShort(1)
            putShort(1)
            putInt(RATE)
            putInt(RATE * 2)
            putShort(2)
            putShort(16)
            put("data".toByteArray())
            putInt(data)
        }.array()
    }

    private fun shell(command: String): String {
        val output = instrumentation.uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(output).use { it.readBytes().decodeToString() }
    }

    private companion object {
        const val ROLE = RoleManager.ROLE_DIALER
        const val ARGUMENT = "voicemailPath"

        /** From the range kept for fiction. */
        const val NUMBER = "5550142"
        const val WORDS = "Smart Dialer test voicemail"
        const val SECONDS = 20
        const val RATE = 8_000
        const val HEADER = 44
        const val WAIT_MILLIS = 20_000L
    }
}
