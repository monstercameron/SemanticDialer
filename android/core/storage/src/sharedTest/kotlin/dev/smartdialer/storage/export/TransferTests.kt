package dev.smartdialer.storage.export

import dev.smartdialer.domain.data.NotesEdit
import dev.smartdialer.domain.export.ApplyResult
import dev.smartdialer.domain.export.ExportCategory
import dev.smartdialer.domain.export.ExportFormat
import dev.smartdialer.domain.export.ExportInputStream
import dev.smartdialer.domain.export.ExportOptions
import dev.smartdialer.domain.export.ExportResult
import dev.smartdialer.domain.export.HistoryCall
import dev.smartdialer.domain.export.HistoryKind
import dev.smartdialer.domain.export.HistoryLine
import dev.smartdialer.domain.export.HistoryPresentation
import dev.smartdialer.domain.export.ImportMode
import dev.smartdialer.domain.export.LeftOut
import dev.smartdialer.domain.export.MediaKind
import dev.smartdialer.domain.export.ReadResult
import dev.smartdialer.domain.export.TransferFailure
import dev.smartdialer.domain.export.TransferProgress
import dev.smartdialer.domain.export.TransferStage
import dev.smartdialer.domain.export.UnreadableArea
import dev.smartdialer.domain.export.identity
import dev.smartdialer.model.CallId
import dev.smartdialer.model.ConsentAction
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.LineId
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.PatternId
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.RecordingRuleSettings
import dev.smartdialer.model.ReplySettings
import dev.smartdialer.model.SimId
import dev.smartdialer.model.ThemeMode
import dev.smartdialer.model.Tone
import dev.smartdialer.model.ToneId
import dev.smartdialer.model.VibrationPattern
import dev.smartdialer.storage.db.DatabaseTest
import dev.smartdialer.storage.db.GuardedArea
import dev.smartdialer.storage.db.Rig
import dev.smartdialer.storage.db.SavedConsent
import dev.smartdialer.storage.db.SavedLine
import dev.smartdialer.storage.db.Tables
import dev.smartdialer.storage.db.portraitLayout
import dev.smartdialer.testing.SequentialIds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.Duration
import java.util.Base64

/** Export and import against a real storage. A subclass says where the database lives. */
abstract class TransferTests : DatabaseTest() {
    private val folders = mutableListOf<TestMedia>()

    /** The contacts these phones share, as when they sync them: the same keys on each. */
    private val synced = TestContacts()

    @After
    fun removeFolders() {
        folders.forEach { it.destroy() }
    }

    /** A phone with its own database, key, ids and files. */
    private suspend fun TestScope.phone(name: String = "a"): Phone {
        val rig = Rig(this, environment(), SequentialIds(name)).open()
        return Phone(rig, TestMedia().also(folders::add), synced)
    }

    private suspend fun TestScope.filled(vararg tags: String, name: String = "a"): Phone {
        val phone = phone(name)
        tags.forEachIndexed { index, tag -> phone.fill(tag, index.toLong() * 10) }
        return phone
    }

    private fun Phone.assertUntouched(before: List<String>) {
        assertEquals(before, rows())
        assertTrue("Marks left: ${marks().size}", marks().isEmpty())
        media.made.forEach { assertTrue("$it must be removed", it in rig.deleted) }
    }

    // ---- Round trips --------------------------------------------------------------------------

    @Test
    fun everythingArrivesOnAnotherPhone() = runTest {
        val old = filled("one", "two")
        val expected = old.shown(listOf("one", "two"))
        val file = old.export()

        ImportMode.entries.forEach { mode ->
            val new = phone("new-$mode")
            val report = new.import(file, mode)

            assertEquals("$mode", expected, new.shown(listOf("one", "two")))
            assertTrue(report.kept.toString(), report.kept.isEmpty())
            assertEquals(2, report.saved[ExportCategory.Recordings])
            assertEquals(4, report.saved[ExportCategory.Messages])
            assertTrue(new.marks().isEmpty())
            assertTrue(new.rig.deleted.isEmpty())
            assertTrue(new.rig.storage.problems.value.isEmpty())

            new.rig.reopen()
            val reopened = Phone(new.rig, new.media, synced)
            assertEquals("$mode", expected, reopened.shown(listOf("one", "two")))
        }
        // Nothing on the first phone changed.
        assertEquals(expected, old.shown(listOf("one", "two")))
        assertTrue(old.rig.deleted.isEmpty())
    }

    @Test
    fun theContactPictureChoiceTravelsWithThePortrait() = runTest {
        val old = filled("one")
        val before = old.repositories.portraits.saved().first().values.single()
        val chosen = before.copy(useAsContactPicture = true)
        old.repositories.portraits.save(chosen)
        assertNotNull(old.rig.storage.contactPictureOwner(7L, create = true))
        val new = phone("new")

        new.import(old.export(), ImportMode.Replace)

        assertTrue(new.repositories.portraits.saved().first().values.single().useAsContactPicture)
        assertNull(new.rig.storage.contactPictureOwner(7L, create = false))
        val olderFileFields = portraitLayout.write(chosen) - "useAsContactPicture"
        assertEquals(before, portraitLayout.read(olderFileFields))
    }

