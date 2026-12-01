// Where several recording choices apply to one call, the strictest wins.

package dev.smartdialer.domain.recording

import dev.smartdialer.model.ConsentAction
import dev.smartdialer.model.ConsentRule
import dev.smartdialer.model.NoticeOccasion
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.RecordingRuleSettings
import dev.smartdialer.model.RegionCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private val ONE = ConsentRule.One
private val ALL = ConsentRule.All
private val MIXED = ConsentRule.Mixed
private val UNKNOWN = ConsentRule.Unknown

private val QUIET = ConsentAction.Quiet
private val ANNOUNCE = ConsentAction.Announce
private val OFF = ConsentAction.Off

class StrictestChoiceTest {
    private val policy = LocationConsentPolicy()

    /** Every choice there is, as the columns of [table] are ordered. */
    private val choices = listOf(QUIET, ANNOUNCE, OFF).flatMap { one ->
        listOf(ANNOUNCE, OFF).flatMap { everyone ->
            listOf(ANNOUNCE, OFF).map { unknown -> RecordingRuleSettings(one, everyone, unknown) }
        }
    }

    private class Row(val levels: Set<ConsentRule>, val recording: String, val assistant: String = recording)

    /*
     * Q records without a notice, A gives a notice first, O does not record. The three groups are the
     * one-party choice Q, A and O. Within a group, the choices for everyone and unknown are
     * AA, AO, OA and OO.
     */
    private val table = listOf(
        Row(setOf(ONE), "QQQQ AAAA OOOO", assistant = "AAAA AAAA OOOO"),
        Row(setOf(ALL), "AAOO AAOO AAOO"),
        Row(setOf(UNKNOWN), "AOAO AOAO AOAO"),
        Row(setOf(ONE, ALL), "AAOO AAOO OOOO"),
        Row(setOf(ONE, UNKNOWN), "AOAO AOAO OOOO"),
        Row(setOf(ALL, UNKNOWN), "AOOO AOOO AOOO"),
        Row(setOf(ONE, ALL, UNKNOWN), "AOOO AOOO OOOO"),
    )

    /** Where a side can come from. */
    private enum class Source { Place, PhoneRegion, Number, ContactRegion }

    private fun region(rule: ConsentRule) = RegionCode(
        when (rule) {
            ConsentRule.One -> "US-OR"
            ConsentRule.All -> "US-CA"
            ConsentRule.Mixed -> "US-MI"
            ConsentRule.Unknown -> "ZZ"
        },
    )

    private fun number(rule: ConsentRule) = PhoneNumber(
        when (rule) {
            ConsentRule.One -> "+1 503 555 0107"
            ConsentRule.All -> "+1 415 555 0112"
            ConsentRule.Mixed -> "+1 313 555 0100"
            ConsentRule.Unknown -> "555"
        },
    )

    private fun input(sides: Map<Source, ConsentRule>) = ConsentInput(
        others = listOf(
            RemoteParty(
                Party.Known(number(sides.getValue(Source.Number))),
                Reading.Value(region(sides.getValue(Source.ContactRegion))),
            ),
        ),
        whereabouts = Reading.Value(
            Whereabouts(
                listOf(Place(PlaceId("here"), "Here", region = region(sides.getValue(Source.Place)))),
                region(sides.getValue(Source.PhoneRegion)),
            ),
        ),
        settings = Reading.Value(RecordingRuleSettings()),
        emergency = false,
        canSpeakNotice = true,
    )

    /** Every way to spread [levels] over the sources, with each level on at least one of them. */
    private fun spreads(levels: Set<ConsentRule>): List<Map<Source, ConsentRule>> =
        Source.entries.fold(listOf(emptyMap<Source, ConsentRule>())) { done, source ->
            done.flatMap { spread -> levels.map { spread + (source to it) } }
        }.filter { it.values.toSet() == levels }

    private fun action(letter: Char) = when (letter) {
        'Q' -> QUIET
        'A' -> ANNOUNCE
        else -> OFF
    }

