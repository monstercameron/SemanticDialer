package dev.smartdialer.testing.data

import dev.smartdialer.domain.data.CallFilter
import dev.smartdialer.domain.data.CallLogRepository
import dev.smartdialer.domain.data.CallNotesRepository
import dev.smartdialer.domain.data.MessageFilter
import dev.smartdialer.domain.data.MessageRepository
import dev.smartdialer.domain.data.NoConsentException
import dev.smartdialer.domain.data.NotesEdit
import dev.smartdialer.domain.data.NotesFilter
import dev.smartdialer.domain.data.RecordingRepository
import dev.smartdialer.domain.data.SearchField
import dev.smartdialer.domain.data.TranscriptProof
import dev.smartdialer.domain.data.TranscriptRepository
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.ConsentRecord
import dev.smartdialer.model.Contact
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.LineId
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.MessageOrigin
import dev.smartdialer.model.NextStep
import dev.smartdialer.model.NoteId
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonNumber
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.PlaceTag
import dev.smartdialer.model.Recording
import dev.smartdialer.model.RecordingId
import dev.smartdialer.model.SavedCall
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.StepId
import dev.smartdialer.model.TimedNote
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.model.VoiceMessage
import dev.smartdialer.testing.recording.grantRecording
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import java.time.Duration
import java.time.Instant

private val adaNumber = PhoneNumber("4155550112")
private val ada = PersonId("ada")
private val adaParty = Party.Known(adaNumber, ada)
private val strangerParty = Party.Known(PhoneNumber("7075550190"))

private fun time(minute: Long): Instant = Instant.parse("2026-01-01T00:00:00Z").plusSeconds(minute * 60)
private fun seconds(count: Long): Duration = Duration.ofSeconds(count)

/** An empty call history and contact list, and ways to add to them as the phone would. */
class CallLogHarness(
    val callLog: CallLogRepository,
    val addCall: suspend (CallEntry) -> CallEntry,
    val addContact: suspend (Contact) -> Contact,
)

/** What every [CallLogRepository] must do. */
class CallLogContract(harness: suspend TestScope.() -> CallLogHarness) : Contract<CallLogHarness>(harness) {
    private val home = PlaceTag(PlaceId("home"), "Home")
    private val office = PlaceTag(PlaceId("office"), "Office")

    private suspend fun CallLogHarness.call(
        minute: Long,
        party: Party = strangerParty,
        kind: CallKind = CallKind.Incoming,
        place: PlaceTag? = null,
        seen: Boolean = true,
    ) = addCall(CallEntry(CallId("call-$minute"), party, kind, time(minute), place = place, seen = seen))

    private suspend fun CallLogHarness.list(filter: CallFilter = CallFilter(), limit: Int = 10) =
        callLog.calls(filter, limit).first()

    init {
        case("lists newest first, up to the limit, and finds one by id") { h ->
            val old = h.call(1)
            val new = h.call(3)
            val middle = h.call(2)
            expectEquals(listOf(new, middle, old), h.list())
            expectEquals(listOf(new, middle), h.list(limit = 2))
            expectEquals(old, h.callLog.call(old.id).first())
            expectEquals(null, h.callLog.call(CallId("none")).first())
        }
        case("filters by kind, contact, place and person together") { h ->
            val contact = h.addContact(Contact(ada, "Ada", listOf(PersonNumber(adaNumber))))
            val known = Party.Known(adaNumber, contact.id)
            val missed = h.call(1, known, CallKind.Missed, home)
            val answered = h.call(2, known, CallKind.Incoming, office)
            val stranger = h.call(3, kind = CallKind.Missed, place = home)
            val hidden = h.call(4, Party.Hidden, CallKind.Blocked)
            expectEquals(listOf(stranger, missed), h.list(CallFilter(kinds = setOf(CallKind.Missed))))
            expectEquals(listOf(answered, missed), h.list(CallFilter(contactsOnly = true)))
            expectEquals(listOf(stranger, missed), h.list(CallFilter(place = home.place)))
            expectEquals(listOf(answered, missed), h.list(CallFilter(person = contact.id)))
            val strangerId = PersonId.ofNumber(strangerParty.number)
            expectEquals(listOf(stranger), h.list(CallFilter(person = strangerId)))
            expectEquals(
                listOf(missed),
                h.list(CallFilter(setOf(CallKind.Missed), contactsOnly = true, place = home.place)),
            )
            expect(hidden in h.list(), "A hidden call must be listed without a filter")
        }
        case("names each used place once, most recent first") { h ->
            h.call(1, place = office)
            h.call(2, place = home)
            h.call(3, place = office)
            h.call(4)
            expectEquals(listOf(office, home), h.callLog.places().first())
        }
        case("deletes calls and tells collectors") { h ->
            val first = h.call(1)
            val second = h.call(2)
            expectUpdate(h.callLog.calls(limit = 10), { it == listOf(second) }) { h.callLog.delete(setOf(first.id)) }
            expectEquals(null, h.callLog.call(first.id).first())
        }
        case("deletes one person's history only") { h ->
            h.call(1, adaParty)
            val other = h.call(2)
            h.call(3, adaParty)
            val hidden = h.call(4, Party.Hidden)
            h.callLog.deleteHistory(ada)
            expectEquals(listOf(hidden, other), h.list())
        }
        case("marks missed calls as seen") { h ->
            val first = h.call(1, kind = CallKind.Missed, seen = false)
            val second = h.call(2, kind = CallKind.Missed, seen = false)
            h.callLog.markSeen(setOf(first.id))
            expectEquals(listOf(second, first.copy(seen = true)), h.list())
        }
    }
}

