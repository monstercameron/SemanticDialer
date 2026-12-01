// Pins the numbering data behind the region guess. A failure after new data is extracted is a change
// to review, not a number to update without looking. Information only, not legal advice.

package dev.smartdialer.domain.recording

import dev.smartdialer.model.ConsentAction
import dev.smartdialer.model.ConsentRule
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.RecordingRuleSettings
import dev.smartdialer.model.RegionCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Each state's number of area codes, and one of them. */
private val STATES = """
    AK 1 907, AL 7 205, AR 4 501, AZ 5 602, CA 41 415, CO 6 303, CT 4 203, DC 2 202, DE 1 302, FL 23 305,
    GA 10 404, HI 1 808, IA 5 515, ID 2 208, IL 17 312, IN 8 317, KS 4 316, KY 5 502, LA 6 504, MA 9 617,
    MD 6 410, ME 1 207, MI 13 313, MN 8 612, MO 9 314, MS 5 601, MT 1 406, NC 10 919, ND 1 701, NE 3 402,
    NH 1 603, NJ 10 973, NM 2 505, NV 3 702, NY 23 212, OH 15 614, OK 5 405, OR 4 503, PA 15 215, RI 1 401,
    SC 6 803, SD 1 605, TN 8 615, TX 29 512, UT 3 801, VA 10 804, VT 1 802, WA 6 206, WI 8 414, WV 2 304,
    WY 1 307
"""

/** Each province's number of area codes, and one of them. `CA` alone is shared between provinces. */
private val PROVINCES = """
    CA-AB 5 403, CA-BC 6 604, CA-MB 3 204, CA-NB 2 506, CA-NL 2 709, CA-ON 19 416, CA-QC 12 514,
    CA-SK 3 306, CA 3 902
"""

/** The rest of calling code 1: none of these is a state, and none has recording rules. */
private val ELSEWHERE = mapOf(
    "AG" to "268", "AI" to "264", "AS" to "684", "BB" to "246", "BM" to "441", "BS" to "242", "DM" to "767",
    "DO" to "809 829 849", "GD" to "473", "GU" to "671", "JM" to "658 876", "KN" to "869", "KY" to "345",
    "LC" to "758", "MP" to "670", "MS" to "664", "PR" to "787 939", "SX" to "721", "TC" to "649", "TT" to "868",
    "VC" to "784", "VG" to "284", "VI" to "340",
)

/** Placed by the official report in a one-party state, which waits for the owner. */
private val AWAITING_OWNER = placed("436 OH, 457 LA, 465 NY, 471 MS, 483 AL, 621 TX, 624 NY, 729 TN, 924 MN")

/** Placed by the official report in a state where more than one party's consent is asked. */
private val STRICTLY_PLACED = placed("357 CA, 679 MI, 728 FL, 738 CA, 837 CA, 861 IL")

/** Area codes with their states, as a map to region codes. */
private fun placed(text: String): Map<String, String> =
    text.split(", ").associate { it.substringBefore(' ') to "US-" + it.substringAfter(' ') }

class NumberPlanTest {
    private data class Row(val region: String, val count: Int, val sample: String)

    private fun rows(text: String, prefix: String) = text.split(',').map {
        val (region, count, sample) = it.trim().split(' ')
        Row(prefix + region, count.toInt(), sample)
    }

    private val states = rows(STATES, "US-")
    private val provinces = rows(PROVINCES, "")
    private val areaCodes = RecordingRegions.areaCodes

    private fun guess(number: String, here: String? = "US-TX") =
        RecordingRegions.guessFromNumber(number, listOf(here?.let(::RegionCode)))?.value

    /** A call from Texas, where silent recording is chosen for one-party calls. */
    private fun decide(number: String) = LocationConsentPolicy().evaluate(
        ConsentInput(
            others = listOf(RemoteParty(Party.Known(PhoneNumber(number)), Reading.Value(null))),
            whereabouts = Reading.Value(
                Whereabouts(listOf(Place(PlaceId("here"), "Here", region = RegionCode("US-TX")))),
            ),
            settings = Reading.Value(RecordingRuleSettings(oneParty = ConsentAction.Quiet)),
            emergency = false,
            canSpeakNotice = true,
        ),
    )

