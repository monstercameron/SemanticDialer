package dev.smartdialer.feature.everyday

import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.NotesEdit
import dev.smartdialer.domain.data.SearchField
import dev.smartdialer.domain.data.TranscriptProof
import dev.smartdialer.domain.lists.ImportedListId
import dev.smartdialer.domain.lists.ListMatch
import dev.smartdialer.domain.lists.ListedName
import dev.smartdialer.domain.lists.NumberLookupResult
import dev.smartdialer.model.CallId
import dev.smartdialer.model.LineId
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RecordingId
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.testing.data.FakeRepositories
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.time.Instant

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

    private fun listed(vararg names: String) = NumberLookupResult.Listed(
        names.map { name ->
            ListedName(name, ListMatch(ImportedListId(1), "names.csv", Instant.EPOCH, name, byPrefix = false))
        },
    )

    private fun looking(fakes: FakeRepositories, asked: MutableList<PhoneNumber>) = SearchViewModel(
        fakes.origin,
        fakes.contacts,
        fakes.personPrefs,
        fakes.notes,
        allAvailable(),
        main.time(),
        lookups = { number ->
            asked += number
            when (number.raw) {
                "212 555 0100" -> listed("Corner Bakery")
                "212 555 0101" -> listed("Dr. Ng", "Front desk")
                else -> NumberLookupResult.NotListed
            }
        },
    )

    @Test
    fun aNumberOnlyTheImportedListsKnowIsLookedUpFromSearch() = main.run {
        val asked = mutableListOf<PhoneNumber>()
        val search = looking(filledRepositories(), asked)
        val state = watch(search.state)

        search.type("212 555 0100")
        assertEquals(NumberCheck.Looked(listed("Corner Bakery")), state().listed)
        assertEquals(emptyList<String>(), state().names())

        search.type("212 555 0101")
        assertEquals(NumberCheck.Looked(listed("Dr. Ng", "Front desk")), state().listed)

        search.type("212 555 0199")
        assertEquals(NumberCheck.Looked(NumberLookupResult.NotListed), state().listed)

        // A name, a part of a number and nothing at all are not looked up.
        listOf("Corner", "212 55", "").forEach {
            search.type(it)
            assertNull(state().listed)
        }
        assertEquals(3, asked.size)
    }

    @Test
    fun aContactIsNeverNamedByTheListsAndSamplePagesAskNothing() = main.run {
        val asked = mutableListOf<PhoneNumber>()
        val real = looking(filledRepositories(), asked)
        val state = watch(real.state)
        real.type("(415) 555-0112")
        assertEquals(NumberCheck.Contact("Ada Okafor"), state().listed)

        val sample = looking(filledRepositories(DataOrigin.Sample), asked)
        val sampleState = watch(sample.state)
        sample.type("212 555 0100")
        assertNull(sampleState().listed)
        assertEquals(emptyList<PhoneNumber>(), asked)
    }

    @Test
    fun theExcerptShowsTheTextAroundTheMatch() {
        val text = "a".repeat(40) + " word " + "b".repeat(60)

        val shown = excerpt(text, "WORD")

        assertEquals("…" + "a".repeat(29) + " word " + "b".repeat(49) + "…", shown)
        assertEquals("one two", excerpt("one\ntwo", "two"))
    }
}
