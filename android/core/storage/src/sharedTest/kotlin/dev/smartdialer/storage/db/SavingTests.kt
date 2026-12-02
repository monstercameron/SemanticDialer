package dev.smartdialer.storage.db

import dev.smartdialer.domain.data.NotesEdit
import dev.smartdialer.domain.data.NumberListImport
import dev.smartdialer.domain.data.SampleIdException
import dev.smartdialer.domain.voicemail.SavedVoicemailText
import dev.smartdialer.domain.voicemail.VoicemailTextProblem
import dev.smartdialer.domain.voicemail.voicemailId
import dev.smartdialer.model.AnswerStyle
import dev.smartdialer.model.AppearanceSettings
import dev.smartdialer.model.BackupSettings
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallRule
import dev.smartdialer.model.ColorSource
import dev.smartdialer.model.ColorStyle
import dev.smartdialer.model.ConsentAction
import dev.smartdialer.model.FavoritesLayout
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.Framing
import dev.smartdialer.model.GeoPoint
import dev.smartdialer.model.GestureSettings
import dev.smartdialer.model.Greeting
import dev.smartdialer.model.GreetingKind
import dev.smartdialer.model.InCallLayout
import dev.smartdialer.model.LetterStyle
import dev.smartdialer.model.LineId
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.NextStep
import dev.smartdialer.model.NoteId
import dev.smartdialer.model.NumberListKind
import dev.smartdialer.model.Party
import dev.smartdialer.model.PatternId
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.PersonSound
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.PlaceKind
import dev.smartdialer.model.PlaceSettings
import dev.smartdialer.model.PlaceTag
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.PortraitMedia
import dev.smartdialer.model.PortraitType
import dev.smartdialer.model.PresetArt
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
import dev.smartdialer.model.SAMPLE_ID_PREFIX
import dev.smartdialer.model.SavedCall
import dev.smartdialer.model.ScreenShape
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
import dev.smartdialer.model.Tone
import dev.smartdialer.model.ToneId
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.model.TypeLayout
import dev.smartdialer.model.UnknownCallerAction
import dev.smartdialer.model.VibrationPattern
import dev.smartdialer.model.VoiceId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalTime

private val time: Instant = Instant.parse("2026-12-01T18:00:00.123456789Z")

private fun savedCall(name: String = "Ada", minute: Long = 0) = SavedCall(
    Party.Known(PhoneNumber("(415) 555-0112"), PersonId("person-secret")),
    time.plusSeconds(minute * 60),
    Duration.ofSeconds(61, 5),
    name,
    PlaceTag(PlaceId("place-secret"), "Secret office"),
)

