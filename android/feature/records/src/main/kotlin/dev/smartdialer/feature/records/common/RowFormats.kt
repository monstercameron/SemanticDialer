package dev.smartdialer.feature.records.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import dev.smartdialer.ui.format.CallTimeFormat
import dev.smartdialer.ui.format.DurationFormat
import dev.smartdialer.ui.format.PhoneNumberFormat
import dev.smartdialer.ui.format.rememberCallTimeFormat
import dev.smartdialer.ui.format.rememberDurationFormat
import dev.smartdialer.ui.format.rememberPhoneNumberFormat
import java.time.Instant

/**
 * What the rows of a list need to word themselves. A list makes one and gives it to every row: each
 * of these asks the phone something, watches a setting or keeps a clock.
 */
@Immutable
internal data class RowFormats(
    val times: CallTimeFormat,
    val durations: DurationFormat,
    val numbers: PhoneNumberFormat,
    /** For wording "Today" and "Yesterday". */
    val now: Instant,
)

@Composable
internal fun rememberRowFormats(): RowFormats {
    val times = rememberCallTimeFormat()
    val durations = rememberDurationFormat()
    val numbers = rememberPhoneNumberFormat()
    val now = rememberNow()
    return remember(times, durations, numbers, now) { RowFormats(times, durations, numbers, now) }
}
