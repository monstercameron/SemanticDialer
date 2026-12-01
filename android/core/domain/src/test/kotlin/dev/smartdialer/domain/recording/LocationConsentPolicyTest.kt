package dev.smartdialer.domain.recording

import dev.smartdialer.model.ConsentAction
import dev.smartdialer.model.ConsentBasis
import dev.smartdialer.model.ConsentRule
import dev.smartdialer.model.NoticeOccasion
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.RecordingRuleSettings
import dev.smartdialer.model.RegionCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private const val OREGON = "(503) 555-0107"
private const val CALIFORNIA = "(415) 555-0112"

class LocationConsentPolicyTest {
    private val policy = LocationConsentPolicy()

    private fun place(region: String?, never: Boolean = false, id: String = "test") =
        Place(PlaceId(id), id, region = region?.let(::RegionCode), neverRecord = never)

    private fun other(number: String?, set: String? = null) = RemoteParty(
        if (number == null) Party.Hidden else Party.Known(PhoneNumber(number)),
        Reading.Value(set?.let(::RegionCode)),
    )

    private fun input(
        here: String? = "US-TX",
        number: String? = OREGON,
        set: String? = null,
        settings: RecordingRuleSettings = RecordingRuleSettings(),
        canSpeak: Boolean = true,
        occasion: NoticeOccasion = NoticeOccasion.Recording,
        places: List<Place> = listOf(place(here)),
        others: List<RemoteParty> = listOf(other(number, set)),
    ) = ConsentInput(
        others,
        Reading.Value(Whereabouts(places)),
        Reading.Value(settings),
        emergency = false,
        canSpeakNotice = canSpeak,
        occasion = occasion,
    )

    private fun evaluate(input: ConsentInput) = policy.evaluate(input)

    @Test
    fun theTableHasEveryRegion() {
        val counts = RecordingRegions.all.groupingBy { it.rule }.eachCount()
        assertEquals(63, RecordingRegions.all.size)
        assertEquals(63, RecordingRegions.all.map { it.code }.toSet().size)
        assertEquals(39, counts[ConsentRule.One])
        assertEquals(12, counts[ConsentRule.All])
        assertEquals(7, counts[ConsentRule.Mixed])
        assertEquals(5, counts[ConsentRule.Unknown])
    }

    @Test
    fun theStrictestSideDecides() {
        data class Row(
            val here: String?,
            val number: String?,
            val set: String?,
            val level: ConsentRule,
            val action: ConsentAction,
        )
        val one = ConsentRule.One
        val all = ConsentRule.All
        val unknown = ConsentRule.Unknown
        val quiet = ConsentAction.Quiet
        val announce = ConsentAction.Announce
        val off = ConsentAction.Off
        val table = listOf(
            Row("US-TX", OREGON, null, one, quiet),
            Row("US-TX", "+1 (503) 555-0107", null, one, quiet),
            Row("US-TX", "1-503-555-0107", null, one, quiet),
            Row("US-TX", CALIFORNIA, null, all, announce),
            Row("US-WA", OREGON, null, all, announce),
            // Disputed counts as everyone.
            Row("US-MI", OREGON, null, all, announce),
            // A region set on the contact can only tighten.
            Row("US-TX", CALIFORNIA, "US-OR", all, announce),
            Row("US-TX", OREGON, "US-CA", all, announce),
            Row("US-TX", "555", "US-OR", unknown, announce),
            Row("US-TX", OREGON, "ZZ", unknown, announce),
            // Unknown anywhere is cautious; unknown never outranks everyone.
            Row("nowhere", OREGON, null, unknown, announce),
            Row(null, OREGON, null, unknown, announce),
            Row("US-TX", null, null, unknown, announce),
            Row("US-TX", "503-5550", null, unknown, announce),
            Row("US-TX", "", null, unknown, announce),
            Row("US-TX", "+503 2555 0107", null, unknown, announce),
            // Where the user is not known, a number needs its country code to say anything.
            Row(null, CALIFORNIA, null, unknown, announce),
            Row(null, "+1 415 555 0112", null, all, announce),
            Row("GB", OREGON, null, unknown, announce),
            // Australia, from any side and in any spelling.
            Row("AU", OREGON, null, all, off),
            Row("AU-NSW", OREGON, null, unknown, off),
            Row("US-TX", OREGON, "AU", all, off),
            Row("US-TX", OREGON, "au", unknown, off),
            Row("US-TX", OREGON, "CX", unknown, off),
            Row("US-TX", "+61 412 345 678", null, all, off),
            Row("US-TX", "0061 412 345 678", null, all, off),
            Row("US-TX", "011 61 412 345 678", null, all, off),
            Row("US-CA", "+61412345678", "US-OR", all, off),
        )
        for (row in table) {
            val decision = evaluate(input(row.here, row.number, row.set))
            assertEquals(row.toString(), row.level to row.action, decision.level to decision.action)
        }
    }