/** What survives, what stays hidden, and what happens to files, damaged rows and upgrades. */
abstract class SavingTests : DatabaseTest() {
    @Test
    fun everythingSavedIsReadBackAfterReopening() = runTest {
        val rig = openRig()
        val call = CallId("call")
        val ada = PersonId("ada")
        val notes = rig.repositories.notes
        notes.create(call, savedCall())
        listOf(
            NotesEdit.SetGeneratedSummary(listOf("a"), listOf(NextStep(StepId("s"), "step", true))),
            NotesEdit.AddSummaryPoint("b"),
            NotesEdit.SetNote("note"),
            NotesEdit.AddTimedNote(TimedNote(NoteId("n"), Duration.ofMillis(1500), "then")),
            NotesEdit.SetHighlight(LineId("l"), true),
            NotesEdit.AddTag("tag"),
        ).forEach { assertTrue(notes.apply(call, it)) }
        val line = TranscriptLine(LineId("l"), Duration.ofSeconds(2), Speaker.Assistant, "said", "meant")
        rig.repositories.transcripts.append(call, line, rig.live(call))
        val writtenNotes = notes.notes(call).first()
        assertEquals(1, writtenNotes?.consent?.size)
        val prefs = PersonPrefs(
            ada,
            "likes mornings",
            SimId("sim"),
            RegionCode("DE"),
            PersonSound(RingMode.Ring, ToneId("t"), PatternId("p"), true),
        )
        rig.repositories.personPrefs.update(ada) { prefs }
        val portrait = Portrait(
            ada,
            PortraitType.Video,
            TypeLayout.Poster,
            0xFF112233,
            PresetArt.Aurora,
            PortraitMedia(
                FileRef("video"),
                mapOf(ScreenShape.FoldOpen to Framing(2.5f, -0.5f, 1f)),
                Duration.ofSeconds(3),
                true,
                showAll = true,
                fileName = "Ada waving.mp4",
            ),
            LetterStyle.Light,
            nameAtBottom = true,
            matchColors = false,
            keepDuringCall = false,
            fullScreen = false,
            useAsContactPicture = true,
        )
        rig.repositories.portraits.save(portrait)
        val place = Place(
            PlaceId("gym"),
            "Gym",
            PlaceKind.Gym,
            RegionCode("US-OR"),
            GeoPoint(45.5, -122.6),
            75,
            true,
            "fitness",
        )
        rig.repositories.places.save(place)
        val rules = BlockingConfig(
            rules = listOf(
                CallRule(RuleId("1"), RuleMatch.Prefix("+1 900"), RuleAction.Block, RuleSchedule.Nights),
                CallRule(RuleId("2"), RuleMatch.Country(RegionCode("GB")), RuleAction.Screen, RuleSchedule.WorkHours),
                CallRule(RuleId("3"), RuleMatch.NotInContacts, RuleAction.Silence),
                CallRule(
                    RuleId("4"),
                    RuleMatch.Repeat(Duration.ofMinutes(9)),
                    RuleAction.Allow,
                    RuleSchedule.Custom(TimeWindow(LocalTime.of(23, 15), LocalTime.of(5, 45))),
                ),
                CallRule(RuleId("5"), RuleMatch.Pattern("+44 7[4-5]?? *|+1 900*"), RuleAction.Block),
            ),
            blockedNumbers = listOf(PhoneNumber("2125550199")),
            blockHidden = true,
            warnSpam = false,
            blockSpam = false,
        )
        rig.repositories.rules.save(rules)
        val pattern = VibrationPattern(PatternId("mine"), "Mine", Duration.ofMillis(100), listOf(3, 0, 1))
        rig.repositories.sounds.save(pattern)
        val tone = Tone(ToneId("song"), "Song", FileRef("song"), Duration.ofSeconds(12))
        rig.storage.toneWriter.saveTone(tone)

        rig.reopen()

        val repositories = rig.repositories
        assertEquals(writtenNotes, repositories.notes.notes(call).first())
        assertEquals(listOf(line), repositories.transcripts.lines(call).first())
        assertEquals(prefs, repositories.personPrefs.prefs(ada).first())
        assertEquals(portrait, repositories.portraits.portrait(ada).first())
        assertEquals(listOf(place), repositories.places.places().first())
        assertEquals(rules, repositories.rules.rules().first())
        assertEquals(pattern, repositories.sounds.catalog().first().patterns.last())
        assertEquals(tone, repositories.sounds.catalog().first().tones.last())
        assertTrue(rig.storage.problems.value.isEmpty())
    }

    @Test
    fun everySettingIsReadBackAfterReopening() = runTest {
        val rig = openRig()
        val appearance = AppearanceSettings(
            ThemeMode.Dark,
            ColorSource.Seed,
            SeedColor.Rose,
            SeedColor.Violet,
            ColorStyle.Cmf,
            AnswerStyle.Tap,
            FavoritesLayout.Grid,
            InCallLayout.LargePills,
        )
        val ring = RingSettings(RingMode.Silent, ToneId("a"), PatternId("b"), false)
        val gestures = GestureSettings(false, false)
        val screening = ScreeningSettings(
            UnknownCallerAction.Screen,
            SpamCallerAction.Ring,
            VoiceId("v"),
            "Hello",
            false,
            true,
        )
        val greeting = Greeting(GreetingKind.Spoken, FileRef("g"), Duration.ofSeconds(4), "Leave a message")
        val takeMessage = TakeMessageSettings(false, false, greeting, true, Greeting())
        val replies = ReplySettings(listOf("Later", "Busy"))
        val recording = RecordingSettings(false, true, setOf(PersonId("ada")), false, false, Retention.Year)
        val rules = RecordingRuleSettings(
            ConsentAction.Announce,
            ConsentAction.Off,
            ConsentAction.Off,
            setOf(RegionCode("US-TX")),
        )
        val places = PlaceSettings(false, PlaceId("gym"))
        val backup = BackupSettings(false)
        with(rig.repositories.settings) {
            this.appearance.update { appearance }
            this.ring.update { ring }
            this.gestures.update { gestures }
            this.screening.update { screening }
            this.takeMessage.update { takeMessage }
            this.replies.update { replies }
            this.recording.update { recording }
            this.recordingRules.update { rules }
            this.places.update { places }
            this.backup.update { backup }
        }

        rig.reopen()

        with(rig.repositories.settings) {
            assertEquals(appearance, this.appearance.value.value)
            assertEquals(ring, this.ring.value.value)
            assertEquals(gestures, this.gestures.value.value)
            assertEquals(screening, this.screening.value.value)
            assertEquals(takeMessage, this.takeMessage.value.value)
            assertEquals(replies, this.replies.value.value)
            assertEquals(recording, this.recording.value.value)
            assertEquals(rules, this.recordingRules.value.value)
            assertEquals(places, this.places.value.value)
            assertEquals(backup, this.backup.value.value)
        }
    }