    @Test
    fun aRecordingCutShortArrivesAsItWas() = runTest {
        val old = filled("one")
        val id = old.repositories.recordings.recordings(10).first().single().id
        assertTrue(old.rig.storage.recordingWriter.interruptRecording(id, Duration.ofSeconds(7)))
        val expected = old.shown(listOf("one"))

        val new = phone("b")
        new.import(old.export())

        assertEquals(expected, new.shown(listOf("one")))
        val arrived = new.repositories.recordings.recordings(10).first().single()
        assertFalse(arrived.complete)
        assertEquals(Duration.ofSeconds(7), arrived.duration)
    }

    @Test
    fun theResultSaysWhatTheFileHolds() = runTest {
        val old = filled("one")
        val out = ByteArrayOutputStream()
        val progress = mutableListOf<TransferProgress>()

        val result = old.transfer.export(out, secret, onProgress = progress::add) as ExportResult.Done

        val counts = result.contents.counts
        assertEquals(10, counts[ExportCategory.Settings])
        assertEquals(1, counts[ExportCategory.CallNotes])
        assertEquals(2, counts[ExportCategory.TranscriptLines])
        assertEquals(1, counts[ExportCategory.Recordings])
        assertEquals(2, counts[ExportCategory.Messages])
        assertEquals(2, counts[ExportCategory.BlockingRules])
        assertEquals(LeftOut(), result.leftOut)
        assertEquals(old.rig.time.now(), result.contents.createdAt)
        val fileBytes = listOf("recording", "taken", "voicemail", "tone", "portrait", "greeting")
            .sumOf { TestMedia.content("$it-one").size.toLong() }
        assertEquals(TransferStage.Preparing, progress.first().stage)
        assertEquals(TransferProgress(TransferStage.Copying, fileBytes, fileBytes), progress.last())
        assertEquals(progress.map { it.bytesDone }.sorted(), progress.map { it.bytesDone })

        val new = phone("new")
        val reading = mutableListOf<TransferProgress>()
        val ready = new.transfer.read(out.toByteArray().inputStream(), secret, reading::add) as ReadResult.Ready
        assertEquals(result.contents, ready.pending.contents)
        assertEquals(progress.last(), reading.last())
        ready.pending.discard()
    }

    @Test
    fun theFileShowsNothingPrivate() = runTest {
        val file = filled("one").export()
        val text = String(file, Charsets.ISO_8859_1)

        listOf(SPOKEN, "person-one", "Office", "recording", "4155550112").forEach {
            assertFalse(it, it in text)
        }
    }

    @Test
    fun boxesLeaveOutAudioAndWords() = runTest {
        val old = filled("one")

        suspend fun content(options: ExportOptions) =
            String(ExportInputStream(old.export(options).inputStream(), secret).readBytes(), Charsets.ISO_8859_1)

        val audio = listOf("recording-one", "taken-one", "voicemail-one")
            .map { String(TestMedia.content(it).copyOf(TEST_CHUNK), Charsets.ISO_8859_1) }
        val full = content(ExportOptions())
        assertTrue(SPOKEN in full && "corrected one" in full)

        val quiet = content(ExportOptions(includeRecordings = false))
        assertTrue(SPOKEN in quiet && quiet.length < full.length)
        assertFalse(audio.any { chunk -> chunk.take(32) in quiet })

        val wordless = content(ExportOptions(includeTranscripts = false))
        assertFalse(SPOKEN in wordless || "corrected one" in wordless || "reply one" in wordless)

        val new = phone("new")
        new.import(old.export(ExportOptions(includeRecordings = false, includeTranscripts = false)))

        assertTrue(new.repositories.recordings.recordings(10).first().isEmpty())
        assertTrue(new.repositories.transcripts.lines(callOf("one")).first().isEmpty())
        val messages = new.repositories.messages.messages(limit = 10).first()
        assertEquals(2, messages.size)
        assertTrue(messages.all { it.audio == null && it.transcript == null })
        // Notes and the rest of the setup still come, the greeting recording included.
        assertEquals(
            old.repositories.notes.notes(callOf("one")).first(),
            new.repositories.notes.notes(callOf("one")).first(),
        )
        val greeting = new.repositories.settings.takeMessage.value.value.greeting.recording!!
        assertArrayEquals(TestMedia.content("greeting-one"), new.media.bytes(greeting))
        assertEquals(3, new.media.made.size)
    }

    @Test
    fun anEmptyPhoneExportsAnEmptyFileThatReplacesWithNothing() = runTest {
        val file = phone("empty").export()
        val other = filled("one", name = "other")

        other.import(file, ImportMode.Replace)

        val shown = other.shown(listOf("one"))
        val untouched = phone("untouched").shown(listOf("one"))
        assertEquals(untouched, shown)
        assertTrue(other.marks().isEmpty())
        assertEquals(6, other.rig.deleted.distinct().size)
    }

    // ---- Merge and replace --------------------------------------------------------------------

