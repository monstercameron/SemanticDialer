package dev.smartdialer.feature.records.notes

import dev.smartdialer.feature.records.common.Who
import dev.smartdialer.feature.records.line
import dev.smartdialer.feature.records.savedCall
import dev.smartdialer.feature.records.seconds
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallNotes
import dev.smartdialer.model.ConsentRecord
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.NextStep
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.PlaceTag
import dev.smartdialer.model.Recording
import dev.smartdialer.model.RecordingId
import dev.smartdialer.model.StepId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ExportTextTest {
    private val words = ExportWords(
        title = "# Call with ⁨Ada⁩",
        whenAndLength = "Then, ⁦2:00⁩",
        summary = "## Summary",
        steps = "## Next steps",
        notes = "## Notes",
        timed = "## Timed notes",
        where = "## Where",
        transcript = "## Transcript",
        place = { "Place: $it" },
        tags = { "Tags: ${it.joinToString()}" },
        consent = { "Consent at ${it.at.seconds}" },
        timedNote = { at, text -> "${at.seconds} $text" },
        line = { at, speaker, text -> "${at.seconds} $speaker: $text" },
        recording = { number, from, to -> "### $number ${from.seconds}-${to?.seconds}" },
        noAudio = "### No audio",
        noLines = "(none)",
    )

    private fun shown(notes: CallNotes, tagging: Boolean = true) = NotesShown.Call(
        notes = notes,
        who = Who("Ada", null, null),
        lines = listOf(line("one", 2, "Hello").copy(correction = "Hallo")),
        recordings = emptyList(),
        playable = false,
        tagging = tagging,
        sides = emptyList(),
    )

    private val full = CallNotes(
        id = CallId("one"),
        call = savedCall("Ada").copy(place = PlaceTag(PlaceId("office"), "Office")),
        summary = listOf("Moved", " "),
        nextSteps = listOf(NextStep(StepId("a"), "Print", done = true)),
        note = "Mine",
        tags = listOf("Work"),
        consent = listOf(ConsentRecord.NoticeGiven(seconds(6))),
    )

    @Test
    fun writesEverySectionWithoutDirectionMarks() {
        val expected = """
            # Call with Ada

            Then, 2:00

            ## Summary
            - Moved

            ## Next steps
            - [x] Print

            ## Notes
            Mine

            ## Where
            - Place: Office
            - Tags: Work
            - Consent at 6

            ## Transcript
            2 Them: Hallo
        """.trimIndent()

        assertEquals(expected, exportText(shown(full), words))
    }

    @Test
    fun separatesTheLinesOfEachRecordingAndThoseWithoutSound() {
        val start = full.call.startedAt
        fun recording(id: String, after: Long, length: Long) = Recording(
            RecordingId(id),
            full.id,
            start.plusSeconds(after),
            seconds(length),
            FileRef("audio/$id"),
            ConsentRecord.NoNotice(seconds(after)),
        )
        val call = shown(full).copy(
            // Words at 5 seconds have lost their sound; the last recording has none yet.
            lines = listOf(line("one", 5, "Gone"), line("one", 62, "Second")),
            recordings = listOf(recording("b", 60, 10), recording("c", 90, 10)),
        )

        val transcript = exportText(call, words).substringAfter("## Transcript\n")

        assertEquals("### No audio\n5 Them: Gone\n\n### 1 60-70\n62 Them: Second\n\n### 2 90-100\n(none)", transcript)
    }

    @Test
    fun leavesOutPlaceAndTagsWhenTaggingIsOff() {
        val text = exportText(shown(full, tagging = false), words)

        assertFalse("Office" in text)
        assertFalse("Work" in text)
    }
}