    @Test
    fun noPrivateTextIsStoredOrLoggedInTheClear() = runTest {
        val rig = openRig()
        val call = CallId("call-secret")
        val person = PersonId("person-secret")
        rig.repositories.notes.create(call, savedCall("Secret name"))
        rig.repositories.notes.apply(call, NotesEdit.SetNote("secret note"))
        rig.repositories.transcripts.append(
            call,
            TranscriptLine(LineId("line-secret"), Duration.ZERO, Speaker.Them, "secret words"),
            rig.live(call),
        )
        val greeting = Greeting(text = "secret greeting", recording = FileRef("secret-greeting"))
        rig.repositories.settings.screening.update { it.copy(script = "secret script") }
        rig.repositories.settings.takeMessage.update { it.copy(greeting = greeting) }
        rig.repositories.settings.replies.update { ReplySettings(listOf("secret reply")) }
        rig.repositories.personPrefs.update(person) { it.copy(note = "secret habit") }
        rig.repositories.places.save(Place(PlaceId("place-secret"), "Secret office"))
        rig.repositories.rules.save(BlockingConfig(blockedNumbers = listOf(PhoneNumber("2125550199"))))
        rig.repositories.settings.recording.update { it.copy(selectedPeople = setOf(person)) }
        rig.storage.recordingWriter.startRecording(rig.grant(call), savedCall(), FileRef("audio-secret"), time)
        val list = FileRef("list")
        rig.imports[list] = "+14155550177,Secret caller".toByteArray()
        rig.repositories.rules.importNumberList(NumberListKind.CallerNames, list, "secret-file.csv")
        assertEquals(1, rig.repositories.notes.search("secret", 5).size)
        rig.damage(Tables.PLACE)
        rig.reopen()
        rig.repositories.places.places().first()

        val secrets = listOf("secret", "Secret", "5550112", "555-0112", "5550199", "5550177", "US-CA")
        val stored = rig.environment.storedBytes()
        assertTrue(stored.isNotEmpty())
        secrets.forEach { secret ->
            assertFalse(secret, stored.any { it.holds(secret.toByteArray()) })
            assertFalse(secret, rig.logged.any { secret in it })
        }
        assertTrue(rig.logged.isNotEmpty())
    }

    private fun ByteArray.holds(part: ByteArray): Boolean =
        (0..size - part.size).any { start -> part.indices.all { this[start + it] == part[it] } }

    @Test
    fun searchFollowsLaterChanges() = runTest {
        val rig = openRig()
        val notes = rig.repositories.notes
        val first = CallId("first")
        val second = CallId("second")
        notes.create(first, savedCall(minute = 1))
        assertTrue(notes.search("apple", 5).isEmpty())

        notes.apply(first, NotesEdit.SetNote("apple"))
        notes.create(second, savedCall(minute = 2))
        rig.repositories.transcripts.append(
            second,
            TranscriptLine(LineId("l"), Duration.ZERO, Speaker.Me, "apple pie"),
            rig.live(second),
        )
        assertEquals(listOf(second, first), notes.search("apple", 5).map { it.call })

        rig.repositories.transcripts.delete(second)
        notes.delete(first)
        assertTrue(notes.search("apple", 5).isEmpty())

        val ada = PersonId("ada")
        val prefs = rig.repositories.personPrefs
        prefs.update(ada) { it.copy(note = "pear") }
        assertEquals(1, prefs.searchNotes("pear", 5).size)
        prefs.update(ada) { PersonPrefs(ada) }
        assertTrue(prefs.searchNotes("pear", 5).isEmpty())
    }