    @Test
    fun theTableHasEveryAreaCodeOnce() {
        val listed = areaCodesByRegion.flatMap { (_, codes) -> codes.trim().split(' ') }
        assertEquals(454, listed.size)
        assertEquals(454, areaCodes.size)
        assertTrue(areaCodes.keys.all { Regex("[2-9]\\d\\d").matches(it) })
        val byCountry = areaCodes.values.groupingBy { it.substringBefore('-') }.eachCount()
        assertEquals(372, byCountry["US"])
        assertEquals(55, byCountry["CA"])
        assertEquals(27, areaCodes.size - 372 - 55)
        assertEquals(setOf("US", "CA") + ELSEWHERE.keys, RecordingRegions.northAmericanPlan)
    }

    @Test
    fun everyStateOfTheRulesHasItsAreaCodes() {
        val inRules = RecordingRegions.all.map { it.code.value }.filter { it.startsWith("US-") }.toSet()
        assertEquals(51, states.size)
        assertEquals(inRules, states.map { it.region }.toSet())
        for ((region, count, sample) in states) {
            assertEquals(region, count, areaCodes.values.count { it == region })
            assertEquals(sample, region, guess("+1 $sample 555 0100", here = null))
            assertEquals(sample, region, guess("($sample) 555-0100"))
        }
        // Every area code of the United States has a state.
        assertEquals(emptySet<String>(), areaCodes.filterValues { it == "US" }.keys)
        assertEquals(372, states.sumOf { it.count })
    }

    @Test
    fun everyAreaCodeIsJudgedAsItsOwnRegion() {
        for ((code, region) in areaCodes) {
            val expected = when {
                region.startsWith("CA-") -> "CA"
                code in AWAITING_OWNER -> "US"
                else -> region
            }
            assertEquals(code, expected, guess("+1${code}5550100"))
        }
    }

    @Test
    fun canadianNumbersAreCanadian() {
        assertEquals(55, provinces.sumOf { it.count })
        for ((region, count, sample) in provinces) {
            assertEquals(region, count, areaCodes.values.count { it == region })
            assertEquals(sample, region, areaCodes[sample])
            assertEquals(sample, "CA", guess("+1 $sample 555 0100"))
        }
        assertEquals("CA", guess("+1 867 555 0100"))
    }

    @Test
    fun theRestOfCallingCodeOneIsNeverAState() {
        for ((region, codes) in ELSEWHERE) {
            assertEquals(region, codes.split(' ').toSet(), areaCodes.filterValues { it == region }.keys)
            for (code in codes.split(' ')) {
                assertEquals(code, region, guess("+1 $code 555 0100"))
                val decision = decide("+1 $code 555 0100")
                assertEquals(code, ConsentRule.Unknown, decision.level)
                assertEquals(code, ConsentAction.Announce, decision.action)
            }
        }
    }

    @Test
    fun anUnassignedAreaCodeIsUnknown() {
        for (code in 0..999) {
            val text = code.toString().padStart(3, '0')
            if (text !in areaCodes) assertEquals(text, null, guess("+1 $text 555 0100"))
        }
        // Toll-free, premium, service and made-up codes.
        for (code in listOf("211", "500", "555", "600", "800", "888", "900", "911", "999")) {
            val decision = decide("+1 $code 555 0100")
            assertEquals(code, ConsentRule.Unknown, decision.level)
            assertEquals(code, ConsentAction.Announce, decision.action)
        }
    }

    @Test
    fun theOfficialReportPlacesWhatTheAndroidDataDidNot() {
        assertEquals(AWAITING_OWNER.keys + STRICTLY_PLACED.keys, officiallyPlacedAreaCodes)
        for ((code, region) in AWAITING_OWNER + STRICTLY_PLACED) assertEquals(code, region, areaCodes[code])
        // 728 shares Palm Beach County, Florida, with 561.
        assertEquals("US-FL", guess("+1 728 555 0100"))
        for ((code, region) in STRICTLY_PLACED) {
            assertEquals(code, region, guess("+1 $code 555 0100"))
            assertEquals(code, ConsentRule.All, decide("+1 $code 555 0100").level)
            assertEquals(code, ConsentAction.Announce, decide("+1 $code 555 0100").action)
        }
    }

    // Before the report the app did not know these, so they still get the notice.
    @Test
    fun aNewlyPlacedOnePartyAreaCodeStaysUnknownForNow() {
        for ((code, region) in AWAITING_OWNER) {
            assertEquals(code, ConsentRule.One, RecordingRegions.byCode(RegionCode(region))?.rule)
            assertEquals(code, "US", guess("+1 $code 555 0100"))
            assertEquals(code, ConsentRule.Unknown, decide("+1 $code 555 0100").level)
            assertEquals(code, ConsentAction.Announce, decide("+1 $code 555 0100").action)
        }
    }

