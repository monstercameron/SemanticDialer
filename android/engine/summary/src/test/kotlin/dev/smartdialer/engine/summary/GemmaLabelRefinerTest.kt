package dev.smartdialer.engine.summary

import dev.smartdialer.domain.speech.RefinedLabels
import dev.smartdialer.model.CustomLabel
import dev.smartdialer.model.SummaryLabel
import org.junit.Assert.assertEquals
import org.junit.Test

class GemmaLabelRefinerTest {
    @Test
    fun parsesMultiLabelAndEnforcesSpamExclusivity() {
        val custom = listOf(CustomLabel("work", "Work", "job recruiting and clients"))
        assertEquals(
            RefinedLabels(setOf(SummaryLabel.Spam)),
            parseRefinedLabels("Spam, Urgent, Work", custom),
        )
        assertEquals(
            RefinedLabels(setOf(SummaryLabel.Urgent, SummaryLabel.FollowUp, SummaryLabel.Finance)),
            parseRefinedLabels("Urgent, Follow-up, Finance", custom),
        )
        assertEquals(
            RefinedLabels(setOf(SummaryLabel.FollowUp), setOf("work")),
            parseRefinedLabels("Follow-up, Work", custom),
        )
        assertEquals(
            RefinedLabels(setOf(SummaryLabel.Health, SummaryLabel.Appointment)),
            parseRefinedLabels("- Health\n- Appointment", custom),
        )
        assertEquals(
            RefinedLabels(setOf(SummaryLabel.Fyi)),
            parseRefinedLabels("unrecognized output", custom),
        )
    }
}
