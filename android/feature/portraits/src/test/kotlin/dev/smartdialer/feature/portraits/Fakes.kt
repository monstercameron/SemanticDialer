package dev.smartdialer.feature.portraits

import dev.smartdialer.domain.data.PortraitRepository
import dev.smartdialer.model.Contact
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.PortraitType
import dev.smartdialer.testing.data.FakeRepositories
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import java.io.IOException
import java.time.Duration

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(val dispatcher: TestDispatcher = UnconfinedTestDispatcher()) : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)

    override fun finished(description: Description) = Dispatchers.resetMain()
}

val ada = Contact(PersonId("ada"), "Ada Okafor")
val ben = Contact(PersonId("ben"), "Ben Alvarez")

val photo = PictureDetails(PortraitType.Photo, 400, 300)
val video = PictureDetails(PortraitType.Video, 640, 480, Duration.ofSeconds(10))

/** Files kept as a map; [log] records what happened, in order, together with the saves. */
class FakePortraitFiles(val log: MutableList<String> = mutableListOf()) : PortraitFiles {
    val kept = mutableMapOf<FileRef, PictureDetails>()
    val pending = mutableSetOf<FileRef>()
    var next: PictureDetails = photo
    var nextName: String? = null
    var refusal: ImportProblem? = null
    var sweptWith: Set<FileRef>? = null
    var failSweep = false

    /** When set, an import waits for it. */
    var gate: CompletableDeferred<Unit>? = null
    var imports = 0

    override suspend fun import(source: String): ImportOutcome {
        gate?.await()
        imports++
        refusal?.let { return ImportOutcome.Refused(it) }
        val file = FileRef("portrait/$imports")
        kept[file] = next
        pending += file
        log += "import ${file.value}"
        return ImportOutcome.Imported(file, next, nextName)
    }

    override suspend fun details(file: FileRef) = kept[file]

    override suspend fun settle(file: FileRef) {
        pending -= file
        log += "settle ${file.value}"
    }

    override suspend fun markPending(file: FileRef) {
        pending += file
        log += "pending ${file.value}"
    }

    override suspend fun delete(file: FileRef) {
        kept -= file
        pending -= file
        log += "delete ${file.value}"
    }

    override suspend fun sweep(referenced: Set<FileRef>) {
        if (failSweep) throw IOException("sweep")
        sweptWith = referenced
    }
}

/** The fake portraits, with saving that can be made to fail and that is written into [log]. */
class LoggingPortraits(private val inner: PortraitRepository, private val log: MutableList<String>) :
    PortraitRepository by inner {
    var failing = false

    override suspend fun save(portrait: Portrait) {
        if (failing) throw IOException("full")
        inner.save(portrait)
        log += "save"
    }

    override suspend fun reset(id: PersonId) {
        if (failing) throw IOException("full")
        inner.reset(id)
        log += "reset"
    }
}

fun fakeRepositories() = FakeRepositories().also {
    it.contacts.put(ada)
    it.contacts.put(ben)
}
