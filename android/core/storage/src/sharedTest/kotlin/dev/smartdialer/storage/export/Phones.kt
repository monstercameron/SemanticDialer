package dev.smartdialer.storage.export

import dev.smartdialer.domain.data.NotesEdit
import dev.smartdialer.domain.export.ApplyResult
import dev.smartdialer.domain.export.CallHistoryStore
import dev.smartdialer.domain.export.ContactDirectory
import dev.smartdialer.domain.export.ExportMedia
import dev.smartdialer.domain.export.ExportOptions
import dev.smartdialer.domain.export.ExportOutputStream
import dev.smartdialer.domain.export.ExportResult
import dev.smartdialer.domain.export.HISTORY_BATCH
import dev.smartdialer.domain.export.HistoryCall
import dev.smartdialer.domain.export.HistoryLine
import dev.smartdialer.domain.export.HistoryRestore
import dev.smartdialer.domain.export.ImportMode
import dev.smartdialer.domain.export.ImportReport
import dev.smartdialer.domain.export.MediaKind
import dev.smartdialer.domain.export.PendingImport
import dev.smartdialer.domain.export.PhoneStores
import dev.smartdialer.domain.export.ReadResult
import dev.smartdialer.domain.export.missingCalls
import dev.smartdialer.model.AnswerStyle
import dev.smartdialer.model.AppearanceSettings
import dev.smartdialer.model.BackupSettings
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallRule
import dev.smartdialer.model.ConsentAction
import dev.smartdialer.model.ConsentRecord
import dev.smartdialer.model.Contact
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.GestureSettings
import dev.smartdialer.model.Greeting
import dev.smartdialer.model.LineId
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.MessageOrigin
import dev.smartdialer.model.NextStep
import dev.smartdialer.model.NoteId
import dev.smartdialer.model.Party
import dev.smartdialer.model.PatternId
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonNumber
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.PlaceSettings
import dev.smartdialer.model.PlaceTag
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.PortraitMedia
import dev.smartdialer.model.PortraitType
import dev.smartdialer.model.Recording
import dev.smartdialer.model.RecordingId
import dev.smartdialer.model.RecordingRuleSettings
import dev.smartdialer.model.RecordingSettings
import dev.smartdialer.model.RegionCode
import dev.smartdialer.model.ReplySettings
import dev.smartdialer.model.Retention
import dev.smartdialer.model.RingSettings
import dev.smartdialer.model.RuleAction
import dev.smartdialer.model.RuleId
import dev.smartdialer.model.RuleMatch
import dev.smartdialer.model.SavedCall
import dev.smartdialer.model.ScreeningSettings
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.StepId
import dev.smartdialer.model.TakeMessageSettings
import dev.smartdialer.model.TimedNote
import dev.smartdialer.model.Tone
import dev.smartdialer.model.ToneId
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.model.VibrationPattern
import dev.smartdialer.model.VoiceMessage
import dev.smartdialer.storage.db.Rig
import dev.smartdialer.storage.db.Tables
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertTrue
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.util.UUID

internal const val TEST_ROUNDS = 1_000
internal const val TEST_CHUNK = 256

internal val secret: CharArray get() = "påss phrase".toCharArray()

/** Audio and pictures as real files in a folder of their own. */
internal class TestMedia : ExportMedia {
    private val folder: File = Files.createTempDirectory("export-media").toFile()
    var failWrites = false

    /** The names given out to imports. */
    val made = mutableListOf<FileRef>()

    private fun path(file: FileRef) = File(folder, file.value)

    private fun existing(file: FileRef) = path(file).takeIf { it.isFile }

    fun put(name: String, bytes: ByteArray) = FileRef(name).also { path(it).writeBytes(bytes) }

    /** Different bytes for each name, a few chunks long. */
    fun put(name: String) = put(name, content(name))

    fun bytes(file: FileRef): ByteArray? = existing(file)?.readBytes()

    fun remove(file: FileRef) {
        path(file).delete()
    }

    fun destroy() {
        folder.deleteRecursively()
    }

    override fun size(file: FileRef): Long? = existing(file)?.length()

    /** Files that cannot be read: how many bytes each gives before failing, none meaning no opening. */
    val broken = mutableMapOf<FileRef, Int>()

    override fun read(file: FileRef): InputStream? {
        val stream = existing(file)?.inputStream() ?: return null
        val good = broken[file] ?: return stream
        stream.close()
        if (good == 0) throw IOException("Its key cannot be opened.")
        return object : InputStream() {
            private var given = 0

            override fun read(): Int = if (given++ < good) 1 else throw IOException("A chunk was changed.")
        }
    }