    @Test
    fun mergingAddsWhatIsMissingAndKeepsWhatIsHere() = runTest {
        val old = filled("one", "shared", name = "old")
        val new = filled("two", "shared", name = "new")
        val shared = callOf("shared")
        old.repositories.notes.apply(shared, NotesEdit.SetNote("the old note"))
        new.repositories.notes.apply(shared, NotesEdit.SetNote("the new note"))
        val person = PersonId("person-shared")
        old.repositories.personPrefs.update(person) { it.copy(note = "old words", sim = SimId("old-sim")) }
        old.repositories.places.save(Place(PlaceId("place-shared"), "Old name", neverRecord = true))
        old.repositories.settings.recordingRules.update { RecordingRuleSettings(unknown = ConsentAction.Off) }
        new.repositories.settings.replies.update { ReplySettings(listOf("mine")) }
        val before = new.shown(listOf("one", "two", "shared"))

        val report = new.import(old.export())

        val repositories = new.repositories
        assertEquals("the new note", repositories.notes.notes(shared).first()?.note)
        assertEquals("note one", repositories.notes.notes(callOf("one")).first()?.note)
        assertEquals("note two", repositories.notes.notes(callOf("two")).first()?.note)
        assertEquals(
            PersonPrefs(
                person,
                "likes shared",
                SimId("old-sim"),
                old.repositories.personPrefs.prefs(person).first().region,
            ),
            repositories.personPrefs.prefs(person).first(),
        )
        val places = repositories.places.places().first()
        assertEquals(listOf("place-two", "place-shared", "place-one"), places.map { it.id.value })
        assertEquals("Office shared", places[1].name)
        assertTrue(places[1].neverRecord)
        assertEquals(
            listOf("rule-two", "rule-shared", "rule-one"),
            repositories.rules.rules().first().rules.map { it.id.value },
        )
        assertEquals(ReplySettings(listOf("mine")), repositories.settings.replies.value.value)
        assertEquals(
            RecordingRuleSettings(oneParty = ConsentAction.Announce, unknown = ConsentAction.Off),
            repositories.settings.recordingRules.value.value,
        )
        assertEquals(before["ring"], repositories.settings.ring.value.value)
        assertEquals(2, repositories.transcripts.lines(shared).first().size)
        // Each phone made its own recording of the shared call.
        assertEquals(2, repositories.recordings.forCall(shared).first().size)
        assertEquals(1, report.saved[ExportCategory.CallNotes])
        assertEquals(1, report.kept[ExportCategory.CallNotes])
        assertEquals(2, report.kept[ExportCategory.TranscriptLines])
        assertTrue(new.marks().isEmpty())
        // Only files that came with the import and were not needed are removed.
        assertTrue(new.rig.deleted.isNotEmpty())
        assertTrue(new.rig.deleted.all { it in new.media.made })
        val hits = repositories.notes.search("note one", 10)
        assertEquals(listOf(callOf("one")), hits.map { it.call })
    }

    @Test
    fun mergingTheSameFileAgainChangesNothing() = runTest {
        val file = filled("one", name = "old").export()
        val new = filled("two", name = "new")
        new.import(file)
        val shown = new.shown(listOf("one", "two"))
        val rows = new.rows()
        val deletedBefore = new.rig.deleted.size
        val madeBefore = new.media.made.size

        val report = new.import(file)

        assertTrue(report.saved.toString(), report.saved.isEmpty())
        assertEquals(shown, new.shown(listOf("one", "two")))
        assertEquals(rows, new.rows())
        val again = new.media.made.drop(madeBefore)
        assertEquals(again.toSet(), new.rig.deleted.drop(deletedBefore).toSet())
    }

    @Test
    fun replacingPutsTheFileInPlaceOfEverything() = runTest {
        val old = filled("one", name = "old")
        val file = old.export()
        val new = filled("two", name = "new")
        new.repositories.settings.replies.update { ReplySettings(listOf("mine")) }
        val own = listOf("recording", "taken", "voicemail", "tone", "portrait", "greeting")
            .map { FileRef("$it-two") }
        assertEquals(1, new.repositories.notes.search("note two", 10).size)

        new.import(file, ImportMode.Replace)

        assertEquals(old.shown(listOf("one", "two")), new.shown(listOf("one", "two")))
        assertEquals(own.toSet(), new.rig.deleted.toSet())
        assertTrue(new.marks().isEmpty())
        assertTrue(new.repositories.notes.search("note two", 10).isEmpty())
        assertEquals(1, new.repositories.notes.search("note one", 10).size)
        assertTrue(new.repositories.personPrefs.searchNotes("likes two", 10).isEmpty())
        // The consent records of what is gone are gone too.
        assertTrue(new.rig.storage.recordingWriter.consent(callOf("two")).first().isEmpty())
        assertEquals(old.rig.rows(Tables.CONSENT).size, new.rig.rows(Tables.CONSENT).size)
    }

