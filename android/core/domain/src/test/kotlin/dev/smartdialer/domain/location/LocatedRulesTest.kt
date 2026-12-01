package dev.smartdialer.domain.location

import dev.smartdialer.domain.recording.ConsentInput
import dev.smartdialer.domain.recording.ConsentReason
import dev.smartdialer.domain.recording.LocationConsentPolicy
import dev.smartdialer.domain.recording.Reading
import dev.smartdialer.domain.recording.RemoteParty
import dev.smartdialer.domain.recording.Whereabouts
import dev.smartdialer.model.ConsentAction
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.RecordingRuleSettings
import dev.smartdialer.model.RegionCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocatedRulesTest {
    private val policy = LocationConsentPolicy()

    private fun place(region: String?, never: Boolean = false) = Place(
        PlaceId("$region $never"),
        "$region",
        region = region?.let(::RegionCode),
        neverRecord = never,
    )

    private val texas = place("US-TX")

    private fun input(
        number: String = "(503) 555-0107",
        settings: RecordingRuleSettings = RecordingRuleSettings(),
        canSpeak: Boolean = true,
    ) = ConsentInput(
        listOf(RemoteParty(Party.Known(PhoneNumber(number)), Reading.Value(null))),
        Reading.Value(Whereabouts()),
        Reading.Value(settings),
        emergency = false,
        canSpeakNotice = canSpeak,
    )

    private fun action(input: ConsentInput) = policy.evaluate(input).action

    private fun guess(country: String) = RegionGuess(RegionCode(country), GuessSource.MobileNetwork)

    @Test
    fun aCertainOnePartyPlaceKeepsTheUsersChoice() {
        val here = PlaceResolution.Certain(listOf(texas))
        assertEquals(ConsentAction.Quiet, action(input().located(here)))
        assertEquals(ConsentAction.Quiet, action(input().located(here, guess("US"))))
    }

    @Test
    fun notKnowingNeedsANoticeAtLeast() {
        val results = listOf(
            PlaceResolution.Certain(emptyList()),
            PlaceResolution.Uncertain(emptyList(), listOf(texas)),
            PlaceResolution.Uncertain(listOf(texas), listOf(place("US-OR"))),
            PlaceResolution.Unavailable(LocationProblem.PermissionDenied, listOf(texas)),
            PlaceResolution.Unavailable(LocationProblem.NoFix),
        )
        for (result in results) {
            assertEquals("$result", ConsentAction.Announce, action(input().located(result)))
            assertEquals("$result", ConsentAction.Off, action(input(canSpeak = false).located(result)))
        }
    }

    @Test
    fun aPlaceWithoutARegionIsNotKnowing() {
        val settings = RecordingRuleSettings(everyone = ConsentAction.Off)
        val here = PlaceResolution.Certain(listOf(place(null)))
        assertEquals(ConsentAction.Off, action(input("(415) 555-0112", settings).located(here)))
    }

    @Test
    fun aPlaceThatCannotBeRuledOutStillStopsRecording() {
        val never = place("US-TX", never = true)
        val maybe = policy.evaluate(input().located(PlaceResolution.Uncertain(emptyList(), listOf(never))))
        assertEquals(ConsentReason.NeverRecordPlace(never), maybe.reason)
        val lost = PlaceResolution.Unavailable(LocationProblem.NoFix, listOf(texas, never))
        assertEquals(ConsentAction.Off, action(input().located(lost)))
        val abroad = PlaceResolution.Unavailable(LocationProblem.NoFix, listOf(place("AU")))
        assertEquals(ConsentAction.Off, action(input().located(abroad)))
    }

    @Test
    fun aGuessOnlyTightens() {
        val here = PlaceResolution.Certain(listOf(texas))
        assertEquals(ConsentAction.Off, action(input().located(here, guess("AU"))))
        assertEquals(ConsentAction.Announce, action(input().located(here, guess("DE"))))
        // A one-party country elsewhere does not settle an unknown whereabouts.
        assertEquals(
            ConsentAction.Announce,
            action(input().located(PlaceResolution.Certain(emptyList()), guess("GB"))),
        )
        val kept = input().located(PlaceResolution.Certain(emptyList()), guess("GB"))
        assertTrue((kept.whereabouts as Reading.Value).value.places.contains(UNKNOWN_WHEREABOUTS))
    }

    @Test
    fun unreadableThingsStayUnreadable() {
        val unreadable = PlaceResolution.Unavailable(LocationProblem.PlacesUnreadable)
        assertEquals(Reading.Unreadable, input().located(unreadable).whereabouts)
        val already = input().copy(whereabouts = Reading.Unreadable)
        assertEquals(already, already.located(PlaceResolution.Certain(listOf(texas))))
        val noSettings = input().copy(settings = Reading.Unreadable)
        assertEquals(ConsentAction.Off, action(noSettings.located(PlaceResolution.Certain(emptyList()))))
    }

    @Test
    fun knowingLessIsNeverLooser() {
        val places = listOf(texas, place("US-CA"), place("DE"), place("AU"), place(null), place("US-NY", never = true))
        // Every combination of the places.
        val subsets = (0 until (1 shl places.size)).map { bits ->
            places.filterIndexed { index, _ -> bits shr index and 1 == 1 }
        }
        val numbers = listOf(
            "(503) 555-0107",
            "(415) 555-0112",
            "+49 30 5550100",
            "011 49 30 5550100",
            "61 4 5550 1000",
            "555",
            "",
        )
        val choices = listOf(ConsentAction.Quiet, ConsentAction.Announce, ConsentAction.Off)
        val noticed = choices - ConsentAction.Quiet
        val settings = choices.flatMap { one ->
            noticed.flatMap { all -> noticed.map { RecordingRuleSettings(one, all, it) } }
        } + RecordingRuleSettings(stricterRegions = setOf(RegionCode("US-OR")), everyone = ConsentAction.Off)
        val guesses = listOf(null, guess("US"), guess("GB"), guess("DE"))

        // Ordered from loosest to strictest.
        fun strictness(input: ConsentInput) = choices.indexOf(action(input))

        for (number in numbers) {
            for (setting in settings) {
                for (canSpeak in listOf(true, false)) {
                    val base = input(number, setting, canSpeak)
                    val lost = PlaceResolution.Unavailable(LocationProblem.NoFix, places)
                    val atLeast = strictness(base.located(lost))
                    for (at in subsets) {
                        val certain = strictness(base.located(PlaceResolution.Certain(at)))
                        val unsure = PlaceResolution.Uncertain(emptyList(), at)
                        val context = "$number $setting $canSpeak $at"
                        assertTrue(context, atLeast >= certain)
                        if (at.isEmpty()) continue
                        assertTrue(context, strictness(base.located(unsure)) >= certain)
                        for (guess in guesses) {
                            val guessed = strictness(base.located(PlaceResolution.Certain(at), guess))
                            assertTrue("$context $guess", guessed >= certain)
                        }
                    }
                }
            }
        }
    }
}
