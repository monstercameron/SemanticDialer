// A rule in words. Each action with each kind of match is a sentence of its own, because other
// languages cannot build them from parts.

package dev.smartdialer.feature.settings.blocking

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.smartdialer.feature.settings.R
import dev.smartdialer.feature.settings.rule.countryName
import dev.smartdialer.model.CallRule
import dev.smartdialer.model.RuleAction
import dev.smartdialer.model.RuleMatch
import dev.smartdialer.model.RuleSchedule
import dev.smartdialer.model.TimeWindow
import dev.smartdialer.ui.format.isolate
import dev.smartdialer.ui.format.isolateLtr
import dev.smartdialer.ui.format.rememberCallTimeFormat
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import kotlin.math.max

/** The sentences for one action: about a prefix, a pattern, a country, unknown and repeat callers. */
private class Titles(
    @param:StringRes val prefix: Int,
    @param:StringRes val pattern: Int,
    @param:StringRes val country: Int,
    @param:StringRes val unknown: Int,
    @param:StringRes val repeat: Int,
)

private fun titles(action: RuleAction): Titles = when (action) {
    RuleAction.Block -> Titles(
        R.string.settings_rule_block_prefix,
        R.string.settings_rule_block_pattern,
        R.string.settings_rule_block_country,
        R.string.settings_rule_block_unknown,
        R.string.settings_rule_block_repeat,
    )

    RuleAction.Screen -> Titles(
        R.string.settings_rule_screen_prefix,
        R.string.settings_rule_screen_pattern,
        R.string.settings_rule_screen_country,
        R.string.settings_rule_screen_unknown,
        R.string.settings_rule_screen_repeat,
    )

    RuleAction.TakeMessage -> Titles(
        R.string.settings_rule_message_prefix,
        R.string.settings_rule_message_pattern,
        R.string.settings_rule_message_country,
        R.string.settings_rule_message_unknown,
        R.string.settings_rule_message_repeat,
    )

    RuleAction.Silence -> Titles(
        R.string.settings_rule_silence_prefix,
        R.string.settings_rule_silence_pattern,
        R.string.settings_rule_silence_country,
        R.string.settings_rule_silence_unknown,
        R.string.settings_rule_silence_repeat,
    )

    RuleAction.Allow -> Titles(
        R.string.settings_rule_allow_prefix,
        R.string.settings_rule_allow_pattern,
        R.string.settings_rule_allow_country,
        R.string.settings_rule_allow_unknown,
        R.string.settings_rule_allow_repeat,
    )
}

/** What the rule does and to whom, such as "Block prefix +1 900". */
@Composable
internal fun ruleTitle(rule: CallRule): String {
    val titles = titles(rule.action)
    return when (val match = rule.match) {
        is RuleMatch.Prefix -> stringResource(titles.prefix, isolateLtr(match.prefix))

        is RuleMatch.Pattern -> stringResource(titles.pattern, isolateLtr(match.pattern))

        is RuleMatch.Country -> {
            val locale = LocalConfiguration.current.locales[0]
            stringResource(titles.country, isolate(countryName(match.country, locale)))
        }

        RuleMatch.NotInContacts -> stringResource(titles.unknown)

        is RuleMatch.Repeat -> stringResource(titles.repeat)
    }
}

/** What the title leaves out: how a repeat is counted and the hours, or null. */
@Composable
internal fun ruleDetail(rule: CallRule): String? {
    val repeat = (rule.match as? RuleMatch.Repeat)?.let {
        val minutes = max(1, it.within.toMinutes().toInt())
        pluralStringResource(R.plurals.settings_rule_repeat_within, minutes, minutes)
    }
    val hours = when (val schedule = rule.schedule) {
        RuleSchedule.Always -> null
        else -> schedule.window?.let { windowText(it) }
    }
    return when {
        repeat != null && hours != null -> stringResource(R.string.settings_rule_detail_both, repeat, hours)
        else -> repeat ?: hours
    }
}

/** "10:00 PM to 7:00 AM", as the phone writes times. */
@Composable
internal fun windowText(window: TimeWindow): String =
    stringResource(R.string.settings_rule_hours, clockText(window.start), clockText(window.end))

/** One time of day, as the phone writes it. */
@Composable
internal fun clockText(time: LocalTime): String {
    // A time of day has no date or zone, so both are the same fixed ones for writing it.
    val format = rememberCallTimeFormat(ZoneOffset.UTC)
    // LocalDate.EPOCH needs Android 14; ofEpochDay(0) is the same day on every version.
    return format.time(time.atDate(LocalDate.ofEpochDay(0)).toInstant(ZoneOffset.UTC))
}