/** Empty transcripts, and a way to add a recording of the same data as the recording package would. */
class TranscriptHarness(val transcripts: TranscriptRepository, val addRecording: suspend (Recording) -> Recording)

/** What every [TranscriptRepository] must do. */
class TranscriptContract(harness: suspend TestScope.() -> TranscriptHarness) :
    Contract<TranscriptHarness>(harness) {
    private val call = CallId("call")

    private fun TestScope.live(of: CallId = call) = TranscriptProof.LiveCall(grantRecording(of).grant)

    private suspend fun TranscriptHarness.stored(of: CallId, file: String): TranscriptProof {
        val consent = ConsentRecord.NoticeGiven(seconds(6))
        val recording = Recording(RecordingId("rec-$file"), of, time(1), seconds(30), FileRef(file), consent)
        return TranscriptProof.StoredRecording(addRecording(recording).id)
    }

    private fun line(id: String, at: Long, text: String = id) =
        TranscriptLine(LineId(id), seconds(at), Speaker.Them, text)

    init {
        case("keeps lines in time order, one for each id") { h ->
            val transcripts = h.transcripts
            val proof = live()
            transcripts.append(call, line("b", 5), proof)
            transcripts.append(call, line("a", 1), proof)
            transcripts.append(call, line("c", 5), proof)
            expectUpdate(transcripts.lines(call), { it.size == 4 }) {
                transcripts.append(call, line("d", 9), proof)
            }
            transcripts.append(call, line("b", 5, "better"), proof)
            expectEquals(listOf("a", "better", "c", "d"), transcripts.lines(call).first().map { it.text })
            expectEquals(emptyList<TranscriptLine>(), transcripts.lines(CallId("other")).first())
        }
        case("corrects a line and restores the original") { h ->
            val transcripts = h.transcripts
            val proof = live()
            val first = line("a", 1)
            transcripts.replace(call, listOf(line("b", 2), first), proof)
            expect(transcripts.correct(call, first.id, "fixed"), "The line must be found")
            expectEquals("fixed", transcripts.lines(call).first()[0].shownText)
            transcripts.append(call, line("a", 1, "revised"), proof)
            expectEquals("fixed", transcripts.lines(call).first()[0].shownText)
            transcripts.correct(call, first.id, "revised")
            expectEquals(null, transcripts.lines(call).first()[0].correction)
            transcripts.correct(call, first.id, "fixed")
            transcripts.correct(call, first.id, null)
            expectEquals(null, transcripts.lines(call).first()[0].correction)
            transcripts.correct(call, first.id, "fixed")
            transcripts.restore(call)
            expect(transcripts.lines(call).first().all { it.correction == null }, "Corrections must be gone")
            expect(!transcripts.correct(call, LineId("none"), "x"), "A missing line cannot be corrected")
        }
        case("replaces and deletes a whole transcript") { h ->
            val transcripts = h.transcripts
            val proof = live()
            transcripts.replace(call, listOf(line("a", 1)), proof)
            transcripts.correct(call, LineId("a"), "fixed")
            transcripts.replace(call, listOf(line("z", 1)), proof)
            expectEquals(listOf(line("z", 1)), transcripts.lines(call).first())
            transcripts.delete(call)
            expectEquals(emptyList<TranscriptLine>(), transcripts.lines(call).first())
        }
        case("writes down a stored recording of the same call afterwards") { h ->
            val proof = h.stored(call, "audio")
            h.transcripts.replace(call, listOf(line("a", 1)), proof)
            h.transcripts.append(call, line("b", 2), proof)
            expectEquals(listOf(line("a", 1), line("b", 2)), h.transcripts.lines(call).first())
        }
        case("saves nothing without permission for that call") { h ->
            val kept = line("kept", 1)
            h.transcripts.append(call, kept, live())
            val stopped = grantRecording(call)
            stopped.controller.stop(call)
            val ended = grantRecording(call)
            ended.controller.end(call)
            val refused = listOf(
                TranscriptProof.LiveCall(stopped.grant),
                TranscriptProof.LiveCall(ended.grant),
                live(CallId("other")),
                h.stored(CallId("other"), "elsewhere"),
                TranscriptProof.StoredRecording(RecordingId("none")),
            )
            refused.forEach { proof ->
                expectThrows<NoConsentException> { h.transcripts.append(call, line("new", 2), proof) }
                expectThrows<NoConsentException> { h.transcripts.replace(call, listOf(line("new", 2)), proof) }
                expectThrows<NoConsentException> { h.transcripts.replace(call, emptyList(), proof) }
            }
            expectEquals(listOf(kept), h.transcripts.lines(call).first())
        }
    }
}