    @Test
    fun pagesSkipUnreadableRowsAndLaterWritesGoToNewRows() = runTest {
        val rig = openRig()
        val notes = rig.repositories.notes
        val calls = (1L..450L).map { CallId("call-$it").also { id -> notes.create(id, savedCall(minute = it)) } }
        rig.rows(Tables.NOTES).takeLast(2).forEach { rig.damage(Tables.NOTES, mapOf("id" to it.id)) }
        rig.reopen()
        val repository = rig.repositories.notes

        assertEquals(calls.dropLast(2).takeLast(3).reversed(), repository.list(limit = 3).first().map { it.id })
        assertEquals(300, repository.list(limit = 300).first().size)
        assertEquals(448, repository.list(limit = Int.MAX_VALUE).first().size)

        val broken = calls.last()
        assertNull(repository.notes(broken).first())
        assertFalse(repository.apply(broken, NotesEdit.SetNote("x")))
        val before = rig.rows(Tables.NOTES).last().blob("body")
        repository.create(broken, savedCall(minute = 450))
        assertNotNull(repository.notes(broken).first())
        assertEquals(451, rig.rows(Tables.NOTES).size)
        assertTrue(rig.rows(Tables.NOTES).any { it.blob("body").contentEquals(before) })
    }

    @Test
    fun aRowMovedToAnotherItemIsUnreadable() = runTest {
        val rig = openRig()
        rig.repositories.places.save(Place(PlaceId("a"), "A"))
        rig.repositories.places.save(Place(PlaceId("b"), "B"))
        val (first, second) = rig.rows(Tables.PLACE)

        rig.database.update(Tables.PLACE, mapOf("body" to first.blob("body")), mapOf("id" to second.id))
        rig.reopen()

        assertEquals(listOf("A"), rig.repositories.places.places().first().map { it.name })
    }

    @Test
    fun deletedAudioIsRemovedNowOrWhenOpenedAgain() = runTest {
        val rig = openRig()
        val call = CallId("call")
        val writer = rig.storage.recordingWriter
        val first = writer.startRecording(rig.grant(call), savedCall(), FileRef("one"), time)
        val second = writer.startRecording(rig.grant(call), savedCall(), FileRef("two"), time)

        rig.repositories.recordings.delete(first.id)
        assertEquals(listOf(FileRef("one")), rig.deleted)
        assertEquals(1, rig.storage.recordingWriter.consent(call).first().size)

        rig.filesCanBeDeleted = false
        rig.repositories.recordings.delete(second.id)
        assertEquals(1, rig.rows(Tables.FILE_DELETE).size)
        // Nothing else was saved about the call, so its consent record goes too.
        assertTrue(rig.rows(Tables.CONSENT).isEmpty())
        // A file still waiting to be removed cannot be given to something new.
        val reuse = runCatching { writer.startRecording(rig.grant(call), savedCall(), FileRef("two"), time) }
        assertTrue(reuse.exceptionOrNull() is FileInUseException)

        rig.filesCanBeDeleted = true
        rig.reopen()
        assertEquals(listOf(FileRef("one"), FileRef("two")), rig.deleted)
        assertTrue(rig.rows(Tables.FILE_DELETE).isEmpty())
    }

    @Test
    fun theLastRecordingTakesTheTranscriptWithItInTheSameWrite() = runTest {
        val rig = openRig()
        val call = CallId("call")
        val writer = rig.storage.recordingWriter
        val first = writer.startRecording(rig.grant(call), savedCall(), FileRef("one"), time)
        val second = writer.startRecording(rig.grant(call), savedCall(), FileRef("two"), time)
        rig.repositories.transcripts.append(
            call,
            TranscriptLine(LineId("l"), Duration.ZERO, Speaker.Them, "some words"),
            rig.live(call),
        )

        // With one recording left, the words stay.
        rig.repositories.recordings.delete(first.id)
        assertEquals(1, rig.repositories.transcripts.lines(call).first().size)

        // The last one goes, and the words go in that same write, with no second call needed.
        rig.repositories.recordings.delete(second.id)
        assertTrue(rig.repositories.transcripts.lines(call).first().isEmpty())
    }