    @Test
    fun replacingWithAFileWithoutAudioOrWordsKeepsThisPhones() = runTest {
        val old = filled("one", name = "old")
        val withoutBoth = old.export(ExportOptions(includeRecordings = false, includeTranscripts = false))
        val new = filled("two", name = "new")
        val recordings = new.repositories.recordings.recordings(10).first()
        val lines = new.repositories.transcripts.lines(callOf("two")).first()
        val messages = new.repositories.messages.messages(limit = 10).first()

        val report = new.import(withoutBoth, ImportMode.Replace)

        assertEquals(ExportOptions(includeRecordings = false, includeTranscripts = false), report.fileOptions)
        assertFalse(report.complete)
        assertEquals(recordings, new.repositories.recordings.recordings(10).first())
        assertEquals(lines, new.repositories.transcripts.lines(callOf("two")).first())
        val after = new.repositories.messages.messages(limit = 10).first()
        assertTrue(after.containsAll(messages))
        assertEquals(4, after.size)
        val notes = new.repositories.notes.notes(callOf("two")).first()
        assertEquals("note two", notes?.note)
        assertEquals(setOf(LineId("line-two-1")), notes?.highlights)
        assertFalse(FileRef("recording-two") in new.rig.deleted)
        assertFalse(FileRef("taken-two") in new.rig.deleted)
        assertTrue(FileRef("tone-two") in new.rig.deleted)
        assertTrue(new.rig.storage.problems.value.isEmpty())
    }

    @Test
    fun replacingWithAnIncompleteFileKeepsTheReceivingPhonesMedia() = runTest {
        val old = filled("one", name = "old")
        val new = phone("new")
        new.import(old.export())
        val keptRecording = new.repositories.recordings.forCall(callOf("one")).first().single()
        val keptMessage = new.repositories.messages.message(MessageId("taken-one")).first()
        old.fill("two", minute = 10)
        old.media.remove(FileRef("recording-one"))
        old.media.remove(FileRef("taken-one"))

        val report = new.import(old.export(), ImportMode.Replace)

        assertTrue(report.replacementSkipped)
        assertFalse(report.complete)
        assertEquals(
            LeftOut(missingFiles = 2, lostFiles = mapOf(MediaKind.Recording to 1, MediaKind.Message to 1)),
            report.omissions,
        )
        assertEquals(keptRecording, new.repositories.recordings.forCall(callOf("one")).first().single())
        assertEquals(keptMessage, new.repositories.messages.message(MessageId("taken-one")).first())
        assertArrayEquals(TestMedia.content("recording-one"), new.media.bytes(keptRecording.audio))
        assertTrue(keptRecording.audio !in new.rig.deleted)
        assertEquals(1, new.repositories.recordings.forCall(callOf("two")).first().size)
    }

    @Test
    fun aLaterFullerFileBringsTheAudioAndWords() = runTest {
        val old = filled("one", name = "old")
        val new = phone("new")
        new.import(old.export(ExportOptions(includeRecordings = false, includeTranscripts = false)))

        new.import(old.export())

        assertEquals(old.shown(listOf("one")), new.shown(listOf("one")))
        assertTrue(new.marks().isEmpty())
    }

    @Test
    fun replacingKeepsRowsItCannotRead() = runTest {
        val file = filled("one", name = "old").export()
        val new = filled("two", name = "new")
        new.rig.damage(Tables.NOTES)
        new.rig.damage(Tables.RECORDING)
        val unreadable = new.rig.rows(Tables.NOTES).single().blob("body")

        new.import(file, ImportMode.Replace)

        assertEquals(1, new.rig.rows(Tables.NOTES, mapOf("live" to 0L)).size)
        assertArrayEquals(unreadable, new.rig.rows(Tables.NOTES, mapOf("live" to 0L)).single().blob("body"))
        assertEquals(1, new.rig.rows(Tables.RECORDING, mapOf("live" to 0L)).size)
        assertEquals(1, new.repositories.recordings.recordings(10).first().size)
        assertFalse(FileRef("recording-two") in new.rig.deleted)
    }

    // ---- Refusals -----------------------------------------------------------------------------

    @Test
    fun aWrongPassphraseOrAnotherFileChangesNothing() = runTest {
        val file = filled("one", name = "old").export()
        val new = filled("two", name = "new")
        val before = new.rows()
        val next = ExportFormat.VERSION + 1
        val newer = file.copyOf().also { it[9] = next.toByte() }

        assertEquals(ReadResult.WrongPassphrase, new.read(file, "pass phrase".toCharArray()))
        assertEquals(ReadResult.NewerVersion(next), new.read(newer))
        assertEquals(ReadResult.NotAnExport, new.read("a shopping list".toByteArray()))
        assertEquals(ReadResult.NotAnExport, new.read(ByteArray(0)))

        new.assertUntouched(before)
        assertTrue(new.media.made.isEmpty())
    }

    @Test
    fun aDamagedOrShortenedFileChangesNothing() = runTest {
        val file = filled("one", name = "old").export()
        val new = filled("two", name = "new")
        val before = new.rows()
        // Places all through the file, and each part of its last chunk.
        val places = (0 until 40).map { it * (file.size - 1) / 40 } + (file.size - 30 until file.size step 7)

        places.forEach { at ->
            val changed = file.copyOf().also { it[at] = (it[at] + 1).toByte() }
            val result = new.read(changed)
            val expected = when (at) {
                in 0..7 -> ReadResult.NotAnExport
                8, 9 -> result.also { assertTrue("$result", it is ReadResult.NewerVersion) }
                else -> ReadResult.Damaged
            }
            assertEquals("Changed at $at", expected, result)

            val cut = new.read(file.copyOf(at))
            assertEquals("Cut at $at", if (at < 8) ReadResult.NotAnExport else ReadResult.Damaged, cut)
        }
        assertEquals(ReadResult.Damaged, new.read(file + 1))

        assertTrue("Some files must have been started", new.media.made.size > 10)
        new.assertUntouched(before)
    }

