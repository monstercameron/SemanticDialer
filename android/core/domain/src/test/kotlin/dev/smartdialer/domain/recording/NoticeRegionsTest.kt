// The places DECISIONS.md names: their notes require consent without saying a notice is enough, so
// the app gives the notice there and never records in silence. Information only, not legal advice.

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

private val NOTICE_REGIONS =
    listOf("US-CA", "US-FL", "US-IL", "US-MD", "US-NV", "US-NH", "US-DE", "US-MI", "US-HI", "DE") +
        // Made stricter by the review of the sources.
        listOf("US-ME", "FR", "IN")

/** A number the area code table lists as one-party. */
private const val ONE_PARTY = "(512) 555-0134"

class NoticeRegionsTest {
    private val choosingSilence = RecordingRuleSettings(oneParty = ConsentAction.Quiet)

    private fun action(here: String, set: String? = null) = LocationConsentPolicy().evaluate(
        ConsentInput(
            others = listOf(
                RemoteParty(Party.Known(PhoneNumber(ONE_PARTY)), Reading.Value(set?.let(::RegionCode))),
            ),
            whereabouts = Reading.Value(
                Whereabouts(listOf(Place(PlaceId("here"), "Here", region = RegionCode(here)))),
            ),
            settings = Reading.Value(choosingSilence),
            emergency = false,
            canSpeakNotice = true,
        ),
    ).action

    @Test
    fun `none of them is listed as one-party or unknown`() {
        for (code in NOTICE_REGIONS) {
            val rule = RecordingRegions.byCode(RegionCode(code))?.rule
            assertTrue("$code is $rule", rule == ConsentRule.All || rule == ConsentRule.Mixed)
        }
    }

    @Test
    fun `with silence chosen for one-party calls, each still gets the notice`() {
        // The control: the same call between one-party places goes without.
        assertEquals(ConsentAction.Quiet, action("US-TX"))
        for (code in NOTICE_REGIONS) {
            assertEquals(code, ConsentAction.Announce, action(here = code))
            assertEquals(code, ConsentAction.Announce, action(here = "US-TX", set = code))
        }
    }

    // The preview's table and the design mockup are made from the same source, and must agree.
    @Test
    fun `the preview table and the mockup say the same`() {
        val mockup = File("../../../mockup/src/regions.js").readText()
        val preview = File("../ui/src/main/kotlin/dev/smartdialer/ui/data/RegionTable.kt").readText()
        for (code in NOTICE_REGIONS) {
            val rule = checkNotNull(RecordingRegions.byCode(RegionCode(code))).rule
            val inMockup = Regex("""\["$code", "[^"]+", "(\w+)",""").find(mockup)?.groupValues?.get(1)
            val inPreview = Regex("""Region\("$code", "[^"]+", ConsentRule\.(\w+),""").find(preview)
                ?.groupValues?.get(1)
            assertEquals(code, rule.name.lowercase(), inMockup)
            assertEquals(code, rule.name, inPreview)
        }
    }
}