/** Empty notes and transcripts of the same data, as search reads both. */
class NotesHarness(val notes: CallNotesRepository, val transcripts: TranscriptRepository)

/** What every [CallNotesRepository] must do. */
class NotesContract(harness: suspend TestScope.() -> NotesHarness) : Contract<NotesHarness>(harness) {
    private val id = CallId("call")

    private fun saved(minute: Long, party: Party = adaParty) =
        SavedCall(party, time(minute), seconds(60), "Ada", PlaceTag(PlaceId("office"), "Office"))

    private suspend fun NotesHarness.now(call: CallId = id) = notes.notes(call).first()

    private suspend fun NotesHarness.change(edit: NotesEdit) =
        expect(notes.apply(id, edit), "The edit must be made: $edit")

    init {
        case("creates notes once") { h ->
            expectEquals(null, h.now())
            expectUpdate(h.notes.notes(id), { it != null }) { h.notes.create(id, saved(1)) }
            h.change(NotesEdit.SetNote("keep me"))
            h.notes.create(id, saved(2))
            expectEquals("keep me", h.now()?.note)
            expectEquals(saved(1), h.now()?.call)
            expectEquals(emptyList<ConsentRecord>(), h.now()?.consent)
        }
        case("edits the note, the saved call and the tags") { h ->
            h.notes.create(id, saved(1))
            h.change(NotesEdit.SetCall(saved(1).copy(duration = seconds(90))))
            h.change(NotesEdit.SetNote("hello"))
            h.change(NotesEdit.AddTag(" Work "))
            h.change(NotesEdit.AddTag("Work"))
            h.change(NotesEdit.AddTag(" "))
            h.change(NotesEdit.AddTag("Trip"))
            h.change(NotesEdit.RemoveTag("Work"))
            val now = h.now()
            expectEquals(seconds(90), now?.call?.duration)
            expectEquals("hello", now?.note)
            expectEquals(listOf("Trip"), now?.tags)
        }
        case("edits and restores the summary") { h ->
            h.notes.create(id, saved(1))
            h.change(NotesEdit.SetGeneratedSummary(listOf("one", "two")))
            h.change(NotesEdit.SetSummaryPoint(0, "first"))
            h.change(NotesEdit.RemoveSummaryPoint(1))
            h.change(NotesEdit.AddSummaryPoint())
            expectEquals(listOf("first", ""), h.now()?.summary)
            expect(h.now()?.summaryEdited == true, "The summary must count as edited")
            h.change(NotesEdit.RestoreSummary)
            expectEquals(listOf("one", "two"), h.now()?.summary)
        }
        case("edits next steps") { h ->
            val first = StepId("1")
            h.notes.create(id, saved(1))
            h.change(NotesEdit.AddStep(NextStep(first, "print")))
            h.change(NotesEdit.AddStep(NextStep(StepId("2"), "send")))
            h.change(NotesEdit.SetStepDone(first, true))
            h.change(NotesEdit.SetStepText(first, "print five"))
            h.change(NotesEdit.RemoveStep(StepId("2")))
            expectEquals(listOf(NextStep(first, "print five", true)), h.now()?.nextSteps)
        }
        case("keeps timed notes in time order and toggles highlights") { h ->
            val late = TimedNote(NoteId("late"), seconds(30), "late")
            val early = TimedNote(NoteId("early"), seconds(5), "early")
            h.notes.create(id, saved(1))
            h.change(NotesEdit.AddTimedNote(late))
            h.change(NotesEdit.AddTimedNote(early))
            expectEquals(listOf(early, late), h.now()?.timedNotes)
            h.change(NotesEdit.RemoveTimedNote(early.id))
            expectEquals(listOf(late), h.now()?.timedNotes)
            h.change(NotesEdit.SetHighlight(LineId("a"), true))
            h.change(NotesEdit.SetHighlight(LineId("b"), true))
            h.change(NotesEdit.SetHighlight(LineId("a"), false))
            expectEquals(setOf(LineId("b")), h.now()?.highlights)
        }
        case("refuses an edit it cannot make") { h ->
            expect(!h.notes.apply(id, NotesEdit.SetNote("x")), "A call without notes cannot be edited")
            expectEquals(null, h.now())
            h.notes.create(id, saved(1))
            val step = NextStep(StepId("1"), "print")
            h.change(NotesEdit.AddStep(step))
            val before = h.now()
            listOf(
                NotesEdit.AddStep(step.copy(text = "again")),
                NotesEdit.RemoveStep(StepId("none")),
                NotesEdit.SetSummaryPoint(0, "x"),
                NotesEdit.RemoveSummaryPoint(-1),
                NotesEdit.RemoveTimedNote(NoteId("none")),
            ).forEach { expect(!h.notes.apply(id, it), "The edit must be refused: $it") }
            expectEquals(before, h.now())
        }
        case("lists the most recent call first, by person and up to a limit") { h ->
            h.notes.create(CallId("old"), saved(1))
            h.notes.create(CallId("new"), saved(3, strangerParty))
            h.notes.create(CallId("middle"), saved(2))
            suspend fun ids(filter: NotesFilter = NotesFilter(), limit: Int = 10) =
                h.notes.list(filter, limit).first().map { it.id.value }
            expectEquals(listOf("new", "middle", "old"), ids())
            expectEquals(listOf("new", "middle"), ids(limit = 2))
            expectEquals(listOf("middle", "old"), ids(NotesFilter(ada)))
            h.notes.delete(CallId("middle"))
            expectEquals(listOf("old"), ids(NotesFilter(ada)))
        }
        case("gives the saved calls that may be about a page of the history, and notes since a moment") { h ->
            fun call(minute: Long) = SavedCall(adaParty, time(minute), seconds(60))
            suspend fun notes(id: String, minute: Long) = h.notes.create(CallId(id), call(minute))
            // Under the call's own id, however it is dated; just before and soon after it; and apart.
            notes("log", 500)
            notes("live", 101)
            notes("other", 200)
            notes("long-before", 50)
            fun entry(id: String, minute: Long, kind: CallKind = CallKind.Incoming) =
                CallEntry(CallId(id), adaParty, kind, time(minute), seconds(60))
            val page = listOf(entry("second", 200), entry("log", 100), entry("first", 100))

            expectEquals(
                mapOf(CallId("log") to call(500), CallId("live") to call(101), CallId("other") to call(200)),
                h.notes.savedFor(page).first(),
            )
            expectEquals(emptyMap<CallId, SavedCall>(), h.notes.savedFor(emptyList()).first())
            expectEquals(
                listOf("log", "other"),
                h.notes.list(NotesFilter(since = time(200)), 10).first().map { it.id.value },
            )
        }
        case("searches notes and corrected transcripts") { h ->
            val newer = CallId("newer")
            h.notes.create(id, saved(1))
            h.notes.create(newer, saved(2))
            h.change(NotesEdit.SetNote("the Projector"))
            val heard = TranscriptLine(LineId("a"), seconds(7), Speaker.Me, "projektor")
            h.transcripts.append(newer, heard, TranscriptProof.LiveCall(grantRecording(newer).grant))
            h.transcripts.correct(newer, LineId("a"), "projector broke")
            val hits = h.notes.search(" projector ", 10)
            expectEquals(listOf(newer, id), hits.map { it.call })
            expectEquals(SearchField.Transcript, hits[0].field)
            expectEquals(LineId("a"), hits[0].line)
            expectEquals(seconds(7), hits[0].at)
            expectEquals(SearchField.Note, hits[1].field)
            expectEquals(1, h.notes.search("projector", 1).size)
            expectEquals(listOf(id), h.notes.search("projector", 10, listOf(SearchField.Note)).map { it.call })
            expectEquals(0, h.notes.search("", 10).size)
            expectEquals(0, h.notes.search("projektor", 10).size)
        }
    }
}