    @Test
    fun numberGuesses() {
        val table = mapOf(
            "+503 2555 0107" to null,
            "+353 1 555 0100" to "IE",
            "+61 412 345 678" to "AU",
            "+1 (503) 555-0107" to "US-OR",
            "1-503-555-0107" to "US-OR",
            "503-5550" to null,
            "" to null,
        )
        for ((number, region) in table) assertGuess(region, number, "US-TX")
    }

    private fun assertGuess(expected: String?, number: String, vararg yours: String?) {
        val regions = yours.map { it?.let(::RegionCode) }
        assertEquals(
            "$number from $regions",
            expected?.let(::RegionCode),
            RecordingRegions.guessFromNumber(number, regions),
        )
    }

    @Test
    fun aBareNumberIsNorthAmericanOnlyForAUserWhoIs() {
        for (number in listOf(OREGON, "1-503-555-0107")) {
            for (home in listOf("US-TX", "US", "CA", "PR", "JM", "us-tx")) assertGuess("US-OR", number, home)
            for (elsewhere in listOf("GB", "DE", "AU", "MX", "nowhere", null)) assertGuess(null, number, elsewhere)
            assertGuess(null, number)
            assertGuess(null, number, "US-TX", "GB")
            assertGuess(null, number, "US-TX", null)
            assertGuess("US-OR", number, "US-TX", "CA")
        }
    }

    @Test
    fun aCountryCodeSpeaksForItselfAnywhere() {
        for (home in listOf("US-TX", "GB", "AU", null)) {
            assertGuess("US-OR", "+1 503 555 0107", home)
            assertGuess("US-OR", "00 1 503 555 0107", home)
            assertGuess("IE", "+353 1 555 0100", home)
            assertGuess("IE", "00 353 1 555 0100", home)
        }
    }

    @Test
    fun nationalInternationalPrefixesCountOnlyWhereTheyAreDialled() {
        assertGuess("IE", "011 353 1 555 0100", "US-TX")
        assertGuess("US-OR", "011 1 503 555 0107", "US-TX")
        for (home in listOf("GB", null)) {
            assertGuess(null, "011 353 1 555 0100", home)
            assertGuess(null, "011 1 503 555 0107", home)
            assertGuess(null, "0011 353 1 555 0100", home)
        }
        assertGuess("IE", "0011 353 1 555 0100", "AU")
        assertGuess("IE", "0011 353 1 555 0100", "AU-NSW")
        assertGuess("US-OR", "0011 1 503 555 0107", "AU")
    }

    private val australian = listOf(
        "+61 412 345 678",
        "+61 (0) 412 345 678",
        "0061 412 345 678",
        "011 61 412 345 678",
        "0011 61 412 345 678",
        "+0011 61 412 345 678",
        "+672 3 22000",
        "00 672 3 22000",
        "011 672 3 22000",
        "0011 672 3 22000",
        "＋６１ 412 345 678",
    )

    @Test
    fun australiaIsRecognisedFromAnywhere() {
        for (number in australian) {
            for (home in listOf("US-TX", "GB", "AU", null)) assertGuess("AU", number, home)
        }
    }

