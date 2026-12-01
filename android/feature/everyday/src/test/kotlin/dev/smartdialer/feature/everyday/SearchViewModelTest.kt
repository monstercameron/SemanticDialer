package dev.smartdialer.feature.everyday

import dev.smartdialer.domain.data.NotesEdit
import dev.smartdialer.domain.data.SearchField
import dev.smartdialer.domain.data.TranscriptProof
import dev.smartdialer.model.CallId
import dev.smartdialer.model.LineId
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.RecordingId
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.testing.data.FakeRepositories
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.Duration

class SearchViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private fun model(fakes: FakeRepositories) = SearchViewModel(
        fakes.origin,
        fakes.contacts,
        fakes.personPrefs,
        fakes.notes,
        allAvailable(),
        main.time(),
    )

    private fun SearchState.names() = (contacts as Load.Ready).value.map { it.name }

    private fun SearchState.matches() = (inText as Load.Ready).value

    @Test
    fun anEmptySearchListsEveryContactAndLooksInNoText() = main.run {
        val state = watch(model(filledRepositories()).state)

        assertEquals(listOf("Ada Okafor", "Ben Alvarez"), state().names())
        assertEquals(emptyList<TextMatch>(), state().matches())
    }

    @Test
    fun contactsAreFoundByNameOrNumber() = main.run {
        val search = model(filledRepositories())
        val state = watch(search.state)

        search.type(" alva ")
        assertEquals(listOf("Ben Alvarez"), state().names())

        search.type("0112")
        assertEquals(listOf("Ada Okafor"), state().names())

        search.type("nobody")
        assertEquals(emptyList<String>(), state().names())
    }

    @Test
    fun contactNotesCallNotesAndTranscriptsAreSearched() = main.run {
        val fakes = filledRepositories()
        fakes.personPrefs.update(BEN.id) { PersonPrefs(it.person, note = "Likes the projector") }
        val call = CallId("recorded")
        fakes.transcripts.append(
            call,
            TranscriptLine(LineId("line"), Duration.ofSeconds(48), Speaker.Them, "The projector was acting up."),
            TranscriptProof.StoredRecording(RecordingId("recording-recorded")),
        )
        val search = model(fakes)
        val state = watch(search.state)

        search.type("projector")

        val found = state().matches()
        assertEquals("projector", state().wanted)
        assertEquals(listOf("note:ben", "call:recorded"), found.map { it.key })
        assertEquals(listOf("Ben Alvarez", "Ada Okafor"), found.map { it.who.name })
        val inCall = found.last() as TextMatch.InCall
        assertEquals(SearchField.Transcript, inCall.hit.field)
        assertEquals(Duration.ofSeconds(48), inCall.hit.at)
    }

    @Test
    fun textChangedElsewhereIsFoundWhenThePageReturns() = main.run {
        val fakes = filledRepositories()
        val search = model(fakes)
        val state = watch(search.state)
        search.type("printouts")
        assertEquals(emptyList<TextMatch>(), state().matches())

        fakes.notes.apply(CallId("recorded"), NotesEdit.SetNote("Bring printouts"))
        search.resumed()

        assertEquals(listOf("call:recorded"), state().matches().map { it.key })
    }

    @Test
    fun theExcerptShowsTheTextAroundTheMatch() {
        val text = "a".repeat(40) + " word " + "b".repeat(60)

        val shown = excerpt(text, "WORD")

        assertEquals("…" + "a".repeat(29) + " word " + "b".repeat(49) + "…", shown)
        assertEquals("one two", excerpt("one\ntwo", "two"))
    }
}