    override fun newFile(kind: MediaKind) = FileRef("new-${kind.name}-${UUID.randomUUID()}").also(made::add)

    override fun write(file: FileRef): OutputStream =
        if (failWrites) throw IOException("No space left.") else path(file).outputStream()

    companion object {
        fun content(name: String): ByteArray {
            val seed = MessageDigest.getInstance("SHA-256").digest(name.toByteArray())
            return ByteArray(2_000 + name.length) { (seed[it % seed.size] + it / 32).toByte() }
        }
    }
}

/** The contacts of a pretend phone. Phones that share one have the same lookup keys. */
internal class TestContacts : ContactDirectory {
    val all = mutableListOf<Contact>()
    var readable = true

    /** Adds a contact in place of any with the same key. */
    fun add(key: String, name: String, vararg numbers: String): PersonId {
        val id = PersonId(key)
        all.removeAll { it.id == id }
        all.add(Contact(id, name, numbers.map { PersonNumber(PhoneNumber(it)) }))
        return id
    }

    override suspend fun everyone(): List<Contact>? = all.toList().takeIf { readable }

    override suspend fun named(ids: Set<PersonId>): Map<PersonId, Contact>? =
        everyone()?.filter { it.id in ids }?.associateBy { it.id }
}

/** The call history of a pretend phone. */
internal class TestHistory : CallHistoryStore {
    val calls = mutableListOf<HistoryCall>()
    var readable = true
    var writable = true

    /** The batches read before reading fails, when it is to fail part way. */
    var breaksAfter: Int? = null

    /** The size of each batch handed out and taken in. */
    val handedOut = mutableListOf<Int>()
    val takenIn = mutableListOf<Int>()

    /** The lines named with the last batch taken in. */
    var lines = emptySet<HistoryLine>()

    /** Runs before each batch is handed out. */
    var beforeBatch: () -> Unit = {}

    override suspend fun read(take: suspend (List<HistoryCall>) -> Unit): Boolean {
        if (!readable) return false
        calls.sortedByDescending { it.startedAt }.chunked(HISTORY_BATCH).forEachIndexed { index, batch ->
            if (index == breaksAfter) return false
            beforeBatch()
            handedOut.add(batch.size)
            take(batch)
        }
        return true
    }

    override suspend fun add(calls: List<HistoryCall>, lines: Set<HistoryLine>): HistoryRestore {
        takenIn.add(calls.size)
        this.lines = lines
        if (!readable) return HistoryRestore(failed = calls.size)
        val wanted = missingCalls(this.calls, calls)
        if (writable) this.calls.addAll(wanted)
        return HistoryRestore(
            added = if (writable) wanted.size else 0,
            alreadyThere = calls.size - wanted.size,
            failed = if (writable) 0 else wanted.size,
        )
    }
}

/** One phone: its storage, its files and what Android holds on it. */
internal class Phone(
    val rig: Rig,
    val media: TestMedia,
    val contacts: TestContacts = TestContacts(),
    val history: TestHistory = TestHistory(),
) {
    val repositories get() = rig.repositories

    val stores get() = PhoneStores(contacts, history)

    val transfer: StorageTransfer
        get() = StorageTransfer(rig.storage.transferSource(), media, rig.time, stores, TEST_ROUNDS, TEST_CHUNK)

    suspend fun export(options: ExportOptions = ExportOptions()): ByteArray {
        val out = ByteArrayOutputStream()
        val result = transfer.export(out, secret, options)
        assertTrue("$result", result is ExportResult.Done)
        return out.toByteArray()
    }

    suspend fun read(file: ByteArray, passphrase: CharArray = secret): ReadResult =
        transfer.read(file.inputStream(), passphrase)

    suspend fun pending(file: ByteArray): PendingImport {
        val result = read(file)
        assertTrue("$result ${rig.logged}", result is ReadResult.Ready)
        return (result as ReadResult.Ready).pending
    }

    suspend fun import(file: ByteArray, mode: ImportMode = ImportMode.Merge): ImportReport {
        val result = pending(file).apply(mode)
        assertTrue("$result", result is ApplyResult.Applied)
        return (result as ApplyResult.Applied).report
    }

    /** Every saved row but the marks for files to remove, as text. */
    fun rows(): List<String> = TABLES.flatMap { table ->
        rig.rows(table).map { row ->
            val columns = COLUMNS.mapNotNull { column ->
                runCatching { "$column=${row.blob(column).contentHashCode()}" }.getOrNull()
            }
            "$table/${row.id}/$columns"
        }
    }

    fun marks() = rig.rows(Tables.FILE_DELETE)

    private companion object {
        val COLUMNS = listOf("item", "body", "wrapped")
        val TABLES = listOf(
            Tables.SETTING, Tables.CONSENT, Tables.NOTES, Tables.LINE, Tables.RECORDING, Tables.MESSAGE,
            Tables.PERSON_PREF, Tables.PORTRAIT, Tables.PLACE, Tables.BLOCKING, Tables.NUMBER_LIST,
            Tables.NUMBER_ENTRY, Tables.TONE, Tables.PATTERN,
        )
    }
}

