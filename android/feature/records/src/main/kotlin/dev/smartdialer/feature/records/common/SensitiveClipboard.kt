// Words of calls on the clipboard are marked as private, so that Android does not show them in its
// preview of what was copied. Long text is bounded before it is sent to the system clipboard.

package dev.smartdialer.feature.records.common

import android.content.ClipData
import android.content.ClipDescription
import android.os.PersistableBundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.res.stringResource
import dev.smartdialer.feature.records.R

/** Marks this clip as private, keeping whatever else its description says. */
internal fun ClipData.markSensitive(): ClipData = apply {
    val extras = description.extras?.let(::PersistableBundle) ?: PersistableBundle()
    extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
    description.extras = extras
}

/** A [Clipboard] that marks everything put on it as private. */
internal class SensitiveClipboard(private val real: Clipboard, private val truncationNotice: String) :
    Clipboard by real {
    override suspend fun setClipEntry(clipEntry: ClipEntry?) {
        val clip = clipEntry?.clipData
        if (clip == null) {
            real.setClipEntry(null)
            return
        }
        // Compose's text selection and text fields put a single text item on the clipboard.
        val text = if (clip.itemCount == 1) clip.getItemAt(0).text else null
        val label = clip.description.label?.toString().orEmpty()
        if (text != null && (text.length > HANDOFF_TEXT_LIMIT || label.length > HANDOFF_LABEL_LIMIT)) {
            val bounded = ClipData.newPlainText(
                label.handoffPrefix(HANDOFF_LABEL_LIMIT),
                text.toString().handoffText(truncationNotice),
            )
            clip.description.extras?.let { bounded.description.extras = PersistableBundle(it) }
            real.setClipEntry(ClipEntry(bounded.markSensitive()))
        } else {
            real.setClipEntry(ClipEntry(clip.markSensitive()))
        }
    }
}

/**
 * Within [content], what the user copies or cuts by hand, from selected text or a text field, is
 * marked private.
 */
@Composable
internal fun PrivateCopies(content: @Composable () -> Unit) {
    val real = LocalClipboard.current
    val notice = stringResource(R.string.records_handoff_truncated)
    val marking = remember(real, notice) { SensitiveClipboard(real, notice) }
    CompositionLocalProvider(LocalClipboard provides marking, content = content)
}
