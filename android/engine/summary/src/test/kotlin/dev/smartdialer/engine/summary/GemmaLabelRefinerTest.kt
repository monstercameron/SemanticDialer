package dev.smartdialer.engine.summary

import dev.smartdialer.model.SummaryLabel
import org.junit.Assert.assertEquals
import org.junit.Test

class GemmaLabelRefinerTest {
    @Test
    fun parsesMultiLabelAndEnforcesSpamExclusivity() {
        assertEquals(
            setOf(SummaryLabel.Spam),
            parseRefinedLabels("Spam, Urgent, Follow-up"),
        )
        assertEquals(
            setOf(SummaryLabel.Urgent, SummaryLabel.FollowUp, SummaryLabel.Finance),
            parseRefinedLabels("Urgent, Follow-up, Finance"),
        )
        assertEquals(
            setOf(SummaryLabel.Health, SummaryLabel.Appointment),
            parseRefinedLabels("- Health\n- Appointment"),
        )
        assertEquals(
            setOf(SummaryLabel.Fyi),
            parseRefinedLabels("unrecognized output"),
        )
    }
}