    @Test
    fun aFileThatDoesNotHoldTogetherIsRefused() = runTest {
        val new = filled("two", name = "new")
        val before = new.rows()
        val old = filled("one", name = "old")
        val real = old.rig.storage.transferSource().let { source ->
            old.rig.database.transaction { source.snapshot().bundle }
        }
        val options = ExportOptions()
        val manifest = Manifest(START, options, 0)

        fun file(bundle: Bundle, files: Map<String, MediaKind> = emptyMap(), bytes: ByteArray = byteArrayOf(1)) =
            madeUp { payload ->
                payload.manifest(manifest)
                files.forEach { (id, kind) ->
                    payload.beginFile(id, kind.name)
                    if (bytes.isNotEmpty()) payload.data(bytes, bytes.size)
                    payload.endFile(bytes.size.toLong())
                }
                bundle.records().forEach { (type, data) -> payload.record(type, data) }
                payload.end(LeftOut())
            }

        val place = Place(PlaceId("p"), "Place")
        val line = real.lines.first()
        val recording = real.recordings.single().copy(audio = FileRef("f"))
        val consent = real.consents.first { it.id == recording.consentId }
        val audio = mapOf("f" to MediaKind.Recording)
        val bad = mapOf(
            "a sample id" to file(Bundle(places = listOf(place.copy(id = PlaceId("sample:p"))))),
            "the same place twice" to file(Bundle(places = listOf(place, place))),
            "words without consent" to file(Bundle(lines = listOf(SavedLine(CallId("c"), line.line)))),
            "a recording without consent" to file(Bundle(recordings = listOf(recording)), audio),
            "another call's consent" to file(
                Bundle(
                    consents = listOf(SavedConsent(consent.id, CallId("c"), consent.record)),
                    recordings = listOf(recording),
                ),
                audio,
            ),
            "a message heard without consent" to file(
                Bundle(messages = real.messages.filter { it.consentId != null }.map { it.copy(consentId = null) }),
                audio,
            ),
            "a missing file" to file(Bundle(consents = listOf(consent), recordings = listOf(recording))),
            "an empty file" to file(
                Bundle(consents = listOf(consent), recordings = listOf(recording)),
                audio,
                bytes = byteArrayOf(),
            ),
            "a file nothing names" to file(Bundle(), audio),
            "the wrong kind of file" to file(
                Bundle(consents = listOf(consent), recordings = listOf(recording)),
                mapOf("f" to MediaKind.Ringtone),
            ),
            "one file for two ringtones" to file(
                Bundle(
                    tones = listOf(
                        Tone(ToneId("1"), "1", FileRef("f")),
                        Tone(ToneId("2"), "2", FileRef("f")),
                    ),
                ),
                mapOf("f" to MediaKind.Ringtone),
            ),
            "an unknown record" to madeUp {
                it.manifest(manifest)
                it.record("contact", mapOf("name" to "Ada"))
                it.end(LeftOut())
            },
            "a record with a field missing" to madeUp {
                it.manifest(manifest)
                it.record(RecordType.PLACE, mapOf("id" to "p"))
                it.end(LeftOut())
            },
            "unknown settings" to madeUp {
                it.manifest(manifest)
                it.record(RecordType.SETTING, mapOf("name" to "new", "value" to emptyMap<String, Any>()))
                it.end(LeftOut())
            },
            "no end" to madeUp { it.manifest(manifest) },
            "no manifest" to madeUp { it.end(LeftOut()) },
            "a file that is not ended" to madeUp {
                it.manifest(manifest)
                it.beginFile("f", MediaKind.Recording.name)
                it.end(LeftOut())
            },
            "something after the end" to madeUp {
                it.manifest(manifest)
                it.end(LeftOut())
                it.end(LeftOut())
            },
        )

        bad.forEach { (what, bytes) -> assertEquals(what, ReadResult.Damaged, new.read(bytes)) }

        new.assertUntouched(before)
        // The same maker's honest file is read.
        new.pending(file(Bundle(consents = listOf(consent), recordings = listOf(recording)), audio)).discard()
    }

    // ---- Unreadable data, sample data and missing files ---------------------------------------

