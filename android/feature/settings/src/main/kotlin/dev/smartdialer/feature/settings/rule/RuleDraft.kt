// What the rule editor holds while a rule is being written, and whether it can be saved.

package dev.smartdialer.feature.settings.rule

import dev.smartdialer.domain.rules.NumberPattern
import dev.smartdialer.domain.rules.PatternProblem
import dev.smartdialer.domain.rules.PatternRead
import dev.smartdialer.model.CallRule
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RuleAction
import dev.smartdialer.model.RuleId
import dev.smartdialer.model.RuleMatch
import dev.smartdialer.model.RuleSchedule
import dev.smartdialer.model.TimeWindow
import java.time.Duration
import java.time.LocalTime

/** The kinds of [RuleMatch] to choose from. */
internal enum class MatchKind { Prefix, Pattern, Country, NotInContacts, Repeat }

/** The kinds of [RuleSchedule] to choose from. */
internal enum class ScheduleKind { Always, Nights, WorkHours, Custom }

/** Why a rule cannot be saved. */
internal enum class RuleProblem {
    PrefixEmpty,
    PrefixNotANumber,
    PatternEmpty,
    PatternTooLong,
    PatternTooManyChoices,
    PatternCharacter,
    PatternPlus,
    PatternSet,
    PatternNoDigit,
    CountryEmpty,
    CountryUnknown,
    CountryShared,
    SameTimes,
}

/** A rule being written. Every choice keeps its own text, so that switching back loses nothing. */
internal data class RuleDraft(
    val match: MatchKind = MatchKind.Prefix,
    val prefix: String = "+1 900",
    val pattern: String = "",
    /** The country as typed. */
    val country: String = "",
    val repeatWithin: Duration = RuleMatch.Repeat().within,
    val schedule: ScheduleKind = ScheduleKind.Always,
    val from: LocalTime = LocalTime.of(20, 0),
    val to: LocalTime = LocalTime.of(8, 0),
    val action: RuleAction = RuleAction.Block,
)

/** A draft read back: the rule it makes, or why it makes none. */
internal sealed interface RuleCheck {
    data class Valid(val rule: CallRule) : RuleCheck

    data class Invalid(val problem: RuleProblem) : RuleCheck
}

private val prefixShape = Regex("\\+?[0-9]+")

private fun PatternProblem.asRuleProblem(): RuleProblem = when (this) {
    PatternProblem.Empty -> RuleProblem.PatternEmpty
    PatternProblem.TooLong -> RuleProblem.PatternTooLong
    PatternProblem.TooManyChoices -> RuleProblem.PatternTooManyChoices
    PatternProblem.UnsupportedCharacter -> RuleProblem.PatternCharacter
    PatternProblem.MisplacedPlus -> RuleProblem.PatternPlus
    PatternProblem.BadSet -> RuleProblem.PatternSet
    PatternProblem.NoDigit -> RuleProblem.PatternNoDigit
}

/** The rule this draft makes under the id [id]. */
internal fun RuleDraft.check(id: RuleId, countries: Countries): RuleCheck {
    fun invalid(problem: RuleProblem) = RuleCheck.Invalid(problem)
    val matched = when (match) {
        MatchKind.Prefix -> {
            val typed = prefix.trim()
            if (typed.isEmpty()) return invalid(RuleProblem.PrefixEmpty)
            if (!prefixShape.matches(PhoneNumber(typed).normalized().raw)) {
                return invalid(RuleProblem.PrefixNotANumber)
            }
            RuleMatch.Prefix(typed)
        }

        MatchKind.Pattern -> {
            val typed = pattern.trim()
            val read = NumberPattern.read(typed)
            if (read is PatternRead.Invalid) return invalid(read.problem.asRuleProblem())
            RuleMatch.Pattern(typed)
        }

        MatchKind.Country -> {
            if (country.isBlank()) return invalid(RuleProblem.CountryEmpty)
            val code = countries.find(country) ?: return invalid(RuleProblem.CountryUnknown)
            if (!countries.canMatch(code)) return invalid(RuleProblem.CountryShared)
            RuleMatch.Country(code)
        }

        MatchKind.NotInContacts -> RuleMatch.NotInContacts

        MatchKind.Repeat -> RuleMatch.Repeat(repeatWithin)
    }
    val times = when (schedule) {
        ScheduleKind.Always -> RuleSchedule.Always

        ScheduleKind.Nights -> RuleSchedule.Nights

        ScheduleKind.WorkHours -> RuleSchedule.WorkHours

        ScheduleKind.Custom -> {
            if (from == to) return invalid(RuleProblem.SameTimes)
            RuleSchedule.Custom(TimeWindow(from, to))
        }
    }
    return RuleCheck.Valid(CallRule(id, matched, action, times))
}

/** The draft that shows [rule] in the editor. */
internal fun draftOf(rule: CallRule, countries: Countries): RuleDraft {
    val blank = RuleDraft(action = rule.action)
    val matched = when (val match = rule.match) {
        is RuleMatch.Prefix -> blank.copy(match = MatchKind.Prefix, prefix = match.prefix)
        is RuleMatch.Pattern -> blank.copy(match = MatchKind.Pattern, pattern = match.pattern)
        is RuleMatch.Country -> blank.copy(match = MatchKind.Country, country = countries.name(match.country))
        RuleMatch.NotInContacts -> blank.copy(match = MatchKind.NotInContacts)
        is RuleMatch.Repeat -> blank.copy(match = MatchKind.Repeat, repeatWithin = match.within)
    }
    return when (val schedule = rule.schedule) {
        RuleSchedule.Always -> matched.copy(schedule = ScheduleKind.Always)

        RuleSchedule.Nights -> matched.copy(schedule = ScheduleKind.Nights)

        RuleSchedule.WorkHours -> matched.copy(schedule = ScheduleKind.WorkHours)

        is RuleSchedule.Custom -> matched.copy(
            schedule = ScheduleKind.Custom,
            from = schedule.window.start,
            to = schedule.window.end,
        )
    }
}