    @Test
    fun anAreaCodeNotYetInServiceIsUnknown() {
        val notYet = official().substringAfter("\"notYetInService\"")
        val codes = Regex(""""(\d{3})":""").findAll(notYet).map { it.groupValues[1] }.toList()
        assertEquals(listOf("273", "451", "565", "568", "761", "851"), codes)
        for (code in codes) {
            assertEquals(code, null, guess("+1 $code 555 0100"))
            assertEquals(code, ConsentAction.Announce, decide("+1 $code 555 0100").action)
        }
    }

    @Test
    fun aNumberThatSaysNothingIsUnknown() {
        val numbers = listOf("", "555", "555 0100", "+", "+1", "+1 512", "+1 512 555 010", "+999 123 4567")
        for (number in numbers) {
            assertEquals(number, null, guess(number))
            assertEquals(number, ConsentRule.Unknown, decide(number).level)
        }
    }

    private fun official() = File("../../../data/numbering-nanpa.json").readText()

    @Test
    fun anExchangeAcrossABorderIsItsOwnState() {
        assertEquals(mapOf("201631" to "US-NY"), exchangeRegions)
        assertEquals("US-NY", guess("+1 201 631 0100"))
        assertEquals("US-NJ", guess("+1 201 632 0100"))
    }

    @Test
    fun aSharedCallingCodeIsReadByTheWholeNumber() {
        val table = mapOf(
            "+44 20 7946 0000" to "GB",
            "+44 (0) 20 7946 0000" to "GB",
            "+44 7400 123456" to "GB",
            "+44 1481 256789" to "GG",
            "+44 7781 123456" to "GG",
            "+44 1534 456789" to "JE",
            "+44 7797 712345" to "JE",
            "+44 1624 756789" to "IM",
            "+44 7924 123456" to "IM",
            "+39 06 1234 5678" to "IT",
            "+39 312 345 6789" to "IT",
            "+39 06698 12345" to "VA",
            "+39 0549 886377" to "SM",
            "+353 1 555 0100" to "IE",
            "+353 85 012 3456" to "IE",
            "+353 (0) 85 012 3456" to "IE",
            "+91 98765 43210" to "IN",
            // Too short, too long, not assigned, or free to call from anywhere.
            "+44" to null,
            "+44 20 7946" to null,
            "+44 20 7946 0000 0000" to null,
            "+44 800 123 4567" to null,
            "+39 12" to null,
            "+353 1" to null,
            "+353 00 000 0000" to null,
            "+91 12345" to null,
        )
        for ((number, region) in table) assertEquals(number, region, guess(number))
    }

    @Test
    fun onlyARecognisedNumberOfAOnePartyCountryGoesWithoutANotice() {
        assertEquals(ConsentAction.Quiet, decide("+44 20 7946 0000").action)
        for (number in listOf("+44 1481 256789", "+39 06698 12345", "+39 0549 886377", "+44 20 7946", "+91 12345")) {
            val decision = decide(number)
            assertEquals(number, ConsentRule.Unknown, decision.level)
            assertEquals(number, ConsentAction.Announce, decision.action)
        }
    }

    // The Kotlin table is generated: it must be what the extracted data says.
    @Test
    fun theTableMatchesTheDataFile() {
        val data = File("../../../data/numbering.json").readText()
        val extracted = Regex(""""(\d{3})": "([A-Z]{2}(?:-[A-Z]{2})?)"""").findAll(data)
            .associate { it.groupValues[1] to it.groupValues[2] }
        val added = Regex(""""(\d{3})": \{ "region": "([A-Z]{2}(?:-[A-Z]{2})?)"""").findAll(official())
            .associate { it.groupValues[1] to it.groupValues[2] }
        assertEquals(officiallyPlacedAreaCodes, added.keys)
        assertEquals(extracted + added, areaCodes)
        val patterns = Regex(""""region": "([A-Z]{2})",\s+"pattern": "([^"]+)"""").findAll(data)
            .map { it.groupValues[1] to it.groupValues[2].replace("\\\\", "\\") }.toList()
        val generated = sharedPlanNumbers.values.flatten().map { (region, numbers) -> region to numbers.pattern }
        assertEquals(patterns.toSet(), generated.toSet())
    }
}
