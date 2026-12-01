package dev.smartdialer.testing

import android.content.Context
import dev.smartdialer.androiddata.AndroidData
import dev.smartdialer.data.AppFiles
import dev.smartdialer.data.AppMedia
import dev.smartdialer.data.storageParts
import dev.smartdialer.domain.data.NotesEdit
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.data.TranscriptProof
import dev.smartdialer.domain.export.CallHistoryStore
import dev.smartdialer.domain.export.ContactDirectory
import dev.smartdialer.domain.export.DataTransfer
import dev.smartdialer.domain.export.HistoryCall
import dev.smartdialer.domain.export.HistoryLine
import dev.smartdialer.domain.export.HistoryRestore
import dev.smartdialer.domain.export.MediaKind
import dev.smartdialer.domain.export.PhoneStores
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.domain.platform.SystemTimeSource
import dev.smartdialer.model.CallId
import dev.smartdialer.model.Contact
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.LineId
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.SavedCall
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.platform.audio.store.recordingFiles
import dev.smartdialer.storage.db.OpenResult
import dev.smartdialer.storage.db.RealStorage
import dev.smartdialer.storage.db.openNamedStorage
import dev.smartdialer.storage.db.removeNamedStorage
import dev.smartdialer.storage.export.dataTransfer
import dev.smartdialer.testing.data.FakeCallLogRepository
import dev.smartdialer.testing.data.FakeContactRepository
import dev.smartdialer.testing.recording.grantRecording
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertTrue
import java.io.File
import java.time.Duration
import java.time.Instant

/** A phone whose contacts and call history are empty. Those are Android's stores, outside this app. */
internal object EmptyPhone {
    val stores = PhoneStores(
        object : ContactDirectory {
            override suspend fun everyone(): List<Contact> = emptyList()

            override suspend fun named(ids: Set<PersonId>): Map<PersonId, Contact> = emptyMap()
        },
        object : CallHistoryStore {
            override suspend fun read(take: suspend (List<HistoryCall>) -> Unit) = true

            override suspend fun add(calls: List<HistoryCall>, lines: Set<HistoryLine>) = HistoryRestore()
        },
    )
}

/** What one call holds in an [AppInstance], to compare between instances. */
internal data class CallSnapshot(val note: String?, val lines: List<String>, val audio: List<ByteArray>) {
    fun sameAs(other: CallSnapshot) = note == other.note && lines == other.lines &&
        audio.size == other.audio.size && audio.indices.all { audio[it].contentEquals(other.audio[it]) }
}

/**
 * One instance of the app's saved data, made the way the app makes it: its own encrypted database
 * (with a Keystore key of its own), its own plain files, and the app's real encrypted sound files
 * (each file has a name of its own, and [close] removes the ones made here). Two of these in a
 * process are two phones that share only the system.
 */
internal class AppInstance private constructor(
    private val context: Context,
    val name: String,
    private val folder: File,
    private val storage: RealStorage,
    val media: AppMedia<AppFiles>,
) {
    // The phone's own contacts and call history are outside the app: empty stand-ins.
    private val contacts = FakeContactRepository()

    val repositories: Repositories = storage.repositories(contacts, FakeCallLogRepository(contacts))

    val callPlaces get() = storage.callPlaces

    fun repositories(phone: AndroidData): Repositories = storage.repositories(phone.contacts, phone.callLog)

    val transfer: DataTransfer = storage.dataTransfer(media, SystemTimeSource(), EmptyPhone.stores)

    private val audioMade = mutableListOf<FileRef>()

    /** Saves a call, its note, two spoken lines and a recording of [audio], as the app would. */
    suspend fun fill(tag: String, audio: ByteArray, startedAt: Instant = Instant.parse("2026-12-01T18:00:00Z")) {
        val call = CallId("call-$tag")
        val saved = SavedCall(Party.Known(PhoneNumber("5550101")), startedAt, Duration.ofSeconds(61), "Name $tag")
        repositories.notes.create(call, saved)
        assertTrue(repositories.notes.apply(call, NotesEdit.SetNote("note $tag")))
        val grant = TestScope().grantRecording(call).grant
        val proof = TranscriptProof.LiveCall(grant)
        repositories.transcripts.append(
            call,
            TranscriptLine(LineId("line-$tag-1"), Duration.ofSeconds(2), Speaker.Them, "words of $tag"),
            proof,
        )
        repositories.transcripts.append(
            call,
            TranscriptLine(LineId("line-$tag-2"), Duration.ofSeconds(4), Speaker.Me, "answer of $tag"),
            proof,
        )
        val file = media.newFile(MediaKind.Recording).also(audioMade::add)
        media.write(file).use { it.write(audio) }
        val recording = storage.recordingWriter.startRecording(grant, saved, file, startedAt)
        assertTrue(storage.recordingWriter.finishRecording(recording.id, Duration.ofSeconds(40)))
    }

    /** What the call holds now. A call without notes has a null note. */
    suspend fun snapshot(tag: String): CallSnapshot {
        val call = CallId("call-$tag")
        val recordings = repositories.recordings.forCall(call).first()
        recordings.forEach { audioMade += it.audio }
        return CallSnapshot(
            note = repositories.notes.notes(call).first()?.note,
            lines = repositories.transcripts.lines(call).first().map { it.text },
            audio = recordings.map { media.read(it.audio)?.use { stream -> stream.readBytes() } ?: ByteArray(0) },
        )
    }

    /** Closes the database and leaves everything saved where it is, as when the process dies. */
    fun closeKeeping() = storage.close()

    /** Closes and removes everything this instance holds. */
    fun close() {
        // Sound files of the real, shared encrypted folder that this instance made or restored.
        audioMade.forEach { media.delete(it) }
        storage.close()
        removeNamedStorage(context, name)
        folder.deleteRecursively()
    }

    companion object {
        private val dispatchers = AppDispatchers(Dispatchers.Main, Dispatchers.IO, Dispatchers.Default)

        /** Opens a new, empty instance called [name], removing any left by an earlier run. */
        suspend fun open(context: Context, name: String): AppInstance {
            val folder = File(context.cacheDir, "instance-$name")
            folder.deleteRecursively()
            runCatching { removeNamedStorage(context, name) }
            val media = AppMedia(AppFiles(folder), recordingFiles(context))
            val parts = storageParts(context, dispatchers, SystemTimeSource(), media)
            val opened = openNamedStorage(context, parts, name)
            check(opened is OpenResult.Ready) { "The instance $name did not open: $opened" }
            return AppInstance(context, name, folder, opened.storage, media)
        }

        /** Opens the database called [name] again, as after the process was started again. */
        suspend fun reopen(context: Context, name: String): AppInstance {
            val folder = File(context.cacheDir, "instance-$name")
            val media = AppMedia(AppFiles(folder), recordingFiles(context))
            val parts = storageParts(context, dispatchers, SystemTimeSource(), media)
            val opened = openNamedStorage(context, parts, name)
            check(opened is OpenResult.Ready) { "The instance $name did not open again: $opened" }
            return AppInstance(context, name, folder, opened.storage, media)
        }
    }
}