    private fun reason(levels: Set<ConsentRule>, chosen: RecordingRuleSettings) = when {
        (ALL in levels || MIXED in levels) && chosen.everyone == OFF -> ConsentReason.SomeoneNeedsEveryone
        UNKNOWN in levels && chosen.unknown == OFF -> ConsentReason.SomeoneUnknown
        levels == setOf(ONE) -> ConsentReason.EveryoneOneParty
        else -> ConsentReason.SomeoneOneParty
    }

    @Test
    fun theTableCoversEveryCombinationOfLevels() {
        assertEquals(7, table.map { it.levels }.toSet().size)
        assertEquals(12, choices.toSet().size)
        for (row in table) {
            assertEquals(12, row.recording.count { it != ' ' })
            assertEquals(12, row.assistant.count { it != ' ' })
        }
    }

    @Test
    fun theStrictestApplicableChoiceWinsOnEveryOccasion() {
        for (row in table) {
            // Disputed regions go by the choice for everyone.
            val variants = listOfNotNull(
                row.levels,
                if (ALL in row.levels) row.levels - ALL + MIXED else null,
            )
            for (levels in variants) {
                for (spread in spreads(levels)) {
                    for (occasion in NoticeOccasion.entries) {
                        val expected = if (occasion == NoticeOccasion.Recording) row.recording else row.assistant
                        expected.filter { it != ' ' }.forEachIndexed { column, letter ->
                            check(spread, choices[column], occasion, action(letter))
                        }
                    }
                }
            }
        }
    }

    private fun check(
        spread: Map<Source, ConsentRule>,
        chosen: RecordingRuleSettings,
        occasion: NoticeOccasion,
        expected: ConsentAction,
    ) {
        val levels = spread.values.toSet()
        val context = "$spread $chosen $occasion"
        val input = input(spread).copy(settings = Reading.Value(chosen), occasion = occasion)
        val decision = policy.evaluate(input)
        assertEquals(context, levels, decision.sides.map { it.rule }.toSet())
        assertEquals(context, expected, decision.action)
        if (expected == OFF) assertEquals(context, reason(levels, chosen), decision.reason)

        val mute = policy.evaluate(input.copy(canSpeakNotice = false))
        assertEquals(context, if (expected == QUIET) QUIET else OFF, mute.action)
        if (expected == ANNOUNCE) assertEquals(context, ConsentReason.CannotSpeakNotice, mute.reason)
    }

    @Test
    fun treatingARegionAsStricterNeverLoosens() {
        for (row in table) {
            for (spread in spreads(row.levels)) {
                val regions = spread.values.map(::region).toSet().toList()
                for (chosen in choices) {
                    for (occasion in NoticeOccasion.entries) {
                        val base = input(spread).copy(settings = Reading.Value(chosen), occasion = occasion)
                        val before = policy.evaluate(base).action
                        for (bits in 1 until (1 shl regions.size)) {
                            val stricter = regions.filterIndexed { index, _ -> bits shr index and 1 == 1 }.toSet()
                            val tightened = chosen.copy(stricterRegions = stricter)
                            val after = policy.evaluate(base.copy(settings = Reading.Value(tightened))).action
                            assertTrue("$spread $chosen $occasion $stricter: $before, $after", after >= before)
                        }
                    }
                }
            }
        }
    }

    @Test
    fun anotherPossiblePlaceNeverTakesAwayWhatANumberSays() {
        fun place(code: String) = Place(PlaceId(code), code, region = RegionCode(code))
        val settings = RecordingRuleSettings(everyone = OFF)
        val here = listOf(place("US-TX"), place("GB"))
        val decision = policy.evaluate(
            ConsentInput(
                listOf(RemoteParty(Party.Known(PhoneNumber("(415) 555-0112")), Reading.Value(null))),
                Reading.Value(Whereabouts(here)),
                Reading.Value(settings),
                emergency = false,
                canSpeakNotice = true,
            ),
        )
        assertEquals(OFF, decision.action)
        assertEquals(ConsentReason.SomeoneNeedsEveryone, decision.reason)
        assertTrue(decision.sides.any { it.region == RegionCode("US-CA") })
        assertTrue(decision.sides.any { it.region == null })
    }
}