    @Test
    fun deletingATonePutsWhoeverUsedItBack() = runTest {
        val rig = openRig()
        val tone = Tone(ToneId("mine"), "Mine", FileRef("one"))
        val tones = rig.storage.toneWriter
        tones.saveTone(tone)
        tones.saveTone(tone.copy(file = FileRef("two")))
        assertEquals(listOf(FileRef("one")), rig.deleted)
        val ada = PersonId("ada")
        rig.repositories.settings.ring.update { it.copy(tone = tone.id) }
        rig.repositories.personPrefs.update(ada) { it.copy(sound = PersonSound(tone = tone.id)) }

        tones.deleteTone(tone.id)

        assertEquals(RingSettings().tone, rig.repositories.settings.ring.value.value.tone)
        assertEquals(PersonPrefs(ada), rig.repositories.personPrefs.prefs(ada).first())
        assertEquals(listOf(FileRef("one"), FileRef("two")), rig.deleted)
        assertEquals(1, rig.repositories.sounds.catalog().first().tones.size)
    }

    @Test
    fun importedListsReplaceEachOtherAndAreLookedUp() = runTest {
        val rig = openRig()
        val rules = rig.repositories.rules
        suspend fun import(text: ByteArray): NumberListImport {
            val file = FileRef("list")
            rig.imports[file] = text
            return rules.importNumberList(NumberListKind.CallerNames, file, "names.csv")
        }
        import("number,name\r\n\"+1 (415) 555-0112\",\"Smith, Ann\"\r\n2125550100;Old\n".toByteArray())

        suspend fun name(number: String, northAmerican: Boolean = false) =
            rig.storage.numbers.lookup(NumberListKind.CallerNames, PhoneNumber(number), northAmerican)?.name
        assertEquals("Smith, Ann", name("+14155550112"))
        assertNull(name("4155550112"))
        assertEquals("Smith, Ann", name("415-555-0112", northAmerican = true))
        assertNull(rig.storage.numbers.lookup(NumberListKind.Spam, PhoneNumber("2125550100")))
        assertEquals(1, rules.numberLists().first().single().rejected)

        listOf(byteArrayOf(0, 1, 2), byteArrayOf(-1, -2), "no numbers here".toByteArray(), ByteArray(0)).forEach {
            assertEquals(NumberListImport.Unreadable, import(it))
        }
        assertEquals("Old", name("2125550100"))

        import("2125550101".toByteArray())
        assertNull(name("2125550100"))
        assertEquals(1, rig.rows(Tables.NUMBER_ENTRY).size)
    }

    @Test
    fun aLostKeyLeavesEverythingAsItWas() = runTest {
        val rig = openRig()
        rig.repositories.places.save(Place(PlaceId("home"), "Home"))
        val before = rig.rows(Tables.PLACE).single().blob("body")
        val wrapped = rig.rows(Tables.DATA_KEY).single().blob("wrapped")
        rig.storage.close()

        rig.environment.loseKey()
        val result = rig.tryOpen()

        assertEquals(OpenResult.Unavailable(UnavailableReason.KeyUnavailable), result)
        val database = rig.environment.opener.open(MIGRATIONS)
        assertTrue(before.contentEquals(database.select(Tables.PLACE).single().blob("body")))
        assertTrue(wrapped.contentEquals(database.select(Tables.DATA_KEY).single().blob("wrapped")))
        database.close()
    }

    @Test
    fun aMissingDataKeyIsNeverReplaced() = runTest {
        val rig = openRig()
        rig.repositories.places.save(Place(PlaceId("home"), "Home"))
        rig.database.delete(Tables.DATA_KEY, emptyMap())
        rig.storage.close()

        assertEquals(OpenResult.Unavailable(UnavailableReason.KeyUnavailable), rig.tryOpen())

        val database = rig.environment.opener.open(MIGRATIONS)
        assertTrue(database.select(Tables.DATA_KEY).isEmpty())
        database.close()
    }

    @Test
    fun anUpgradeKeepsDataAndAnOlderAppLeavesItAlone() = runTest {
        val rig = openRig()
        val call = CallId("call")
        rig.repositories.notes.create(call, savedCall())
        val latest = MIGRATIONS.last().version
        val upgraded = MIGRATIONS + Migration(
            latest + 1,
            listOf(
                SchemaStep.AddColumn(Tables.NOTES, Column("added", ColumnType.Integer, default = 4)),
                SchemaStep.CreateTable("later", listOf(Column("text", ColumnType.Text))),
                SchemaStep.CreateIndex("later_text", "later", listOf("text")),
            ),
        )

        rig.reopen(upgraded)

        assertEquals(savedCall(), rig.repositories.notes.notes(call).first()?.call)
        assertEquals(4L, rig.rows(Tables.NOTES).single().long("added"))
        rig.repositories.notes.create(CallId("another"), savedCall())
        rig.storage.close()
        assertEquals(OpenResult.Unavailable(UnavailableReason.DatabaseUnreadable), rig.tryOpen())
        rig.open(upgraded)
        assertEquals(2, rig.repositories.notes.list(limit = 5).first().size)
    }

