package dev.smartdialer.feature.records

import android.content.ClipData
import android.content.ClipDescription
import android.content.Intent
import android.os.PersistableBundle
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.smartdialer.feature.records.common.ActionOutcome
import dev.smartdialer.feature.records.common.AndroidActions
import dev.smartdialer.feature.records.common.SensitiveClipboard
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** What the records pages put on the clipboard is marked private; what they share is not changed. */
@RunWith(AndroidJUnit4::class)
class SensitiveClipboardTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private val ClipData.sensitive: Boolean
        get() = description.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE) == true

    private class Remembering : Clipboard {
        var entry: ClipEntry? = null

        override suspend fun getClipEntry(): ClipEntry? = entry

        override suspend fun setClipEntry(clipEntry: ClipEntry?) {
            entry = clipEntry
        }
    }

    @Test
    fun theCopyActionMarksItsClip() {
        val clips = mutableListOf<ClipData>()

        val outcome = AndroidActions(context, clips::add).copy("Notes", "Said on the call")

        assertEquals(ActionOutcome.Done, outcome)
        val clip = clips.single()
        assertEquals(true, clip.sensitive)
        assertEquals("Said on the call", clip.getItemAt(0).text.toString())
        assertEquals("Notes", clip.description.label.toString())
    }

    @Test
    fun whatIsCopiedByHandIsMarkedAndKeepsItsOtherMarks() = runBlocking {
        val real = Remembering()
        val clip = ClipData.newPlainText("", "A selected line")
        clip.description.extras = PersistableBundle().apply { putString("kept", "yes") }

        SensitiveClipboard(real).setClipEntry(ClipEntry(clip))

        val put = checkNotNull(real.entry).clipData
        assertEquals(true, put.sensitive)
        assertEquals("yes", put.description.extras?.getString("kept"))
    }

    @Test
    fun clearingTheClipboardStillClearsIt() = runBlocking {
        val real = Remembering().apply { entry = ClipEntry(ClipData.newPlainText("", "old")) }

        SensitiveClipboard(real).setClipEntry(null)

        assertNull(real.entry)
    }

    @Test
    fun sharingSendsTheTextAsBefore() {
        val phone = CapturingContext(context)

        AndroidActions(phone).share("Notes", "Said on the call")

        val chooser = phone.started.single()
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val sent = checkNotNull(chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java))
        assertEquals(Intent.ACTION_SEND, sent.action)
        assertEquals("Said on the call", sent.getStringExtra(Intent.EXTRA_TEXT))
    }
}