    @Test
    fun sampleDataIsNeverExported() = runTest {
        val old = filled("one", name = "old")
        val source = old.rig.storage.transferSource()
        // Storage refuses such writes, so this goes in behind its back.
        source.core.write {
            val place = Place(PlaceId("sample:place"), "A sample place")
            source.choices.places.put(place, mapOf("position" to 9L))
            val audio = old.media.put("sample-audio")
            val tone = Tone(ToneId("sample:tone"), "A sample tone", audio)
            source.choices.tones.put(tone, mapOf("file_key" to source.records.fileKey(audio)))
            val pattern =
                VibrationPattern(PatternId("sample:pattern"), "A sample pattern", Duration.ofMillis(1), listOf(1))
            source.choices.patterns.put(pattern)
        }

        val file = old.export()

        val content = String(ExportInputStream(file.inputStream(), secret).readBytes(), Charsets.ISO_8859_1)
        assertFalse("sample" in content.lowercase())
        val new = phone("new")
        new.import(file)
        assertEquals(listOf("place-one"), new.repositories.places.places().first().map { it.id.value })
    }

    @Test
    fun whatCannotBeReadIsLeftOutAndCounted() = runTest {
        val old = filled("one", "two", name = "old")
        val first = old.rig.rows(Tables.NOTES).first().id
        old.rig.damage(Tables.NOTES, mapOf("id" to first))

        val result = old.transfer.export(ByteArrayOutputStream(), secret) as ExportResult.Done

        assertEquals(LeftOut(unreadable = 1), result.leftOut)
        assertEquals(1, result.contents.counts[ExportCategory.CallNotes])
    }

    @Test
    fun missingFilesAreLeftOutAndCounted() = runTest {
        val old = filled("one", name = "old")
        listOf("recording", "taken", "tone", "portrait", "greeting").forEach { old.media.remove(FileRef("$it-one")) }
        val out = ByteArrayOutputStream()

        val result = old.transfer.export(out, secret) as ExportResult.Done

        val lost = listOf(
            MediaKind.Recording,
            MediaKind.Message,
            MediaKind.Ringtone,
            MediaKind.Portrait,
            MediaKind.Greeting,
        ).associateWith { 1 }
        assertEquals(LeftOut(missingFiles = 5, lostFiles = lost), result.leftOut)
        assertFalse(result.leftOut.complete)
        val new = phone("new")
        new.import(out.toByteArray())
        assertTrue(new.repositories.recordings.recordings(10).first().isEmpty())
        assertTrue(new.repositories.portraits.saved().first().isEmpty())
        val messages = new.repositories.messages.messages(limit = 10).first()
        assertEquals(listOf(false, true), messages.map { it.audio == null }.sorted())
        assertEquals(null, new.repositories.settings.takeMessage.value.value.greeting.recording)
        assertEquals(1, new.media.made.size)
    }

    @Test
    fun unreadableChoicesStopExportAndImportUntilAcknowledged() = runTest {
        val file = filled("one", name = "old").export()
        val new = filled("two", name = "new")
        val pending = new.pending(file)
        new.rig.damage(Tables.BLOCKING)
        val before = new.rows()
        val blocked = setOf(UnreadableArea.BlockingRules)
        val out = ByteArrayOutputStream()

        assertEquals(ExportResult.Blocked(blocked), new.transfer.export(out, secret))
        assertEquals(0, out.size())
        assertEquals(ApplyResult.Blocked(blocked), pending.apply(ImportMode.Replace))
        assertEquals(before, new.rows())
        assertTrue(new.rig.deleted.isEmpty())

        new.rig.storage.consent.acknowledge(GuardedArea.BlockingRules)

        assertTrue(pending.apply(ImportMode.Replace) is ApplyResult.Applied)
        assertEquals(listOf("rule-one"), new.repositories.rules.rules().first().rules.map { it.id.value })
        assertTrue(new.transfer.export(out, secret) is ExportResult.Done)
    }

    // ---- Cancelling, failing and giving up ----------------------------------------------------

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aCancelledExportLeavesAFileThatIsRefused() = runTest {
        val old = filled("one", name = "old")
        listOf(0L, 1L, 4_000L).forEach { after ->
            val out = ByteArrayOutputStream()
            lateinit var export: kotlinx.coroutines.Deferred<ExportResult>
            export = async {
                old.transfer.export(out, secret) {
                    if (it.stage == TransferStage.Copying && it.bytesDone >= after) export.cancel()
                }
            }

            export.join()

            assertTrue(export.isCancelled)
            assertThrows(CancellationException::class.java) { export.getCompleted() }
            val new = phone("new-$after")
            val expected = if (out.size() == 0) ReadResult.NotAnExport else ReadResult.Damaged
            assertEquals(expected, new.read(out.toByteArray()))
        }
        assertTrue(old.rig.deleted.isEmpty())
    }

    @Test
    fun aCancelledReadChangesNothing() = runTest {
        val file = filled("one", name = "old").export()
        val new = filled("two", name = "new")
        val before = new.rows()
        lateinit var read: kotlinx.coroutines.Deferred<ReadResult>
        read = async {
            new.transfer.read(file.inputStream(), secret) { if (it.bytesDone > 5_000) read.cancel() }
        }

        read.join()

        assertTrue(read.isCancelled)
        assertTrue(new.media.made.isNotEmpty())
        new.assertUntouched(before)
    }

