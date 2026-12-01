package dev.smartdialer.sample

import androidx.compose.runtime.snapshots.Snapshot
import dev.smartdialer.domain.data.CallFilter
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.NotesEdit
import dev.smartdialer.domain.data.TranscriptProof
import dev.smartdialer.domain.data.applyTo
import dev.smartdialer.domain.data.isSampleId
import dev.smartdialer.domain.data.personId
import dev.smartdialer.model.AnswerStyle
import dev.smartdialer.model.AppearanceSettings
import dev.smartdialer.model.BackupSettings
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallRule
import dev.smartdialer.model.ColorSource
import dev.smartdialer.model.ColorStyle
import dev.smartdialer.model.ConsentAction
import dev.smartdialer.model.ConsentRecord
import dev.smartdialer.model.FavoritesLayout
import dev.smartdialer.model.GeoPoint
import dev.smartdialer.model.GestureSettings
import dev.smartdialer.model.Greeting
import dev.smartdialer.model.GreetingKind
import dev.smartdialer.model.InCallLayout
import dev.smartdialer.model.LineId
import dev.smartdialer.model.NextStep
import dev.smartdialer.model.NoteId
import dev.smartdialer.model.PatternId
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonSound
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.PlaceSettings
import dev.smartdialer.model.PortraitType
import dev.smartdialer.model.RecordingRuleSettings
import dev.smartdialer.model.RecordingSettings
import dev.smartdialer.model.RegionCode
import dev.smartdialer.model.ReplySettings
import dev.smartdialer.model.Retention
import dev.smartdialer.model.RingMode
import dev.smartdialer.model.RingSettings
import dev.smartdialer.model.RuleAction
import dev.smartdialer.model.RuleId
import dev.smartdialer.model.RuleMatch
import dev.smartdialer.model.RuleSchedule
import dev.smartdialer.model.ScreeningSettings
import dev.smartdialer.model.SeedColor
import dev.smartdialer.model.SimId
import dev.smartdialer.model.SpamCallerAction
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.StepId
import dev.smartdialer.model.TakeMessageSettings
import dev.smartdialer.model.ThemeMode
import dev.smartdialer.model.TimeWindow
import dev.smartdialer.model.TimedNote
import dev.smartdialer.model.ToneId
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.model.UnknownCallerAction
import dev.smartdialer.model.VoiceId
import dev.smartdialer.ui.data.AppState
import dev.smartdialer.ui.data.PortraitCard
import dev.smartdialer.ui.data.SampleDay
import dev.smartdialer.ui.data.SampleTime
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalTime
import dev.smartdialer.designsystem.ThemeMode as UiThemeMode
import dev.smartdialer.ui.data.ConsentAction as UiConsentAction
import dev.smartdialer.ui.data.NextStep as UiNextStep
import dev.smartdialer.ui.data.RuleTime as UiRuleTime

private fun person(name: String) = PersonId("sample:$name")

private val ada = person("Ada Okafor")
private val adaCall = CallId("sample:ada")

class SampleAdaptersTest {
    @Test
    fun showsTodaysSampleDataUnderSampleIds() = runTest {
        val repositories = sample().repositories
        assertEquals(DataOrigin.Sample, repositories.origin)
        val contacts = repositories.contacts.contacts().first()
        val calls = repositories.callLog.calls(limit = 50).first()
        val notes = repositories.notes.list(limit = 50).first()
        val recordings = repositories.recordings.recordings(50).first()
        val messages = repositories.messages.messages(limit = 50).first()
        val rules = repositories.rules.rules().first()
        val places = repositories.places.places().first()
        assertEquals(
            listOf(9, 8, 3, 3, 3, 3, 5),
            listOf(contacts, calls, notes, recordings, messages, rules.rules, places).map {
                it.size
            },
        )

        val ids = contacts.map { it.id.value } +
            calls.flatMap { listOfNotNull(it.id.value, it.party.personId?.value, it.place?.place?.value) } +
            notes.flatMap { record ->
                record.nextSteps.map { it.id.value } + record.id.value +
                    repositories.transcripts.lines(record.id).first().map { it.id.value }
            } +
            recordings.flatMap { listOf(it.id.value, it.call.value, it.audio.value) } +
            messages.map { it.id.value } + rules.rules.map { it.id.value } + places.map { it.id.value }
        assertEquals(emptyList<String>(), ids.filterNot(::isSampleId))

        // A recorded call in the history leads to its notes.
        val recorded = repositories.callLog.calls(CallFilter(person = ada), 5).first().single()
        assertEquals(adaCall, recorded.id)
        assertEquals(Duration.ofSeconds(252), recorded.duration)
        assertEquals(
            ConsentRecord.NoticeGiven(Duration.ofSeconds(6)),
            notes.first {
                it.id == adaCall
            }.consent.single(),
        )
        assertEquals("Prefers afternoons", repositories.personPrefs.prefs(ada).first().note)
    }

