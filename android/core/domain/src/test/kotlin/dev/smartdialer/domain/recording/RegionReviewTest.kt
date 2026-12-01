// Every entry of the rules table says what it was compared with and when, and a review only ever
// made a rule stricter. Information only, not legal advice.

package dev.smartdialer.domain.recording

import dev.smartdialer.model.ConsentRule
import dev.smartdialer.model.RegionCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The day this project's first sources were read. A check cannot be older. */
private val FIRST_READ = LocalDate.of(2026, 12, 1)

class RegionReviewTest {
    private val reviews = RecordingRegions.all.associate { region ->
        val review = RecordingRegions.reviewOf(region.code)
        region.code.value to checkNotNull(review) { "${region.code.value} has no source" }
    }

    private fun rule(code: String) = RecordingRegions.byCode(RegionCode(code))?.rule

    private fun withStatus(status: ReviewStatus) = reviews.filterValues { it.status == status }.keys

    @Test
    fun everyEntryHasADatedAndCitedSource() {
        assertEquals(RecordingRegions.all.map { it.code }.toSet(), regionReviews.keys)
        for ((code, review) in reviews) {
            assertTrue(code, review.checks.isNotEmpty())
            for (check in review.checks) {
                assertTrue(code, check.citation.isNotBlank())
                assertTrue(code, check.note.isNotBlank())
                assertTrue("$code: ${check.url}", check.url.startsWith("https://"))
                assertTrue("$code: ${check.read}", !check.read.isBefore(FIRST_READ))
                assertTrue("$code: ${check.read}", !check.read.isAfter(LocalDate.now().plusDays(1)))
            }
        }
    }

    @Test
    fun theSourceShownForAnEntryIsOneItWasCheckedWith() {
        for (region in RecordingRegions.all) {
            val checked = reviews.getValue(region.code.value).checks.map { it.url }
            assertTrue(region.code.value, region.sourceUrl in checked)
        }
    }

    @Test
    fun noRegionIsOnePartyOnWeakOrUnreadSources() {
        val solid = setOf(SourceKind.Official, SourceKind.Copy, SourceKind.Guide)
        for (region in RecordingRegions.all.filter { it.rule == ConsentRule.One }) {
            val review = reviews.getValue(region.code.value)
            assertEquals(region.code.value, ReviewStatus.Confirmed, review.status)
            assertTrue(region.code.value, review.checks.any { it.kind in solid })
        }
    }

    // A change here is a change the owner has to hear about.
    @Test
    fun theEntriesThatAreNotSettledAreTheseOnes() {
        assertEquals(setOf("AU", "IN", "MX", "SG"), withStatus(ReviewStatus.Unconfirmed))
        assertEquals(setOf("US-ME", "CA", "ES", "JP"), withStatus(ReviewStatus.HeldStricter))
    }

    @Test
    fun theReviewOnlyMadeRulesStricter() {
        // Listed as one party before the review.
        assertEquals(ConsentRule.Mixed, rule("US-ME"))
        assertEquals(ConsentRule.Mixed, rule("IN"))
        // Listed as not known before the review.
        assertEquals(ConsentRule.All, rule("FR"))
        for (code in listOf("CA", "ES", "JP", "MX", "SG")) assertEquals(code, ConsentRule.Unknown, rule(code))
        // Australia stays off, whatever its sources allow elsewhere in it.
        assertEquals(ConsentRule.Mixed, rule("AU"))
        assertTrue("AU" in RECORDING_OFF_COUNTRIES)
    }

    @Test
    fun anUnlistedRegionHasNoSource() {
        for (code in listOf("US", "US-ZZ", "ZZ", "PR", "AU-NSW")) {
            assertEquals(code, null, RecordingRegions.reviewOf(RegionCode(code)))
        }
        assertEquals(null, RecordingRegions.reviewOf(null))
    }
}