    @Test
    fun bareDigitsStartingSixtyOneAreAustralianOutsideNorthAmerica() {
        for (home in listOf("GB", "AU", "BR", null)) assertGuess("AU", "61 412 345 678", home)
        assertGuess("AU", "61 412 345 678")
        assertGuess("AU", "61 412 345 678", "US-TX", null)
        assertGuess(null, "61 412 345 678", "US-TX")
        // Not the length of an Australian number.
        assertGuess(null, "61 412 345 67", "GB")
        assertGuess(null, "61 412 345 6789", "GB")
    }

    @Test
    fun noAustralianNumberIsEverRecorded() {
        for (home in listOf("US-TX", "GB", null)) {
            for (number in australian) {
                val decision = evaluate(input(home, number))
                assertEquals("$number from $home", ConsentAction.Off, decision.action)
                assertEquals(ConsentReason.RecordingOffRegion(RegionCode("AU")), decision.reason)
            }
        }
        assertEquals(ConsentAction.Off, evaluate(input("GB", "61412345678")).action)
    }

    @Test
    fun aNationalAustralianNumberIsAustralianWhereverTheUserMayBeInAustralia() {
        val numbers = listOf("0412 345 678", "(02) 9374 4000", "03 9650 1234", "07 3000 1234", "08 9200 1234")
        for (number in numbers) {
            for (home in listOf(null, "AU", "AU-NSW")) assertGuess("AU", number, home)
            assertGuess("AU", number)
            assertGuess("AU", number, "US-TX", null)
            assertGuess("AU", number, "GB", null)
            // Somewhere else known, it is that country's own number, whose rules are the user's.
            for (home in listOf("US-TX", "GB", "FR")) assertGuess(null, number, home)
            val decision = evaluate(input(null, number))
            assertEquals(number, ConsentAction.Off, decision.action)
            assertEquals(number, ConsentReason.RecordingOffRegion(RegionCode("AU")), decision.reason)
        }
        // Not a fixed or mobile number there: another opening digit, or another length.
        for (number in listOf("0112 345 678", "0512 345 678", "0912 345 678", "0412 345 67", "0412 345 6789")) {
            assertGuess(null, number, null)
        }
    }

    @Test
    fun aBareNumberAbroadIsNeverRecordedSilently() {
        for (home in listOf("GB", "IE", "IT", "IN", null)) {
            val decision = evaluate(input(home, OREGON))
            assertEquals(home, ConsentAction.Announce, decision.action)
            // India's own entry is disputed, which outranks the number that says nothing there.
            val level = if (home == "IN") ConsentRule.All else ConsentRule.Unknown
            assertEquals(home, level, decision.level)
        }
    }

    @Test
    fun everySideIsListed() {
        val decision = evaluate(input(set = "US-CA"))
        assertEquals(
            listOf(ConsentBasis.YourPlace, ConsentBasis.TheirNumber, ConsentBasis.TheirSetRegion),
            decision.sides.map { it.basis },
        )
    }

    @Test
    fun everyoneOnTheCallCounts() {
        assertEquals(ConsentAction.Quiet, evaluate(input(others = listOf(other(OREGON), other(OREGON)))).action)
        val strict = evaluate(input(others = listOf(other(OREGON), other(CALIFORNIA))))
        assertEquals(ConsentAction.Announce, strict.action)
        val australian = evaluate(input(others = listOf(other(OREGON), other("+61 412 345 678"))))
        assertEquals(ConsentAction.Off, australian.action)
        assertEquals(ConsentRule.Unknown, evaluate(input(others = emptyList())).level)
    }

    @Test
    fun overlappingPlacesAllCount() {
        val places = listOf(place("US-TX", id = "a"), place("US-WA", id = "b"))
        assertEquals(ConsentRule.All, evaluate(input(places = places)).level)
        val never = listOf(place("US-TX", id = "a"), place("US-TX", never = true, id = "gym"))
        val decision = evaluate(input(places = never))
        assertEquals(ConsentAction.Off, decision.action)
        assertEquals(ConsentReason.NeverRecordPlace(never[1]), decision.reason)
    }

