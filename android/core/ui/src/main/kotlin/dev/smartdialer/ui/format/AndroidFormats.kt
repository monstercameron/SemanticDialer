package dev.smartdialer.ui.format

import android.content.Context
import android.icu.text.DateFormat
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.icu.util.TimeZone
import android.provider.Settings
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import dev.smartdialer.ui.R
import dev.smartdialer.ui.rememberSystemSetting
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Date
import java.util.Locale
import android.text.format.DateFormat as SystemDateFormat

// The formatters wired to the phone: its language, digits, 12 or 24 hour setting and country.
// The `remember` functions are for screens; the others for services and notifications.

private fun Context.firstLocale(): Locale = resources.configuration.locales[0]

private class IcuSkeletonFormatter(private val locale: Locale) : SkeletonFormatter {
    // Building a format is slow and lists ask often. A format is not safe to share between threads.
    private val formats = HashMap<String, DateFormat>()

    override fun format(skeleton: String, local: LocalDateTime): String = synchronized(formats) {
        val format = formats.getOrPut(skeleton) {
            // The time is already local, so it is passed and written as if it were GMT.
            DateFormat.getInstanceForSkeleton(skeleton, locale).apply { timeZone = TimeZone.GMT_ZONE }
        }
        format.format(Date.from(local.toInstant(ZoneOffset.UTC)))
    }
}

private class IcuDurationWords(private val locale: Locale) : DurationWords {
    override fun format(parts: List<DurationPart>, full: Boolean): String {
        val width = if (full) MeasureFormat.FormatWidth.WIDE else MeasureFormat.FormatWidth.SHORT
        val measures = parts.map { Measure(it.amount, unit(it.field)) }.toTypedArray()
        return MeasureFormat.getInstance(locale, width).formatMeasures(*measures)
    }

    private fun unit(field: DurationField): MeasureUnit = when (field) {
        DurationField.Hours -> MeasureUnit.HOUR
        DurationField.Minutes -> MeasureUnit.MINUTE
        DurationField.Seconds -> MeasureUnit.SECOND
    }
}

/** The country whose way of writing numbers to use: the network's, else the SIM's, else the locale's. */
private fun Context.numberCountry(): String {
    val telephony = getSystemService(TelephonyManager::class.java)
    return listOf(telephony?.networkCountryIso, telephony?.simCountryIso)
        .firstOrNull { !it.isNullOrEmpty() }
        ?.uppercase(Locale.ROOT)
        ?: firstLocale().country
}

/** Call times for the phone's language and 12 or 24 hour setting, in [zone]. */
fun callTimeFormat(context: Context, zone: ZoneId = ZoneId.systemDefault()): CallTimeFormat {
    val locale = context.firstLocale()
    return CallTimeFormat(
        words = CallTimeWords(
            today = context.getString(R.string.ui_time_today),
            yesterday = context.getString(R.string.ui_time_yesterday),
            dayAndTime = context.getString(R.string.ui_time_day_and_time),
        ),
        locale = locale,
        zone = zone,
        use24Hour = SystemDateFormat.is24HourFormat(context),
        formatter = IcuSkeletonFormatter(locale),
    )
}

/** Lengths worded in the phone's language. */
fun durationFormat(context: Context): DurationFormat {
    val locale = context.firstLocale()
    return DurationFormat(locale, IcuDurationWords(locale))
}

/** Phone numbers grouped as is usual in the phone's country. */
fun phoneNumberFormat(context: Context): PhoneNumberFormat =
    PhoneNumberFormat(context.numberCountry(), PhoneNumberUtils::formatNumber)

/** [callTimeFormat] that follows changes of the language and of the 12 or 24 hour setting. */
@Composable
fun rememberCallTimeFormat(zone: ZoneId = ZoneId.systemDefault()): CallTimeFormat {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val use24Hour = rememberSystemSetting(Settings.System.getUriFor(Settings.System.TIME_12_24)) {
        SystemDateFormat.is24HourFormat(context)
    }
    return remember(context, configuration, use24Hour, zone) { callTimeFormat(context, zone) }
}

/** [durationFormat] that follows changes of the language. */
@Composable
fun rememberDurationFormat(): DurationFormat {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(context, configuration) { durationFormat(context) }
}

/** [phoneNumberFormat], renewed when the configuration (and so perhaps the SIM) changes. */
@Composable
fun rememberPhoneNumberFormat(): PhoneNumberFormat {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(context, configuration) { phoneNumberFormat(context) }
}
