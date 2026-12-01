// Words and locale-aware formats for the values these pages show.

package dev.smartdialer.feature.places

import android.icu.text.ListFormatter
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.Flight
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LocalHospital
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material.icons.outlined.Work
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.withStyle
import dev.smartdialer.domain.location.LocationProblem
import dev.smartdialer.model.ConsentAction
import dev.smartdialer.model.PlaceKind
import dev.smartdialer.model.RegionCode
import dev.smartdialer.ui.format.isolate
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

@get:StringRes
internal val PlaceKind.label: Int
    get() = when (this) {
        PlaceKind.Home -> R.string.places_kind_home
        PlaceKind.Work -> R.string.places_kind_work
        PlaceKind.Gym -> R.string.places_kind_gym
        PlaceKind.School -> R.string.places_kind_school
        PlaceKind.Hospital -> R.string.places_kind_hospital
        PlaceKind.Flight -> R.string.places_kind_flight
        PlaceKind.Travel -> R.string.places_kind_travel
        PlaceKind.Other -> R.string.places_kind_other
    }

internal val PlaceKind.icon: ImageVector
    get() = when (this) {
        PlaceKind.Home -> Icons.Outlined.Home
        PlaceKind.Work -> Icons.Outlined.Work
        PlaceKind.Gym -> Icons.Outlined.FitnessCenter
        PlaceKind.School -> Icons.Outlined.School
        PlaceKind.Hospital -> Icons.Outlined.LocalHospital
        PlaceKind.Flight -> Icons.Outlined.Flight
        PlaceKind.Travel -> Icons.Outlined.TravelExplore
        PlaceKind.Other -> Icons.Outlined.LocationOn
    }

@get:StringRes
internal val ConsentAction.label: Int
    get() = when (this) {
        ConsentAction.Quiet -> R.string.places_rules_action_quiet
        ConsentAction.Announce -> R.string.places_rules_action_announce
        ConsentAction.Off -> R.string.places_rules_action_off
    }

@get:StringRes
internal val LocationProblem.label: Int
    get() = when (this) {
        LocationProblem.NotYetAsked -> R.string.places_location_not_yet
        LocationProblem.PermissionDenied -> R.string.places_location_denied
        LocationProblem.LocationOff -> R.string.places_location_off
        LocationProblem.NoProvider -> R.string.places_location_no_provider
        LocationProblem.NoFix -> R.string.places_location_no_fix
        LocationProblem.Stale -> R.string.places_location_stale
        LocationProblem.NoAccuracy -> R.string.places_location_no_accuracy
        LocationProblem.Failed -> R.string.places_location_failed
        LocationProblem.PlacesUnreadable -> R.string.places_location_places_unreadable
    }

@Composable
internal fun currentLocale(): Locale = LocalConfiguration.current.locales[0]

/**
 * A region's name from the domain's table, which is sourced English text and is not translated.
 * An unlisted or unknown region has a translated stand-in.
 */
@Composable
internal fun regionName(code: RegionCode?): String =
    regionOf(code)?.name ?: stringResource(R.string.places_unknown_region)

/** [texts] as one list in the way of the language, such as "A, B, and C". */
@Composable
internal fun listText(texts: List<String>): String {
    val locale = currentLocale()
    return ListFormatter.getInstance(locale).format(texts.map(::isolate))
}

/** [texts] as short facts about one thing, one after another. */
@Composable
internal fun joinedText(texts: List<String>): String {
    var joined = texts.firstOrNull().orEmpty()
    for (next in texts.drop(1)) joined = stringResource(R.string.places_joined, joined, next)
    return joined
}

/** Marks sourced text that is in English whatever the app's language, so it is read as English. */
internal fun sourcedEnglish(text: String): AnnotatedString = buildAnnotatedString {
    withStyle(SpanStyle(localeList = LocaleList("en"))) { append(text) }
}

/** A distance in metres. [spoken] writes the unit out, for screen readers. */
@Composable
internal fun metres(amount: Int, spoken: Boolean = false): String {
    val locale = currentLocale()
    val format = remember(locale, spoken) {
        val width = if (spoken) MeasureFormat.FormatWidth.WIDE else MeasureFormat.FormatWidth.SHORT
        MeasureFormat.getInstance(locale, width)
    }
    return format.format(Measure(amount, MeasureUnit.METER))
}

@Composable
internal fun longDate(date: LocalDate): String =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(currentLocale()).format(date)

@Composable
internal fun monthAndYear(month: YearMonth): String {
    val locale = currentLocale()
    val pattern = DateFormat.getBestDateTimePattern(locale, "yMMMM")
    return DateTimeFormatter.ofPattern(pattern, locale).format(month)
}