    @Test
    fun addingContactPictureOwnershipPreservesExistingPortraits() = runTest {
        val rig = Rig(this, environment()).open(MIGRATIONS.filter { it.version <= 3 })
        val portrait = Portrait(PersonId("ada"), PortraitType.Preset, preset = PresetArt.Aurora)
        rig.repositories.portraits.save(portrait)
        val oldBody = rig.rows(Tables.PORTRAIT).single().blob("body")

        rig.reopen()

        assertTrue(oldBody.contentEquals(rig.rows(Tables.PORTRAIT).single().blob("body")))
        assertEquals(portrait, rig.repositories.portraits.portrait(portrait.person).first())
        assertFalse(rig.repositories.portraits.portrait(portrait.person).first().useAsContactPicture)
        assertNull(rig.storage.contactPictureOwner(42L, create = false))
        val tag = rig.storage.contactPictureOwner(42L, create = true)
        assertNotNull(tag)
        rig.reopen()
        assertEquals(tag, rig.storage.contactPictureOwner(42L, create = false))
        assertEquals(tag, rig.storage.contactPictureOwner(42L, create = true))
    }

    @Test
    fun voicemailWordsAreSealedSurviveReopeningAndCanBeDeleted() = runTest {
        val rig = openRig()
        val id = voicemailId(7)
        val written = SavedVoicemailText(id, Instant.ofEpochMilli(5), "Secret words")
        val waiting = SavedVoicemailText(
            voicemailId(8),
            Instant.ofEpochMilli(6),
            attempts = 2,
            problem = VoicemailTextProblem.NoModel,
        )
        val texts = rig.storage.voicemailTexts
        texts.save(written.copy(text = null, attempts = 1))
        // Saving it again replaces it.
        texts.save(written)
        texts.save(waiting)
        assertEquals(mapOf(id to written, waiting.id to waiting), texts.texts().first())
        assertEquals(mapOf(waiting.id to waiting), texts.textsFor(setOf(waiting.id)).first())
        texts.updateIfCurrent(written.copy(text = "Outdated"), replacement = null)
        assertEquals(written, texts.textsFor(setOf(id)).first()[id])
        assertFalse(rig.environment.storedBytes().any { it.holds("Secret words".toByteArray()) })
        assertFalse(rig.environment.storedBytes().any { it.holds("voicemail:7".toByteArray()) })

        rig.reopen()
        assertEquals(written, rig.storage.voicemailTexts.texts().first()[id])
        rig.storage.voicemailTexts.delete(id)
        rig.storage.voicemailTexts.delete(id)

        assertEquals(setOf(waiting.id), rig.storage.voicemailTexts.texts().first().keys)
        assertEquals(1, rig.rows(Tables.VOICEMAIL_TEXT).size)
        val sample = runCatching {
            rig.storage.voicemailTexts.save(written.copy(id = MessageId(SAMPLE_ID_PREFIX + "message")))
        }
        assertTrue(sample.exceptionOrNull() is SampleIdException)
    }

    @Test
    fun callPlaceTagsAreSealedAndSurviveReopening() = runTest {
        val rig = openRig()
        val home = PlaceTag(PlaceId("home"), "Secret home")
        val tags = rig.storage.callPlaces
        tags.tag(setOf(CallId("log:1:a"), CallId("log:2:a")), Instant.ofEpochMilli(1), home)
        // Tagging a call again changes it and adds nothing.
        tags.tag(setOf(CallId("log:1:a")), Instant.ofEpochMilli(1), home.copy(name = "Home"))
        assertEquals(
            mapOf(CallId("log:1:a") to home.copy(name = "Home"), CallId("log:2:a") to home.copy(name = "Home")),
            tags.tags().first(),
        )
        val stored = rig.environment.storedBytes()
        assertFalse(stored.any { it.holds("Secret home".toByteArray()) })

        rig.reopen()
        assertEquals(2, rig.storage.callPlaces.tags().first().size)
        val sample = runCatching {
            rig.storage.callPlaces.tag(setOf(CallId(SAMPLE_ID_PREFIX + "call")), Instant.EPOCH, home)
        }
        assertTrue(sample.exceptionOrNull() is SampleIdException)
    }

