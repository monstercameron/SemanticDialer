package dev.smartdialer.storage.db

import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.data.TranscriptProof
import dev.smartdialer.domain.recording.RecordingGrant
import dev.smartdialer.model.CallId
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.NoticeOccasion
import dev.smartdialer.model.Party
import dev.smartdialer.model.Recording
import dev.smartdialer.model.SavedCall
import dev.smartdialer.testing.SequentialIds
import dev.smartdialer.testing.data.FakeCallLogRepository
import dev.smartdialer.testing.data.FakeContactRepository
import dev.smartdialer.testing.data.FakeSoundRepository
import dev.smartdialer.testing.platform.TestTimeSource
import dev.smartdialer.testing.platform.testAppDispatchers
import dev.smartdialer.testing.recording.EVERYONE_NUMBER
import dev.smartdialer.testing.recording.TestGrant
import dev.smartdialer.testing.recording.grantRecording
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertTrue

/** One phone's storage for one test: a database file and the key that wraps its data key. */
internal abstract class Environment {
    abstract val wrapper: KeyWrapper

    /** The database most recently opened, for tests that look at or damage rows. */
    lateinit var database: Database
        private set

    protected abstract fun openDatabase(migrations: List<Migration>): Database

    val opener = DatabaseOpener { migrations -> openDatabase(migrations).also { database = it } }

    /** Everything stored, as raw bytes. */
    abstract fun storedBytes(): List<ByteArray>

    /** Loses the wrapping key, as moving the file to another phone would. */
    abstract fun loseKey()

    open fun destroy() = Unit
}

/** Storage opened in a test, with fakes for what the rest of the app provides. */
internal class Rig(
    private val test: TestScope,
    val environment: Environment,
    val ids: SequentialIds = SequentialIds(),
) {
    val deleted = mutableListOf<FileRef>()
    var filesCanBeDeleted = true
    val imports = mutableMapOf<FileRef, ByteArray>()
    val logged = mutableListOf<String>()
    val time = TestTimeSource()

    val parts = StorageParts(
        dispatchers = testAppDispatchers(test.testScheduler),
        time = time,
        ids = ids,
        media = { file -> filesCanBeDeleted.also { if (it) deleted.add(file) } },
        importing = { file -> imports[file]?.inputStream() },
        builtInSounds = FakeSoundRepository.builtInSounds,
    )

    /** Runs in the middle of a write, after storage has added or changed a row of the given table. */
    var onWrite: (String) -> Unit = {}

    /** Runs after all of a transaction's work and before it is decided whether it is saved. */
    var beforeCommit: () -> Unit = {}

    /** Runs once a transaction is allowed to be saved, just before it is. */
    var duringCommit: () -> Unit = {}

    /** Runs right after a transaction was saved. */
    var afterCommit: () -> Unit = {}

    /** Told the table and the number of rows of each read storage makes. */
    var onSelect: (table: String, rows: Int) -> Unit = { _, _ -> }

    private val opener = DatabaseOpener { migrations ->
        val inner = environment.opener.open(migrations)
        object : Database by inner {
            override fun <T> transaction(block: () -> T): T = transaction({ commit -> commit() }, block)

            override fun <T> transaction(decide: (commit: () -> Unit) -> Unit, block: () -> T): T {
                val hooked: (() -> Unit) -> Unit = { commit ->
                    decide {
                        duringCommit()
                        commit()
                        afterCommit()
                    }
                }
                return inner.transaction(hooked) { block().also { beforeCommit() } }
            }

            override fun select(
                table: String,
                where: Map<String, Any?>,
                order: List<Order>,
                limit: Int?,
                offset: Int,
            ): List<Record> = inner.select(table, where, order, limit, offset).also { onSelect(table, it.size) }

            override fun insert(table: String, values: Map<String, Any?>): Long =
                inner.insert(table, values).also { onWrite(table) }

            override fun update(table: String, values: Map<String, Any?>, where: Map<String, Any?>): Int =
                inner.update(table, values, where).also { onWrite(table) }
        }
    }

    lateinit var storage: RealStorage
        private set

    lateinit var repositories: Repositories
        private set

    val database: Database get() = environment.database

    suspend fun tryOpen(migrations: List<Migration> = MIGRATIONS): OpenResult =
        RealStorage.open(opener, environment.wrapper, parts, { logged.add(it) }, migrations)

    suspend fun open(migrations: List<Migration> = MIGRATIONS): Rig {
        val result = tryOpen(migrations)
        assertTrue("Storage must open: $result $logged", result is OpenResult.Ready)
        storage = (result as OpenResult.Ready).storage
        val contacts = FakeContactRepository()
        repositories = storage.repositories(contacts, FakeCallLogRepository(contacts))
        return this
    }

    suspend fun reopen(migrations: List<Migration> = MIGRATIONS): Rig {
        storage.close()
        return open(migrations)
    }

    /** A controller that has just given the notice and allowed a call to be recorded. */
    fun allowed(
        call: CallId,
        number: String = EVERYONE_NUMBER,
        occasion: NoticeOccasion = NoticeOccasion.Recording,
    ): TestGrant = test.grantRecording(call, number, occasion)

    fun grant(call: CallId): RecordingGrant = allowed(call).grant

    /** Permission to save words heard on a call that is up. */
    fun live(call: CallId) = TranscriptProof.LiveCall(grant(call))

    /** Adds a recording the way the app would, and returns it as saved. */
    suspend fun addRecording(wanted: Recording): Recording {
        val call = SavedCall(Party.Hidden, wanted.startedAt, wanted.duration)
        val writer = storage.recordingWriter
        val saved = writer.startRecording(grant(wanted.call), call, wanted.audio, wanted.startedAt)
        writer.finishRecording(saved.id, wanted.duration)
        return repositories.recordings.forCall(wanted.call).first().single { it.id == saved.id }
    }

    /** Puts bytes that cannot be opened in place of a row's content. */
    fun damage(table: String, where: Map<String, Any?> = emptyMap()) {
        val changed = database.update(table, mapOf("body" to ByteArray(40) { 7 }), where)
        assertTrue("There must be a row to damage in $table", changed > 0)
    }

    fun rows(table: String, where: Map<String, Any?> = emptyMap()): List<Record> = database.select(table, where)
}