internal val START: Instant = Instant.parse("2026-12-01T18:00:00Z")

/** Words that must not be readable in a file, and must be missing when transcripts are left out. */
internal const val SPOKEN = "the secret handshake"

internal fun callOf(tag: String) = CallId("call-$tag")

private fun savedCall(tag: String, minute: Long) = SavedCall(
    Party.Known(PhoneNumber("(415) 555-0112"), PersonId("person-$tag")),
    START.plusSeconds(minute * 60),
    Duration.ofSeconds(61, 5),
    "Name $tag",
    PlaceTag(PlaceId("place-$tag"), "Office $tag"),
)

/**
 * Something of every kind, saved the way the app saves it. Everything is named after [tag], so two
 * phones filled with different tags have nothing in common but their settings.
 */
internal suspend fun Phone.fill(tag: String, minute: Long = 0) {
    val call = callOf(tag)
    val person = contacts.add("person-$tag", "Name $tag", "(415) 555-0112")
    val notes = repositories.notes
    notes.create(call, savedCall(tag, minute))
    listOf(
        NotesEdit.SetGeneratedSummary(listOf("point $tag"), listOf(NextStep(StepId("step-$tag"), "step", true))),
        NotesEdit.AddSummaryPoint("added $tag"),
        NotesEdit.SetNote("note $tag"),
        NotesEdit.AddTimedNote(TimedNote(NoteId("timed-$tag"), Duration.ofMillis(1500), "then")),
        NotesEdit.SetHighlight(LineId("line-$tag-1"), true),
        NotesEdit.AddTag("tag-$tag"),
    ).forEach { assertTrue(notes.apply(call, it)) }
    val proof = rig.live(call)
    repositories.transcripts.append(
        call,
        TranscriptLine(LineId("line-$tag-1"), Duration.ofSeconds(2), Speaker.Them, "$SPOKEN $tag", "corrected $tag"),
        proof,
    )
    repositories.transcripts.append(
        call,
        TranscriptLine(LineId("line-$tag-2"), Duration.ofSeconds(2), Speaker.Me, "reply $tag"),
        proof,
    )
    rig.addRecording(
        Recording(
            RecordingId("unused"),
            call,
            START.plusSeconds(minute * 60),
            Duration.ofSeconds(40),
            media.put("recording-$tag"),
            ConsentRecord.NoNotice(Duration.ZERO),
        ),
    )
    val messageCall = CallId("message-call-$tag")
    val taken = VoiceMessage(
        MessageId("taken-$tag"),
        Party.Hidden,
        START.plusSeconds(minute * 60 + 1),
        Duration.ofSeconds(9),
        MessageOrigin.TakenHere,
        transcript = "$SPOKEN message $tag",
        audio = media.put("taken-$tag"),
        call = messageCall,
    )
    assertTrue(rig.storage.messageWriter.addMessage(taken, rig.grant(messageCall)))
    val voicemail = VoiceMessage(
        MessageId("voicemail-$tag"),
        Party.Known(PhoneNumber("2125550100")),
        START.plusSeconds(minute * 60 + 2),
        Duration.ofSeconds(3),
        MessageOrigin.CarrierVoicemail,
        unread = false,
        audio = media.put("voicemail-$tag"),
    )
    assertTrue(rig.storage.messageWriter.addMessage(voicemail))

    rig.storage.toneWriter.saveTone(
        Tone(ToneId("tone-$tag"), "Song $tag", media.put("tone-$tag"), Duration.ofSeconds(12)),
    )
    repositories.sounds.save(
        VibrationPattern(PatternId("pattern-$tag"), "Mine $tag", Duration.ofMillis(100), listOf(3, 0, 1)),
    )
    repositories.personPrefs.update(person) {
        PersonPrefs(person, "likes $tag", region = RegionCode("DE"))
    }
    repositories.portraits.save(
        Portrait(person, PortraitType.Photo, media = PortraitMedia(media.put("portrait-$tag"))),
    )
    repositories.places.save(Place(PlaceId("place-$tag"), "Office $tag", region = RegionCode("US-OR")))
    repositories.rules.update {
        it.copy(
            rules = it.rules + CallRule(RuleId("rule-$tag"), RuleMatch.Prefix("+1 900 $tag"), RuleAction.Block),
            blockedNumbers = it.blockedNumbers + PhoneNumber("555$minute"),
        )
    }

    val settings = repositories.settings
    settings.appearance.update { AppearanceSettings(answerStyle = AnswerStyle.Tap) }
    settings.ring.update { RingSettings(tone = ToneId("tone-$tag"), pattern = PatternId("pattern-$tag")) }
    settings.gestures.update { GestureSettings(flipToSilence = false) }
    settings.screening.update { ScreeningSettings(script = "Hello from $tag") }
    settings.takeMessage.update {
        val recording = media.put("greeting-$tag")
        TakeMessageSettings(greeting = Greeting(recording = recording, recordingLength = Duration.ofSeconds(5)))
    }
    settings.replies.update { ReplySettings(listOf("Busy, $tag")) }
    settings.recording.update { RecordingSettings(selectedPeople = setOf(person), retention = Retention.Year) }
    settings.recordingRules.update { RecordingRuleSettings(oneParty = ConsentAction.Announce) }
    settings.places.update { PlaceSettings(chosenPlace = PlaceId("place-$tag")) }
    settings.backup.update { BackupSettings(includeRecordings = false) }
}

