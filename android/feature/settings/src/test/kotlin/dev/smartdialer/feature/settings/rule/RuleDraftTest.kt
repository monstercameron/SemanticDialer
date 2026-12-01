package dev.smartdialer.feature.settings.rule

import dev.smartdialer.model.CallRule
import dev.smartdialer.model.RegionCode
import dev.smartdialer.model.RuleAction
import dev.smartdialer.model.RuleId
import dev.smartdialer.model.RuleMatch
import dev.smartdialer.model.RuleSchedule
import dev.smartdialer.model.TimeWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalTime
import java.util.Locale

class RuleDraftTest {
    private val countries = Countries(Locale.US)
    private val id = RuleId("r")

    private fun problem(draft: RuleDraft) = (draft.check(id, countries) as? RuleCheck.Invalid)?.problem
    private fun rule(draft: RuleDraft) = (draft.check(id, countries) as RuleCheck.Valid).rule

    @Test
    fun aPrefixIsDigitsWithAnOptionalPlus() {
        assertEquals(RuleProblem.PrefixEmpty, problem(RuleDraft(prefix = " ")))
        assertEquals(RuleProblem.PrefixNotANumber, problem(RuleDraft(prefix = "+")))
        assertEquals(RuleProblem.PrefixNotANumber, problem(RuleDraft(prefix = "abc")))
        assertEquals(RuleProblem.PrefixNotANumber, problem(RuleDraft(prefix = "1+900")))
        assertEquals(RuleMatch.Prefix("+1 (900)"), rule(RuleDraft(prefix = " +1 (900) ")).match)
    }

    @Test
    fun aPatternIsCheckedBeforeItCanBeSaved() {
        val draft = RuleDraft(match = MatchKind.Pattern)
        listOf(
            " " to RuleProblem.PatternEmpty,
            "*" to RuleProblem.PatternNoDigit,
            "1+900" to RuleProblem.PatternPlus,
            "(900)*" to RuleProblem.PatternCharacter,
            "[9-1]" to RuleProblem.PatternSet,
            "1".repeat(101) to RuleProblem.PatternTooLong,
            List(9) { "1" }.joinToString("|") to RuleProblem.PatternTooManyChoices,
        ).forEach { (typed, expected) -> assertEquals(typed, expected, problem(draft.copy(pattern = typed))) }
        val valid = rule(draft.copy(pattern = " +1 900 * | +1 976 * "))
        assertEquals(RuleMatch.Pattern("+1 900 * | +1 976 *"), valid.match)
    }

    @Test
    fun aCountryIsFoundByNameOrCode() {
        val draft = RuleDraft(match = MatchKind.Country)
        assertEquals(RuleProblem.CountryEmpty, problem(draft))
        assertEquals(RuleProblem.CountryUnknown, problem(draft.copy(country = "Atlantis")))
        assertEquals(RuleMatch.Country(RegionCode("FR")), rule(draft.copy(country = "france")).match)
        assertEquals(RuleMatch.Country(RegionCode("DE")), rule(draft.copy(country = "de")).match)
    }

    @Test
    fun aCountryIsFoundByItsNameInTheUsersLanguage() {
        assertEquals(RegionCode("DE"), Countries(Locale.GERMANY).find("Deutschland"))
        assertEquals(RegionCode("DE"), Countries(Locale.GERMANY).find("Germany"))
    }

    @Test
    fun countriesThatShareACallingCodeAreRefused() {
        assertTrue(countries.canMatch(RegionCode("GB")))
        // The +1 countries are told apart by area code, and Russia and Kazakhstan after +7.
        listOf("US", "CA", "JM", "RU", "KZ").forEach { assertTrue(it, countries.canMatch(RegionCode(it))) }
        // Guernsey's numbers count for no country of their own.
        assertFalse(countries.canMatch(RegionCode("GG")))
        val draft = RuleDraft(match = MatchKind.Country, country = "Guernsey")
        assertEquals(RuleProblem.CountryShared, problem(draft))
    }

    @Test
    fun ownHoursNeedTwoDifferentTimes() {
        val noon = LocalTime.NOON
        val draft = RuleDraft(schedule = ScheduleKind.Custom, from = noon, to = noon)
        assertEquals(RuleProblem.SameTimes, problem(draft))
        val valid = rule(draft.copy(to = noon.plusHours(1)))
        assertEquals(RuleSchedule.Custom(TimeWindow(noon, noon.plusHours(1))), valid.schedule)
    }

    @Test
    fun hiddenFieldsDoNotMakeARuleInvalid() {
        assertNull(problem(RuleDraft(match = MatchKind.NotInContacts, prefix = "", country = "nowhere")))
    }

    @Test
    fun aSavedRuleComesBackFromItsDraft() {
        val ownHours = RuleSchedule.Custom(TimeWindow(LocalTime.of(1, 0), LocalTime.of(2, 30)))
        val saved = listOf(
            CallRule(id, RuleMatch.Prefix("+44"), RuleAction.Silence, RuleSchedule.Nights),
            CallRule(id, RuleMatch.Pattern("+44 7[4-5]*"), RuleAction.Block),
            CallRule(id, RuleMatch.Country(RegionCode("FR")), RuleAction.TakeMessage, RuleSchedule.WorkHours),
            CallRule(id, RuleMatch.Repeat(Duration.ofMinutes(9)), RuleAction.Allow),
            CallRule(id, RuleMatch.NotInContacts, RuleAction.Screen, ownHours),
        )
        saved.forEach { assertEquals(it, rule(draftOf(it, countries))) }
    }
}