    @Test
    fun showsWhatScreensChangeInAppState() = runTest {
        val app = AppState()
        val repositories = sample(app).repositories
        val noted = async(start = CoroutineStart.UNDISPATCHED) {
            repositories.notes.notes(adaCall).first { it?.note == "typed" }
        }
        app.calls.byId("ada").note = "typed"
        app.people.favorites["Ada Okafor"] = false
        app.people.deletedHistory["Mom"] = true
        app.people.deletedMessages.add("Gus Lindqvist")
        app.people.sims["Mom"] = 2
        Snapshot.sendApplyNotifications()
        noted.await()

        assertTrue(repositories.contacts.favorites().first().none { it.id == ada })
        val calls = repositories.callLog.calls(limit = 50).first()
        assertTrue(calls.none { it.party.personId == person("Mom") })
        assertEquals(2, repositories.messages.messages(limit = 50).first().size)
        assertEquals(SimId("sample:sim-2"), repositories.personPrefs.prefs(person("Mom")).first().sim)
    }

    @Test
    fun editsOfACallRecordReadBackAsTheDomainDefinesThem() = runTest {
        val app = AppState()
        val repositories = sample(app).repositories
        suspend fun now() = repositories.notes.notes(adaCall).first()!!
        val start = now()
        val step = start.nextSteps[1].id
        val line = repositories.transcripts.lines(adaCall).first()[2].id
        val timed = NoteId("sample:timed")
        val edits = listOf(
            NotesEdit.SetNote("note"),
            NotesEdit.SetSummaryPoint(0, "first"),
            NotesEdit.AddSummaryPoint("last"),
            NotesEdit.SetStepDone(step, true),
            NotesEdit.SetStepText(step, "changed"),
            NotesEdit.AddStep(NextStep(StepId("sample:new"), "new")),
            NotesEdit.RemoveStep(start.nextSteps[0].id),
            NotesEdit.AddTimedNote(TimedNote(timed, Duration.ofMillis(9_500), "moment")),
            NotesEdit.SetHighlight(line, true),
            NotesEdit.SetHighlight(LineId("sample:elsewhere"), true),
            NotesEdit.AddTag("Trip"),
            NotesEdit.SetGeneratedSummary(listOf("made"), listOf(NextStep(StepId("sample:made"), "do"))),
            NotesEdit.SetCall(start.call.copy(duration = Duration.ofMillis(90_500))),
        )
        edits.forEach {
            val expected = it.applyTo(now())
            assertTrue("$it", repositories.notes.apply(adaCall, it))
            assertEquals("$it", expected, now())
        }

        val record = app.calls.byId("ada")
        assertEquals("note", record.note)
        assertEquals(listOf("made"), record.summary.toList())
        assertEquals(listOf("made"), record.originalSummary)
        // The made step is added to what the earlier edits left, not put in their place.
        assertEquals(
            listOf(
                UiNextStep("changed", true),
                UiNextStep("Confirm the projector with the front desk"),
                UiNextStep("new"),
                UiNextStep("do"),
            ),
            record.steps.toList(),
        )
        assertEquals(listOf(2), record.highlights.toList())
        assertEquals(90, record.seconds)
        assertEquals(SampleTime(SampleDay.Today, LocalTime.of(14, 14)), record.startedAt)

        repositories.notes.delete(adaCall)
        assertNull(repositories.notes.notes(adaCall).first())
        assertEquals("", app.calls.byId("ada").note)
        assertTrue(app.calls.byId("ada").originalSummary.isEmpty())
        assertEquals(15, app.calls.byId("ada").lines.size)
    }