/**
 * Everything a phone shows, with each file name replaced by what the file holds, so that two phones
 * can be compared.
 */
internal suspend fun Phone.shown(tags: List<String>): Map<String, Any?> {
    fun held(file: FileRef) = FileRef(media.bytes(file)?.let { "holds ${it.contentHashCode()}" } ?: "missing")

    fun held(greeting: Greeting) = greeting.copy(recording = greeting.recording?.let(::held))

    val calls = tags.flatMap { listOf(callOf(it), CallId("message-call-$it")) }
    val settings = repositories.settings
    return mapOf(
        "notes" to repositories.notes.list(limit = 100).first(),
        "lines" to calls.map { repositories.transcripts.lines(it).first() },
        "consent" to calls.map { rig.storage.recordingWriter.consent(it).first() },
        "recordings" to repositories.recordings.recordings(100).first().map { it.copy(audio = held(it.audio)) },
        "messages" to repositories.messages.messages(limit = 100).first()
            .map { message -> message.copy(audio = message.audio?.let(::held)) },
        "prefs" to repositories.personPrefs.changed().first(),
        "portraits" to repositories.portraits.saved().first().mapValues { (_, portrait) ->
            portrait.copy(media = portrait.media?.let { it.copy(file = held(it.file)) })
        },
        "places" to repositories.places.places().first(),
        "rules" to repositories.rules.rules().first(),
        "tones" to repositories.sounds.catalog().first().tones.map { it.copy(file = it.file?.let(::held)) },
        "patterns" to repositories.sounds.catalog().first().patterns,
        "appearance" to settings.appearance.value.value,
        "ring" to settings.ring.value.value,
        "gestures" to settings.gestures.value.value,
        "screening" to settings.screening.value.value,
        "takeMessage" to settings.takeMessage.value.value.let {
            it.copy(greeting = held(it.greeting), contactsGreeting = held(it.contactsGreeting))
        },
        "replies" to settings.replies.value.value,
        "recordingSettings" to settings.recording.value.value,
        "recordingRules" to settings.recordingRules.value.value,
        "placeSettings" to settings.places.value.value,
        "backup" to settings.backup.value.value,
    )
}

/** A file with whatever content [write] puts in it, as someone who knows the passphrase could make. */
internal fun madeUp(write: (PayloadWriter) -> Unit): ByteArray {
    val out = ByteArrayOutputStream()
    val encrypted = ExportOutputStream(out, secret, TEST_ROUNDS, TEST_CHUNK)
    write(PayloadWriter(encrypted))
    encrypted.finish()
    return out.toByteArray()
}
