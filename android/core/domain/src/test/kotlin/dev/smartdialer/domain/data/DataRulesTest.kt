package dev.smartdialer.domain.data

import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallNotes
import dev.smartdialer.model.Contact
import dev.smartdialer.model.LineId
import dev.smartdialer.model.NextStep
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonNumber
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.PlaceTag
import dev.smartdialer.model.SavedCall
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.StepId
import dev.smartdialer.model.TranscriptLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

class DataRulesTest {
    private val call = SavedCall(
        Party.Hidden,
        Instant.EPOCH,
        Duration.ZERO,
        name = "Ada",
        place = PlaceTag(PlaceId("office"), "Office"),
    )
    private val notes = CallNotes(CallId("c"), call, summary = listOf("Room booked"), tags = listOf("Work"))

    private fun same(a: String, b: String) = samePhone(PhoneNumber(a), PhoneNumber(b))

    @Test
    fun matchesNumbersWithoutInventingCountries() {
        assertTrue(same("(415) 555-0112", "+1 415 555 0112"))
        assertTrue(same("1-415-555-0112", "4155550112"))
        assertTrue(same("911", "911"))
        assertFalse(same("+44 415 555 0112", "4155550112"))
        assertFalse(same("+4155550112", "4155550112"))
        assertFalse(same("911", "1911"))
    }

    @Test
    fun searchesNumbersOnlyForNumberLikeText() {
        val ada = Contact(PersonId("a"), "Ada", listOf(PersonNumber(PhoneNumber("(415) 555-0112"))))
        assertTrue(ada.matchesText(""))
        assertTrue(ada.matchesText("415 555"))
        assertFalse(ada.matchesText("room 415"))
        assertFalse(ada.matchesText("+"))
    }

    @Test
    fun namesTheIdOfAnUnsavedParty() {
        assertEquals(PersonId("4155550112"), Party.Known(PhoneNumber("(415) 555-0112")).personId)
        assertEquals(PersonId("a"), Party.Known(PhoneNumber("1"), PersonId("a")).personId)
        assertNull(Party.Hidden.personId)
    }

    @Test
    fun anEditLeavesTheOriginalSummaryAlone() {
        val edited = NotesEdit.SetSummaryPoint(0, "Changed").applyTo(notes)!!
        assertEquals(listOf("Room booked"), edited.originalSummary)
        assertEquals(notes, NotesEdit.RestoreSummary.applyTo(edited))
        assertNull(NotesEdit.SetStepDone(StepId("none"), true).applyTo(notes))
    }

    @Test
    fun generatedNotesAddStepsToTheCurrentOnesAndBecomeTheOriginal() {
        val steps = listOf(NextStep(StepId("s"), "print"))
        val made = NotesEdit.SetGeneratedSummary(listOf("New"), steps).applyTo(notes)!!
        assertEquals(steps, made.nextSteps)
        assertFalse(made.summaryEdited)

        // A step the user finished (or changed, or removed) while the summary was made stays as it is;
        // a made step with the same words is not added a second time.
        val mine = notes.copy(nextSteps = listOf(NextStep(StepId("mine"), "Print", done = true)))
        val merged = NotesEdit.SetGeneratedSummary(
            listOf("New"),
            listOf(NextStep(StepId("s2"), "print"), NextStep(StepId("s3"), "book")),
        ).applyTo(mine)!!
        assertEquals(listOf(StepId("mine"), StepId("s3")), merged.nextSteps.map { it.id })
        assertTrue(merged.nextSteps.first().done)
    }

    @Test
    fun searchTriesFieldsInTheOrderGiven() {
        val lines = listOf(TranscriptLine(LineId("l"), Duration.ofSeconds(3), Speaker.Them, "the room"))
        fun field(text: String, fields: List<SearchField> = SearchField.entries) =
            searchCall(notes, lines, text, fields)?.field

        assertEquals(SearchField.Summary, field("ROOM"))
        assertEquals(SearchField.Transcript, field("room", listOf(SearchField.Transcript, SearchField.Summary)))
        assertEquals(SearchField.Name, field("ada"))
        assertEquals(SearchField.Tag, field("work"))
        assertEquals(SearchField.Place, field("office"))
        assertNull(field("office", listOf(SearchField.Note)))
        assertNull(field("  "))
    }

    @Test
    fun aDefaultPortraitStaysTheSame() {
        assertEquals(defaultPortrait(PersonId("a")), defaultPortrait(PersonId("a")))
    }
}