    @Test
    fun theLimitOnPlaceTagsCountsCallsNotTheirIds() = runTest {
        val rig = openRig()
        val home = PlaceTag(PlaceId("home"), "Home")
        val calls = KEPT_CALL_PLACES + 5
        repeat(calls) { index ->
            val tags = rig.storage.callPlaces
            // As the app does it: first under the creation time, then under the connection time too.
            tags.tag(setOf(CallId("log:$index:made")), Instant.ofEpochMilli(index.toLong()), home)
            tags.tag(
                setOf(CallId("log:$index:made"), CallId("log:$index:connected")),
                Instant.ofEpochMilli(index.toLong()),
                home,
            )
        }

        assertEquals(KEPT_CALL_PLACES, rig.rows(Tables.CALL_PLACE).size)
        val tagged = rig.storage.callPlaces.tags().first()
        assertEquals(KEPT_CALL_PLACES * 2, tagged.size)
        (calls - KEPT_CALL_PLACES until calls).forEach {
            assertTrue("call $it", CallId("log:$it:made") in tagged && CallId("log:$it:connected") in tagged)
        }
        assertFalse(CallId("log:0:made") in tagged)
    }

    /** A row as older versions wrote it: one for each id of a call. */
    private fun Rig.olderTag(core: ColumnCipher, id: String, time: Long, name: String) {
        val item = core.hash("callPlace", id)
        val plain = Codec.write(mapOf("call" to id, "place" to "home", "name" to name))
        database.insert(
            Tables.CALL_PLACE,
            mapOf(
                "item" to item,
                "live" to 1L,
                "time" to time,
                "body" to core.seal(plain, Tables.CALL_PLACE.toByteArray() + 0 + item),
            ),
        )
    }

    @Test
    fun olderPlaceTagsBecomeOneRowForEachCallWithoutLosingAnId() = runTest {
        val rig = openRig()
        val wrapped = rig.rows(Tables.DATA_KEY).single().blob("wrapped")
        val cipher = ColumnCipher(rig.environment.wrapper.unwrap(wrapped))
        // 1,500 calls saved as 3,000 rows: more than the limit, but not more calls than it.
        repeat(1_500) { index ->
            rig.olderTag(cipher, "log:$index:made", index.toLong(), "Home")
            rig.olderTag(cipher, "log:$index:connected", index.toLong(), "Home")
        }
        rig.olderTag(cipher, "log:alone", 90_000, "Work")
        rig.reopen()
        val before = rig.storage.callPlaces.tags().first()
        assertEquals(3_001, before.size)

        val office = PlaceTag(PlaceId("office"), "Office")
        rig.storage.callPlaces.tag(setOf(CallId("log:new")), Instant.ofEpochMilli(100_000), office)

        assertEquals(1_502, rig.rows(Tables.CALL_PLACE).size)
        rig.reopen()
        assertEquals(before + (CallId("log:new") to office), rig.storage.callPlaces.tags().first())
        // One of the joined calls is tagged again, by either id, and stays one row.
        val home = PlaceTag(PlaceId("home"), "Home")
        rig.storage.callPlaces.tag(setOf(CallId("log:7:connected")), Instant.ofEpochMilli(7), home)
        assertEquals(1_502, rig.rows(Tables.CALL_PLACE).size)
        assertEquals(3_002, rig.storage.callPlaces.tags().first().size)
    }

    @Test
    fun aWriteThatFailsSavesNothing() = runTest {
        val rig = openRig()
        val ada = PersonId("ada")
        val failed = runCatching {
            rig.database.transaction {
                rig.database.insert(Tables.ACK, mapOf("table_name" to "x", "row_id" to 1L))
                error("stop")
            }
        }

        assertTrue(failed.isFailure)
        assertTrue(rig.rows(Tables.ACK).isEmpty())
        runCatching { rig.repositories.personPrefs.update(ada) { error("no") } }
        assertTrue(rig.rows(Tables.PERSON_PREF).isEmpty())
    }
}