    @Test
    fun transcriptChangesKeepCorrectionsAndHighlightsOnTheirLines() = runTest {
        val app = AppState()
        val repositories = sample(app).repositories
        val before = repositories.transcripts.lines(adaCall).first()
        val marked = before[1].id
        repositories.transcripts.correct(adaCall, marked, "corrected")
        repositories.notes.apply(adaCall, NotesEdit.SetHighlight(marked, true))
        assertEquals("corrected", app.calls.byId("ada").fixes[1])

        val extra = TranscriptLine(LineId("sample:extra"), Duration.ofMillis(500), Speaker.Assistant, "hello")
        val recording = repositories.recordings.forCall(adaCall).first().first()
        repositories.transcripts.append(adaCall, extra, TranscriptProof.StoredRecording(recording.id))

        val record = app.calls.byId("ada")
        assertEquals(mapOf(2 to "corrected"), record.fixes.toMap())
        assertEquals(listOf(2), record.highlights.toList())
        val after = repositories.transcripts.lines(adaCall).first()
        assertEquals(
            listOf(extra) + before.map {
                if (it.id ==
                    marked
                ) {
                    it.copy(correction = "corrected")
                } else {
                    it
                }
            },
            after,
        )
    }

    @Test
    fun keepsNotesWrittenByNameInAppState() = runTest {
        val app = AppState()
        app.calls.looseNotes["Mom"] = "call back"
        val repositories = sample(app).repositories
        val notes = repositories.notes.list(limit = 10).first().single { it.note == "call back" }
        assertEquals(person("Mom"), notes.call.party.personId)
        assertTrue(repositories.notes.apply(notes.id, NotesEdit.SetNote("done")))
        assertEquals("done", app.calls.looseNotes["Mom"])
        repositories.notes.delete(notes.id)
        assertTrue("Mom" !in app.calls.looseNotes)
    }

    @Test
    fun writesChoicesIntoAppState() = runTest {
        val app = AppState()
        val repositories = sample(app).repositories
        val mom = person("Mom")
        repositories.contacts.setFavorite(mom, false)
        repositories.callLog.deleteHistory(mom)
        repositories.personPrefs.update(mom) {
            it.copy(
                note = "n",
                sim = SimId("sample:sim-2"),
                region = RegionCode("DE"),
                sound = PersonSound(RingMode.Ring, ToneId("bell")),
            )
        }
        repositories.messages.delete(repositories.messages.messages(limit = 1).first().single().id)
        repositories.places.save(Place(PlaceId("sample:studio"), "Studio", center = GeoPoint(1.0, 2.0)))
        repositories.portraits.save(
            repositories.portraits.portrait(mom).first().copy(
                type = PortraitType.Preset,
                useAsContactPicture = true,
            ),
        )

        assertEquals(false, app.people.favorites["Mom"])
        assertEquals(true, app.people.deletedHistory["Mom"])
        assertEquals("n", app.people.notes["Mom"])
        assertEquals(2, app.people.sims["Mom"])
        assertEquals("DE", app.places.contactRegion["Mom"])
        assertEquals("bell", app.sounds.people["Mom"]?.toneId)
        assertEquals(1, app.people.deletedMessages.size)
        assertEquals("other", app.places.byId("studio")?.kind)
        assertEquals(GeoPoint(1.0, 2.0), repositories.places.place(PlaceId("sample:studio")).first()?.center)
        assertTrue(app.portraits.isCustom("Mom"))
        assertTrue(app.portraits.cardFor("Mom").useAsContactPicture)
        assertTrue(sample(app).repositories.portraits.portrait(mom).first().useAsContactPicture)
        assertEquals(PortraitCard("Mom").type.javaClass, app.portraits.cardFor("Mom").type.javaClass)
    }

    @Test
    fun keepsRuleDetailsUntilAScreenChangesTheRule() = runTest {
        val app = AppState()
        val repositories = sample(app).repositories
        val rule = CallRule(
            RuleId("sample:rule-9"),
            RuleMatch.Country(RegionCode("DE")),
            RuleAction.Silence,
            RuleSchedule.Custom(TimeWindow(LocalTime.of(1, 0), LocalTime.of(2, 0))),
        )
        repositories.rules.update { it.copy(rules = it.rules + rule) }
        assertEquals(rule, repositories.rules.rules().first().rules.last())
        // The country's code, not its name, which differs between languages.
        assertEquals("DE", app.settings.rules.last().value)
        assertEquals(10, app.settings.nextRuleId())

        app.settings.saveRule(app.settings.rules.last().copy(time = UiRuleTime.Nights))
        assertEquals(rule.copy(schedule = RuleSchedule.Nights), repositories.rules.rules().first().rules.last())
    }