    @Test
    fun nothingIsSavedUntilAppliedAndDiscardingRemovesTheNewFiles() = runTest {
        val file = filled("one", name = "old").export()
        val new = filled("two", name = "new")
        val before = new.rows()

        val pending = new.pending(file)

        assertEquals(before, new.rows())
        assertEquals(6, new.marks().size)
        assertTrue(new.media.made.all { new.media.bytes(it) != null })
        pending.discard()
        pending.discard()
        new.assertUntouched(before)
        val failure = runCatching { pending.apply() }.exceptionOrNull()
        assertTrue("$failure", failure is IllegalStateException)
    }

    @Test
    fun anImportThatFailsWhileSavingSavesNothing() = runTest {
        val file = filled("one", name = "old").export()
        ImportMode.entries.forEach { mode ->
            val new = filled("two", name = "new-$mode")
            val before = new.rows()
            val shown = new.shown(listOf("one", "two"))
            val pending = new.pending(file)
            // Messages are saved last.
            new.rig.onWrite = { if (it == Tables.MESSAGE) throw IOException("Disk full.") }

            assertEquals(ApplyResult.Failed(TransferFailure.Storage), pending.apply(mode))

            new.rig.onWrite = {}
            new.assertUntouched(before)
            assertEquals(shown, new.shown(listOf("one", "two")))
            assertEquals(1, new.repositories.notes.search("note two", 10).size)
            assertTrue(new.repositories.notes.search("note one", 10).isEmpty())
        }
    }

    @Test
    fun filesOfAnImportLeftUnfinishedAreRemovedAtTheNextStart() = runTest {
        val file = filled("one", name = "old").export()
        val new = phone("new")
        new.pending(file)
        assertEquals(6, new.marks().size)
        assertTrue(new.rig.deleted.isEmpty())

        new.rig.reopen()

        assertEquals(new.media.made.toSet(), new.rig.deleted.toSet())
        assertTrue(new.marks().isEmpty())
    }

    @Test
    fun otherDeletionsDuringAnImportLeaveItsFilesAlone() = runTest {
        val file = filled("one", name = "old").export()
        val new = filled("two", name = "new")
        val pending = new.pending(file)
        val own = new.repositories.recordings.recordings(10).first().single()

        new.repositories.recordings.delete(own.id)

        assertEquals(listOf(own.audio), new.rig.deleted)
        assertTrue(pending.apply() is ApplyResult.Applied)
        // Only the greeting is not taken, as this phone has settings of its own.
        val unused = new.media.made.filter { MediaKind.Greeting.name in it.value }
        assertEquals(listOf(own.audio) + unused, new.rig.deleted)
        assertTrue(new.marks().isEmpty())
        // The imported recording can be deleted like any other.
        val imported = new.repositories.recordings.recordings(10).first().single()
        new.repositories.recordings.delete(imported.id)
        assertEquals(imported.audio, new.rig.deleted.last())
    }

    @Test
    fun aFailingStreamOrDiskIsReportedAsSuch() = runTest {
        val old = filled("one", name = "old")
        val file = old.export()
        val full = object : OutputStream() {
            override fun write(b: Int) = throw IOException("Gone.")
        }
        val breaking = object : InputStream() {
            private var given = 0

            override fun read(): Int = if (given <
                file.size / 2
            ) {
                file[given++].toInt() and 0xFF
            } else {
                throw IOException()
            }
        }
        val new = filled("two", name = "new")
        val before = new.rows()

        assertEquals(ExportResult.Failed(TransferFailure.Stream), old.transfer.export(full, secret))
        assertEquals(ReadResult.Failed(TransferFailure.Stream), new.transfer.read(breaking, secret))
        new.media.failWrites = true
        assertEquals(ReadResult.Failed(TransferFailure.Storage), new.read(file))

        new.assertUntouched(before)
    }

    @Test
    fun theStreamsAreLeftOpen() = runTest {
        val old = filled("one", name = "old")
        var closed = false
        val out = object : ByteArrayOutputStream() {
            override fun close() {
                closed = true
            }
        }
        old.transfer.export(out, secret)
        val input = object : java.io.ByteArrayInputStream(out.toByteArray()) {
            override fun close() {
                closed = true
            }
        }

        (phone("new").transfer.read(input, secret) as ReadResult.Ready).pending.discard()

        assertFalse(closed)
    }

    @Test
    fun largeAudioIsCopiedPieceByPiece() = runTest {
        val old = phone("old")
        val big = ByteArray(6 * 1024 * 1024) { (it / 7 + it % 13).toByte() }
        old.rig.storage.toneWriter.saveTone(Tone(ToneId("big"), "Big", old.media.put("big", big)))
        var arrived = 0L
        var furthest = 0L
        val out = ByteArrayOutputStream()
        val counting = object : OutputStream() {
            override fun write(b: Int) = write(byteArrayOf(b.toByte()))

            override fun write(b: ByteArray, off: Int, len: Int) {
                arrived += len
                out.write(b, off, len)
            }
        }
        val source = old.rig.storage.transferSource()
        val transfer = StorageTransfer(source, old.media, old.rig.time, old.stores, TEST_ROUNDS)

        transfer.export(counting, secret) {
            // What was read from the file and has not reached the stream is never much.
            furthest = maxOf(furthest, it.bytesDone - arrived)
        }

        assertTrue("$furthest", furthest <= 3 * DATA_FRAME_BYTES)
        val new = phone("new")
        new.import(out.toByteArray())
        val tone = new.repositories.sounds.catalog().first().tones.single { it.id == ToneId("big") }
        assertArrayEquals(big, new.media.bytes(tone.file!!))
    }