    @Test
    fun theRegionThePhoneIsInTightensToo() {
        val here = Whereabouts(listOf(place("US-TX")), RegionCode("AU"))
        assertEquals(ConsentAction.Off, evaluate(input().copy(whereabouts = Reading.Value(here))).action)
        val nowhere = input().copy(whereabouts = Reading.Value(Whereabouts()))
        assertEquals(ConsentRule.Unknown, evaluate(nowhere).level)
    }

    @Test
    fun theUserCanOnlyMakeARegionStricter() {
        val stricter = RecordingRuleSettings(stricterRegions = setOf(RegionCode("US-OR")))
        assertEquals(ConsentAction.Announce, evaluate(input(settings = stricter)).action)
    }

    @Test
    fun theChoicesApplyAndDoNotRecordStaysAvailable() {
        val never = RecordingRuleSettings(ConsentAction.Off, ConsentAction.Off, ConsentAction.Off)
        for (number in listOf(OREGON, CALIFORNIA, "555")) {
            assertEquals(ConsentAction.Off, evaluate(input(number = number, settings = never)).action)
        }
        assertThrows(IllegalArgumentException::class.java) { RecordingRuleSettings(everyone = ConsentAction.Quiet) }
        assertThrows(IllegalArgumentException::class.java) { RecordingRuleSettings(unknown = ConsentAction.Quiet) }
    }

    @Test
    fun theNoticeCapabilityIsUnprovenUnlessSaid() {
        val unsaid = ConsentInput(
            listOf(other(CALIFORNIA)),
            Reading.Value(Whereabouts(listOf(place("US-TX")))),
            Reading.Value(RecordingRuleSettings()),
            emergency = false,
        )
        assertEquals(false, unsaid.canSpeakNotice)
        assertEquals(ConsentReason.CannotSpeakNotice, evaluate(unsaid).reason)
    }

    @Test
    fun aPhoneThatCannotSpeakDoesNotRecordWhereANoticeIsNeeded() {
        for (number in listOf(CALIFORNIA, "555")) {
            val decision = evaluate(input(number = number, canSpeak = false))
            assertEquals(ConsentAction.Off, decision.action)
            assertEquals(ConsentReason.CannotSpeakNotice, decision.reason)
        }
        assertEquals(ConsentAction.Quiet, evaluate(input(canSpeak = false)).action)
        val chosen = RecordingRuleSettings(oneParty = ConsentAction.Announce)
        assertEquals(ConsentAction.Off, evaluate(input(canSpeak = false, settings = chosen)).action)
    }

    @Test
    fun theAssistantAlwaysGivesTheNotice() {
        for (occasion in listOf(NoticeOccasion.Screening, NoticeOccasion.TakingMessage)) {
            assertEquals(ConsentAction.Announce, evaluate(input(occasion = occasion)).action)
            assertEquals(ConsentAction.Off, evaluate(input(occasion = occasion, canSpeak = false)).action)
            val off = RecordingRuleSettings(oneParty = ConsentAction.Off)
            assertEquals(ConsentAction.Off, evaluate(input(occasion = occasion, settings = off)).action)
        }
    }

    @Test
    fun anythingUnreadableMeansNoRecording() {
        val unreadable = listOf(
            input().copy(settings = Reading.Unreadable),
            input().copy(whereabouts = Reading.Unreadable),
            input(others = listOf(other(OREGON), RemoteParty(Party.Hidden, Reading.Unreadable))),
        )
        for (input in unreadable) {
            val decision = evaluate(input)
            assertEquals(ConsentAction.Off, decision.action)
            assertEquals(ConsentReason.Unreadable, decision.reason)
        }
    }

    @Test
    fun emergencyCallsAreNeverRecorded() {
        val decision = evaluate(input().copy(emergency = true))
        assertEquals(ConsentAction.Off, decision.action)
        assertEquals(ConsentReason.EmergencyCall, decision.reason)
    }

    @Test
    fun noTightenedInputEverGoesWithoutANotice() {
        val regions = RecordingRegions.all.map { it.code.value } + listOf(null, "ZZ")
        for (here in regions) {
            val decision = evaluate(input(here = here))
            if (decision.action == ConsentAction.Quiet) {
                assertTrue(here.orEmpty(), decision.sides.all { it.rule == ConsentRule.One })
            }
        }
    }
}
