// The words for the module's values. View models give values; these resolve them.

package dev.smartdialer.feature.sound

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.smartdialer.feature.sound.model.SoundName
import dev.smartdialer.feature.sound.model.SoundSummary
import dev.smartdialer.model.RingMode
import dev.smartdialer.ui.format.isolate

@Composable
internal fun soundName(name: SoundName): String = when (name) {
    is SoundName.Resource -> stringResource(name.id)
    is SoundName.Text -> name.text
    SoundName.Missing -> stringResource(R.string.sound_not_found)
}

internal val RingMode.label: Int
    @StringRes get() = when (this) {
        RingMode.Both -> R.string.sound_mode_both
        RingMode.Ring -> R.string.sound_mode_ring
        RingMode.Vibrate -> R.string.sound_mode_vibrate
        RingMode.Silent -> R.string.sound_mode_silent
    }

internal val RingMode.shortLabel: Int
    @StringRes get() = when (this) {
        RingMode.Both -> R.string.sound_mode_both_short
        RingMode.Ring -> R.string.sound_mode_ring_short
        RingMode.Vibrate -> R.string.sound_mode_vibrate_short
        RingMode.Silent -> R.string.sound_mode_silent_short
    }

/** One line saying how a call rings. */
@Composable
internal fun summaryText(summary: SoundSummary): String {
    val tone = isolate(soundName(summary.tone))
    val pattern = isolate(soundName(summary.pattern))
    return when (summary.mode) {
        RingMode.Both -> stringResource(R.string.sound_summary_both, tone, pattern)
        RingMode.Ring -> stringResource(R.string.sound_summary_ring, tone)
        RingMode.Vibrate -> stringResource(R.string.sound_summary_vibrate, pattern)
        RingMode.Silent -> stringResource(R.string.sound_mode_silent)
    }
}

/** The name to put in a page title. */
internal fun firstName(name: String) = name.substringBefore(' ')