/** No recordings, and a way to add one as the recording package would. */
class RecordingHarness(val recordings: RecordingRepository, val add: suspend (Recording) -> Recording)

/** What every [RecordingRepository] must do. */
class RecordingContract(harness: suspend TestScope.() -> RecordingHarness) : Contract<RecordingHarness>(harness) {
    private suspend fun RecordingHarness.recording(minute: Long, call: String) = add(
        Recording(
            id = RecordingId("rec-$minute"),
            call = CallId(call),
            startedAt = time(minute),
            duration = seconds(30),
            audio = FileRef("file-$minute"),
            consent = ConsentRecord.NoticeGiven(seconds(6)),
        ),
    )

    init {
        case("lists newest first and by call, and deletes") { h ->
            val first = h.recording(1, "a")
            val other = h.recording(2, "b")
            val second = h.recording(3, "a")
            expectEquals(listOf(second, other, first), h.recordings.recordings(10).first())
            expectEquals(listOf(second), h.recordings.recordings(1).first())
            expectEquals(listOf(first, second), h.recordings.forCall(first.call).first())
            expectEquals(listOf(first, other, second), h.recordings.forCalls(setOf(first.call, other.call)).first())
            expectEquals(listOf(other), h.recordings.forCalls(setOf(other.call, CallId("none"))).first())
            expectEquals(emptyList<Recording>(), h.recordings.forCalls(emptySet()).first())
            expectUpdate(h.recordings.forCall(first.call), { it == listOf(second) }) { h.recordings.delete(first.id) }
        }
    }
}