    // ---- The format ---------------------------------------------------------------------------

    @Test
    fun aLegacyFileCannotReplaceLocalData() = runTest {
        val new = filled("local", name = "new")
        val file = Base64.getDecoder().decode(VERSION_1_FILE)
        val read = new.read(file, VERSION_1_PASSPHRASE.toCharArray()) as ReadResult.Ready

        val report = (read.pending.apply(ImportMode.Replace) as ApplyResult.Applied).report

        assertTrue(report.replacementSkipped)
        assertNull(report.omissions)
        assertEquals("kept", new.repositories.notes.notes(CallId("call")).first()?.note)
        assertEquals("note local", new.repositories.notes.notes(callOf("local")).first()?.note)
    }

    @Test
    fun aVersion1FileStillOpens() = runTest {
        val new = phone("new")
        val file = Base64.getDecoder().decode(VERSION_1_FILE)

        val read = new.read(file, VERSION_1_PASSPHRASE.toCharArray()) as ReadResult.Ready
        assertTrue(read.pending.apply() is ApplyResult.Applied)

        val repositories = new.repositories
        assertEquals(listOf("Home"), repositories.places.places().first().map { it.name })
        assertEquals("Zoë likes mornings", repositories.personPrefs.prefs(PersonId("ada")).first().note)
        assertEquals("kept", repositories.notes.notes(CallId("call")).first()?.note)
        assertEquals(ThemeMode.Dark, repositories.settings.appearance.value.value.themeMode)
        val tone = repositories.sounds.catalog().first().tones.single { it.id == ToneId("song") }
        assertEquals("not really audio", String(new.media.bytes(tone.file!!)!!))
    }

    /**
     * The fields of every record. An older app drops a field it does not know, so a change here
     * needs a new ExportFormat.VERSION, and docs/export-format.md changed with it.
     */
    @Test
    fun theRecordsHaveTheFieldsOfThisVersion() = runTest {
        val old = filled("one", name = "old")
        val source = old.rig.storage.transferSource()
        val bundle = old.rig.database.transaction { source.snapshot().bundle }.copy(
            identities = listOf(synced.all.single().identity()),
        )
        val line = HistoryLine("phone/Service", "1", "4155550100", "Carrier", 0)
        val call =
            HistoryCall("911", HistoryPresentation.Allowed, HistoryKind.Outgoing, START, Duration.ZERO, line)
        val written = bundle.records() + (RecordType.CALL to historyLayout.write(call))
        val fields = written.groupBy({ it.first }, { it.second.keys.joinToString(" ") })
            .mapValues { (_, keys) -> keys.distinct() }
        val settings = bundle.settings.associate { it.name to it.fields().keys.joinToString(" ") }

        assertEquals(5, ExportFormat.VERSION)
        assertEquals(
            "component account number label slot",
            (historyLayout.write(call)["line"] as Map<*, *>).keys.joinToString(" "),
        )
        assertEquals(call, historyLayout.read(historyLayout.write(call)))
        // A call as version 2 wrote it, which said nothing about lines.
        assertEquals(call.copy(line = null), historyLayout.read(historyLayout.write(call) - "line"))
        assertEquals(
            mapOf(
                "setting" to "name value",
                "consent" to "id call record",
                "notes" to "id call summary originalSummary nextSteps note timedNotes highlights tags",
                "line" to "call id at speaker text correction length sourceRecording",
                "recording" to "id call startedAt duration audio complete consent saved",
                "message" to "id party receivedAt duration origin unread transcript audio call consent",
                "person" to "person note sim region mode tone pattern ringThroughSilent screening speedDial",
                "portrait" to "person type layout seedColor preset media letterStyle nameAtBottom matchColors " +
                    "keepDuringCall fullScreen useAsContactPicture",
                "place" to "id name kind region center radius neverRecord tag",
                "blocking" to "rules blockedNumbers blockHidden warnSpam blockSpam",
                "tone" to "id name file startAt",
                "pattern" to "id name step steps",
                "contact" to "person name numbers",
                "call" to "number presentation kind startedAt seconds line",
            ).mapValues { listOf(it.value) },
            fields,
        )
        assertEquals(
            mapOf(
                "appearance" to "themeMode colorSource seed secondSeed colorStyle answerStyle favoritesLayout " +
                    "inCallLayout",
                "ring" to "mode tone pattern startQuiet",
                "gestures" to "flipToSilence pocketProtection",
                "screening" to "unknownCallers spamCallers voice script liveTranscript saveAudio",
                "takeMessage" to "onMissed onDeclined greeting contactsGreetingOn contactsGreeting",
                "replies" to "messages",
                "recording" to "unknownNumbers allContacts selectedPeople transcribe summarize retention",
                "recordingRules" to "oneParty everyone unknown stricterRegions",
                "places" to "tagging chosenPlace",
                "backup" to "includeRecordings",
            ),
            settings,
        )
    }
}