    @Test
    fun keepsAPatternRule() = runTest {
        val app = AppState()
        val repositories = sample(app).repositories
        val rule = CallRule(RuleId("sample:rule-8"), RuleMatch.Pattern("+1 900 *"), RuleAction.Block)

        repositories.rules.update { it.copy(rules = it.rules + rule) }

        assertEquals(rule, repositories.rules.rules().first().rules.last())
        assertEquals("+1 900 *", app.settings.rules.last().value)
    }

    @Test
    fun everyGroupOfSettingsReadsBackWhatWasSaved() = runTest {
        val app = AppState()
        val settings = sample(app).repositories.settings
        val appearance = AppearanceSettings(
            ThemeMode.Dark,
            ColorSource.Seed,
            SeedColor.Rose,
            SeedColor.Green,
            ColorStyle.Cmf,
            AnswerStyle.Tap,
            FavoritesLayout.Grid,
            InCallLayout.LargePills,
        )
        val ring = RingSettings(RingMode.Vibrate, ToneId("bell"), PatternId("sos"), false)
        val gestures = GestureSettings(flipToSilence = false, pocketProtection = false)
        val screening = ScreeningSettings(
            UnknownCallerAction.Ring,
            SpamCallerAction.Screen,
            VoiceId("sample:On-device voice 1"),
            "Hello",
            liveTranscript = false,
            saveAudio = true,
        )
        val message = TakeMessageSettings(
            onMissed = false,
            onDeclined = false,
            greeting = Greeting(GreetingKind.Spoken, recordingLength = null, text = "Leave a message"),
            contactsGreetingOn = true,
            contactsGreeting = Greeting(recordingLength = Duration.ofMillis(4_500)),
        )
        val replies = ReplySettings(listOf("Later"))
        val recording = RecordingSettings(false, true, setOf(person("Mom")), false, false, Retention.Month)
        val rules = RecordingRuleSettings(
            ConsentAction.Off,
            ConsentAction.Off,
            ConsentAction.Off,
            setOf(RegionCode("US-TX")),
        )
        val places = PlaceSettings(tagging = false, chosenPlace = PlaceId("sample:home"))
        val backup = BackupSettings(includeRecordings = false)

        settings.appearance.update { appearance }
        settings.ring.update { ring }
        settings.gestures.update { gestures }
        settings.screening.update { screening }
        settings.takeMessage.update { message }
        settings.replies.update { replies }
        settings.recording.update { recording }
        settings.recordingRules.update { rules }
        settings.places.update { places }
        settings.backup.update { backup }

        assertEquals(appearance, settings.appearance.value.value)
        assertEquals(ring, settings.ring.value.value)
        assertEquals(gestures, settings.gestures.value.value)
        assertEquals(screening, settings.screening.value.value)
        assertEquals(message, settings.takeMessage.value.value)
        assertEquals(replies, settings.replies.value.value)
        assertEquals(recording, settings.recording.value.value)
        assertEquals(rules, settings.recordingRules.value.value)
        assertEquals(places, settings.places.value.value)
        assertEquals(backup, settings.backup.value.value)

        assertEquals(UiThemeMode.Dark, app.theme.mode)
        assertEquals("sos", app.sounds.patternId)
        assertEquals("On-device voice 1", app.settings.voice)
        assertEquals(listOf("Mom"), app.settings.recordSelected.toList())
        assertEquals("home", app.places.hereId)
    }

    @Test
    fun neverReadsASilentChoiceWhereANoticeIsNeeded() = runTest {
        val app = AppState()
        app.places.everyone = UiConsentAction.Quiet
        app.places.unknown = UiConsentAction.Quiet
        val rules = sample(app).repositories.settings.recordingRules.value.value
        assertEquals(ConsentAction.Announce, rules.everyone)
        assertEquals(ConsentAction.Announce, rules.unknown)
    }
}
