// Turning typed values into words, at the moment of drawing.

package dev.smartdialer.feature.everyday

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.automirrored.rounded.CallMissed
import androidx.compose.material.icons.automirrored.rounded.CallReceived
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import dev.smartdialer.designsystem.LocalCallColors
import dev.smartdialer.model.CallKind
import dev.smartdialer.ui.format.CallTimeFormat
import dev.smartdialer.ui.format.PhoneNumberFormat
import dev.smartdialer.ui.format.rememberCallTimeFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

internal val CallKind.icon: ImageVector
    get() = when (this) {
        CallKind.Incoming -> Icons.AutoMirrored.Rounded.CallReceived
        CallKind.Outgoing -> Icons.AutoMirrored.Rounded.CallMade
        CallKind.Missed -> Icons.AutoMirrored.Rounded.CallMissed
        CallKind.Rejected -> Icons.Rounded.CallEnd
        CallKind.Screened -> Icons.Rounded.SupportAgent
        CallKind.Blocked -> Icons.Rounded.Block
    }

@Composable
internal fun CallKind.iconColor(spam: Boolean = false): Color {
    val scheme = MaterialTheme.colorScheme
    val call = LocalCallColors.current
    return when (this) {
        CallKind.Missed, CallKind.Blocked -> scheme.error
        CallKind.Rejected -> call.warn
        CallKind.Incoming -> if (spam) call.warn else call.call
        CallKind.Outgoing -> scheme.primary
        CallKind.Screened -> scheme.tertiary
    }
}

@get:StringRes
internal val CallKind.title: Int
    get() = when (this) {
        CallKind.Incoming -> R.string.everyday_kind_incoming
        CallKind.Outgoing -> R.string.everyday_kind_outgoing
        CallKind.Missed -> R.string.everyday_kind_missed
        CallKind.Rejected -> R.string.everyday_kind_rejected
        CallKind.Screened -> R.string.everyday_kind_screened
        CallKind.Blocked -> R.string.everyday_kind_blocked
    }

@get:StringRes
internal val DayGroup.title: Int
    get() = when (this) {
        DayGroup.Today -> R.string.everyday_day_today
        DayGroup.Yesterday -> R.string.everyday_day_yesterday
        DayGroup.Older -> R.string.everyday_day_older
    }

/** The name to show: the name, else the number as it is written, else that it is hidden. */
@Composable
internal fun Who.shownName(numbers: PhoneNumberFormat): String =
    name ?: number?.let(numbers::display) ?: stringResource(R.string.everyday_hidden_number)

/** The weekday of a day in the past week, other than today and yesterday, or null. */
internal fun recentWeekday(at: Instant, now: Instant, zone: ZoneId, locale: Locale): String? {
    val date = at.atZone(zone).toLocalDate()
    val ago = ChronoUnit.DAYS.between(date, now.atZone(zone).toLocalDate())
    return if (ago in 2..7) date.dayOfWeek.getDisplayName(TextStyle.SHORT_STANDALONE, locale) else null
}

/** The times of these pages' lists, seen from [now]. */
@Immutable
internal class Times(
    private val format: CallTimeFormat,
    private val now: Instant,
    private val zone: ZoneId,
    private val locale: Locale,
    private val weekdayAndTime: (String, String) -> String,
) {
    /** Whether [at] is before yesterday, under a heading that names no day. */
    fun isOlder(at: Instant): Boolean = dayGroup(at, now, zone) == DayGroup.Older

    /** The clock time for today and yesterday, whose heading names the day; else the day. */
    fun inList(at: Instant): String = if (isOlder(at)) {
        recentWeekday(at, now, zone, locale) ?: format.day(at, now)
    } else {
        format.time(at)
    }

    /** "Today, 2:14 PM", "Fri, 10:20 AM" or "Nov 3, 9:00 AM". */
    fun dayAndTime(at: Instant): String =
        recentWeekday(at, now, zone, locale)?.let { weekdayAndTime(it, format.time(at)) }
            ?: format.dayAndTime(at, now)
}

@Composable
internal fun rememberTimes(now: Instant, zone: ZoneId): Times {
    val format = rememberCallTimeFormat(zone)
    val resources = LocalResources.current
    val locale = LocalConfiguration.current.locales[0]
    return remember(format, resources, locale, now, zone) {
        Times(format, now, zone, locale) { day, time ->
            resources.getString(R.string.everyday_day_and_time, day, time)
        }
    }
}
