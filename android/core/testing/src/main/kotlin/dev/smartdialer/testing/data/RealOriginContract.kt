package dev.smartdialer.testing.data

import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.NotesEdit
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.data.SampleIdException
import dev.smartdialer.domain.data.TranscriptProof
import dev.smartdialer.domain.data.defaultPortrait
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallRule
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.Greeting
import dev.smartdialer.model.LineId
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.NextStep
import dev.smartdialer.model.NumberListKind
import dev.smartdialer.model.Party
import dev.smartdialer.model.PatternId
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.RecordingId
import dev.smartdialer.model.RuleAction
import dev.smartdialer.model.RuleId
import dev.smartdialer.model.RuleMatch
import dev.smartdialer.model.SAMPLE_ID_PREFIX
import dev.smartdialer.model.SavedCall
import dev.smartdialer.model.SimId
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.StepId
import dev.smartdialer.model.ToneId
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.model.VibrationPattern
import dev.smartdialer.model.VoiceId
import dev.smartdialer.testing.recording.grantRecording
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import java.time.Duration
import java.time.Instant

/** What a real [Repositories] bundle must refuse. The harness is an empty one. */
class RealOriginContract(harness: suspend TestScope.() -> Repositories) : Contract<Repositories>(harness) {
    private val sample = "${SAMPLE_ID_PREFIX}x"
    private val call = CallId("call")
    private val saved = SavedCall(Party.Hidden, Instant.EPOCH, Duration.ZERO)
    private val line = TranscriptLine(LineId("line"), Duration.ZERO, Speaker.Me, "hi")

    init {
        case("is a real bundle") { real -> expectEquals(DataOrigin.Real, real.origin) }
        case("refuses sample ids in people and calls") { real ->
            val person = PersonId(sample)
            refused(
                { real.contacts.setFavorite(person, true) },
                { real.callLog.delete(setOf(CallId(sample))) },
                { real.callLog.deleteHistory(person) },
                { real.callLog.markSeen(setOf(CallId(sample))) },
                { real.personPrefs.update(person) { it } },
                { real.personPrefs.update(PersonId("p")) { it.copy(sim = SimId(sample)) } },
                { real.portraits.save(defaultPortrait(person)) },
                { real.portraits.reset(person) },
            )
            expectEquals(emptySet<PersonId>(), real.personPrefs.changed().first().keys)
            expectEquals(emptySet<PersonId>(), real.portraits.saved().first().keys)
        }
        case("refuses sample ids in records") { real ->
            val party = Party.Known(PhoneNumber("4155550112"), PersonId(sample))
            real.notes.create(call, saved)
            val before = real.notes.notes(call).first()
            val proof = TranscriptProof.LiveCall(grantRecording(call).grant)
            val sampleCall = TranscriptProof.LiveCall(grantRecording(CallId(sample)).grant)
            val sampleRecording = TranscriptProof.StoredRecording(RecordingId(sample))
            refused(
                { real.notes.create(CallId(sample), saved) },
                { real.notes.create(CallId("other"), saved.copy(party = party)) },
                { real.notes.apply(CallId(sample), NotesEdit.SetNote("x")) },
                { real.notes.apply(call, NotesEdit.AddStep(NextStep(StepId(sample), "x"))) },
                { real.notes.delete(CallId(sample)) },
                { real.transcripts.append(CallId(sample), line, proof) },
                { real.transcripts.append(call, line.copy(id = LineId(sample)), proof) },
                { real.transcripts.append(call, line, sampleCall) },
                { real.transcripts.append(call, line, sampleRecording) },
                { real.transcripts.replace(call, listOf(line.copy(id = LineId(sample))), proof) },
                { real.transcripts.replace(call, listOf(line), sampleRecording) },
                { real.transcripts.correct(call, LineId(sample), "x") },
                { real.transcripts.restore(CallId(sample)) },
                { real.transcripts.delete(CallId(sample)) },
                { real.recordings.delete(RecordingId(sample)) },
                { real.messages.markRead(MessageId(sample)) },
                { real.messages.delete(MessageId(sample)) },
            )
            expectEquals(before, real.notes.notes(call).first())
            expectEquals(null, real.notes.notes(CallId("other")).first())
            expectEquals(emptyList<TranscriptLine>(), real.transcripts.lines(call).first())
        }
        case("refuses sample ids in choices and settings") { real ->
            val rule = CallRule(RuleId(sample), RuleMatch.NotInContacts, RuleAction.Block)
            val config = BlockingConfig(rules = listOf(rule))
            val pattern = VibrationPattern(PatternId(sample), "x", Duration.ofMillis(1), listOf(1))
            val greeting = Greeting(recording = FileRef(sample))
            val settings = real.settings
            val ring = settings.ring.value.value
            refused(
                { real.rules.save(config) },
                { real.rules.update { config } },
                { real.rules.importNumberList(NumberListKind.Spam, FileRef(sample), "x") },
                { real.places.save(Place(PlaceId(sample), "x")) },
                { real.places.delete(PlaceId(sample)) },
                { real.sounds.save(pattern) },
                { real.sounds.deletePattern(pattern.id) },
                { settings.ring.update { it.copy(tone = ToneId(sample)) } },
                { settings.screening.update { it.copy(voice = VoiceId(sample)) } },
                { settings.takeMessage.update { it.copy(greeting = greeting) } },
                { settings.recording.update { it.copy(selectedPeople = setOf(PersonId(sample))) } },
                { settings.places.update { it.copy(chosenPlace = PlaceId(sample)) } },
            )
            expectEquals(BlockingConfig(), real.rules.rules().first())
            expectEquals(emptyList<Place>(), real.places.places().first())
            expectEquals(ring, settings.ring.value.value)
        }
    }

    private suspend fun refused(vararg writes: suspend () -> Unit) {
        // Some writes answer with a value, which does not matter here.
        writes.forEach { expectThrows<SampleIdException> { it() } }
    }
}
