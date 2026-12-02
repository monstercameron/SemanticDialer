package dev.smartdialer.feature.records

import android.content.ClipData
import android.content.ClipDescription
import android.content.Intent
import android.os.Parcel
import android.os.PersistableBundle
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.smartdialer.feature.records.common.ActionOutcome
import dev.smartdialer.feature.records.common.AndroidActions
import dev.smartdialer.feature.records.common.HANDOFF_TEXT_LIMIT
import dev.smartdialer.feature.records.common.SensitiveClipboard
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** What the records pages put on the clipboard is marked private; what they share is not changed. */
@RunWith(AndroidJUnit4::class)
class SensitiveClipboardTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val truncation = context.getString(R.string.records_handoff_truncated)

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

        SensitiveClipboard(real, truncation).setClipEntry(ClipEntry(clip))

        val put = checkNotNull(real.entry).clipData
        assertEquals(true, put.sensitive)
        assertEquals("yes", put.description.extras?.getString("kept"))
    }

    @Test
    fun clearingTheClipboardStillClearsIt() = runBlocking {
        val real = Remembering().apply { entry = ClipEntry(ClipData.newPlainText("", "old")) }

        SensitiveClipboard(real, truncation).setClipEntry(null)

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

    @Test
    fun aVeryLongTranscriptFitsInTheClipboardWithANotice() {
        val clips = mutableListOf<ClipData>()
        val text = "A caller’s words. ".repeat(150_000)

        assertEquals(ActionOutcome.Done, AndroidActions(context, clips::add).copy(text, text))

        val clip = clips.single()
        assertTrue(clip.sensitive)
        assertBounded(text, clip.getItemAt(0).text.toString())
        assertSmallParcel { clip.writeToParcel(it, 0) }
    }

    @Test
    fun aVeryLongManualSelectionFitsInTheClipboardToo() = runBlocking {
        val real = Remembering()
        val text = "A caller’s words. ".repeat(150_000)
        SensitiveClipboard(real, truncation).setClipEntry(ClipEntry(ClipData.newPlainText("Transcript", text)))

        val clip = checkNotNull(real.entry).clipData
        assertTrue(clip.sensitive)
        assertBounded(text, clip.getItemAt(0).text.toString())
    }

    @Test
    fun aVeryLongShareFitsTheChooserAndCanStillBeRefused() {
        val text = "A caller’s words. ".repeat(150_000)
        val phone = CapturingContext(context)
        assertEquals(ActionOutcome.Done, AndroidActions(phone).share(text, text))

        val chooser = phone.started.single()
        val sent = checkNotNull(chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java))
        assertBounded(text, checkNotNull(sent.getStringExtra(Intent.EXTRA_TEXT)))
        assertSmallParcel { chooser.writeToParcel(it, 0) }

        val refused = CapturingContext(context, installed = false)
        assertEquals(ActionOutcome.Unavailable, AndroidActions(refused).share(text, text))
    }

    private fun assertBounded(original: String, actual: String) {
        assertTrue(actual.length <= HANDOFF_TEXT_LIMIT)
        assertTrue(actual.endsWith("\n\n$truncation"))
        assertTrue(original.startsWith(actual.removeSuffix("\n\n$truncation")))
    }

    private fun assertSmallParcel(write: (Parcel) -> Unit) {
        val parcel = Parcel.obtain()
        try {
            write(parcel)
            assertTrue(parcel.dataSize() < 160 * 1024)
        } finally {
            parcel.recycle()
        }
    }
}
