// A new database for a backup, beside one that cannot be used. The old one is never opened for
// writing, renamed or removed: its key may only be unavailable for now.

package dev.smartdialer.storage.db

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

private const val FIRST = 1
private const val CURRENT_NOTE = "real-data.current"

/**
 * The real databases in [folder]. Usually there is one. Each recovery makes the next, with a key of
 * its own, and a note beside them says which one the app opens.
 */
internal class DatabaseSlots(private val folder: File) {
    private val note get() = File(folder, CURRENT_NOTE)

    /** The number of the database in use, or null when the note of it cannot be understood. */
    fun current(): Int? = if (!note.exists()) {
        FIRST
    } else {
        try {
            note.readText().trim().toIntOrNull()?.takeIf { it >= FIRST }
        } catch (_: IOException) {
            null
        }
    }

    /** The first database keeps the names it has always had. */
    fun databaseName(number: Int): String = if (number == FIRST) "real-data.db" else "real-data-$number.db"

    fun keyAlias(number: Int): String =
        if (number == FIRST) "smartdialer.real.wrap.v1" else "smartdialer.real.wrap.v1.$number"

    /** A number after the one in use whose database does not exist, so nothing is written over. */
    fun unused(): Int {
        var number = (current() ?: FIRST) + 1
        while (File(folder, databaseName(number)).exists()) number++
        return number
    }

    /** From the next start the app opens this database. Written whole or not at all. */
    fun use(number: Int) {
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("No place for the note.")
        val next = File(folder, "$CURRENT_NOTE.new")
        FileOutputStream(next).use {
            it.write(number.toString().toByteArray())
            it.fd.sync()
        }
        Files.move(next.toPath(), note.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    }
}

/**
 * An empty database to bring a backup into. It becomes the app's own only through [keep]; end it
 * with that or with [discard].
 */
class FreshStorage internal constructor(
    val storage: RealStorage,
    private val onKeep: () -> Unit,
    private val onDiscard: () -> Unit,
) {
    private var ended = false

    /** From the next start of the app, this is the database it opens. */
    fun keep() {
        check(!ended) { "This database was given up." }
        onKeep()
        ended = true
    }

    /** Closes and removes this database. Does nothing after [keep]. */
    fun discard() {
        if (ended) return
        ended = true
        runCatching { storage.close() }
        onDiscard()
    }
}

/**
 * Makes the next database, empty. Null when it cannot be made or opened, which leaves everything as
 * it was.
 *
 * @param remove removes a database made here, with the files SQLite keeps beside it
 */
internal suspend fun openFreshStorage(
    slots: DatabaseSlots,
    opener: (name: String) -> DatabaseOpener,
    wrapper: (alias: String) -> KeyWrapper,
    remove: (name: String) -> Unit,
    parts: StorageParts,
    log: (String) -> Unit,
): FreshStorage? {
    val number = slots.unused()
    val name = slots.databaseName(number)
    return when (val result = RealStorage.open(opener(name), wrapper(slots.keyAlias(number)), parts, log)) {
        is OpenResult.Ready -> FreshStorage(result.storage, { slots.use(number) }, { remove(name) })

        is OpenResult.Unavailable -> {
            remove(name)
            null
        }
    }
}
