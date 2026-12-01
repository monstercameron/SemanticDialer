// Words of calls on the clipboard are marked as private, so that Android does not show them in its
// preview of what was copied. Sharing, where the user sends the words somewhere, is unchanged.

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

/** Marks this clip as private, keeping whatever else its description says. */
internal fun ClipData.markSensitive(): ClipData = apply {
    val extras = description.extras?.let(::PersistableBundle) ?: PersistableBundle()
    extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
    description.extras = extras
}

/** A [Clipboard] that marks everything put on it as private. */
internal class SensitiveClipboard(private val real: Clipboard) : Clipboard by real {
    override suspend fun setClipEntry(clipEntry: ClipEntry?) {
        clipEntry?.clipData?.markSensitive()
        real.setClipEntry(clipEntry)
    }
}

/**
 * Within [content], what the user copies or cuts by hand, from selected text or a text field, is
 * marked private.
 */
@Composable
internal fun PrivateCopies(content: @Composable () -> Unit) {
    val real = LocalClipboard.current
    val marking = remember(real) { SensitiveClipboard(real) }
    CompositionLocalProvider(LocalClipboard provides marking, content = content)
}