/** No messages, and a way to add one as taking it would. */
class MessageHarness(val messages: MessageRepository, val add: suspend (VoiceMessage) -> VoiceMessage)

/** What every [MessageRepository] must do. */
class MessageContract(harness: suspend TestScope.() -> MessageHarness) : Contract<MessageHarness>(harness) {
    private suspend fun MessageHarness.message(minute: Long, origin: MessageOrigin, party: Party = adaParty) =
        add(VoiceMessage(MessageId("message-$minute"), party, time(minute), seconds(20), origin))

    init {
        case("lists newest first, filtered by origin and person") { h ->
            val taken = h.message(1, MessageOrigin.TakenHere)
            val screened = h.message(2, MessageOrigin.Screened, strangerParty)
            val voicemail = h.message(3, MessageOrigin.CarrierVoicemail)
            suspend fun list(filter: MessageFilter = MessageFilter(), limit: Int = 10) =
                h.messages.messages(filter, limit).first()
            expectEquals(listOf(voicemail, screened, taken), list())
            expectEquals(listOf(voicemail), list(limit = 1))
            expectEquals(listOf(screened), list(MessageFilter(setOf(MessageOrigin.Screened))))
            expectEquals(listOf(voicemail, taken), list(MessageFilter(person = ada)))
        }
        case("marks one as read and deletes one") { h ->
            val first = h.message(1, MessageOrigin.TakenHere)
            val second = h.message(2, MessageOrigin.TakenHere)
            expectUpdate(h.messages.message(first.id), { it?.unread == false }) { h.messages.markRead(first.id) }
            expectEquals(second, h.messages.message(second.id).first())
            h.messages.delete(first.id)
            expectEquals(null, h.messages.message(first.id).first())
            expectEquals(listOf(second), h.messages.messages(limit = 10).first())
        }
    }
}
