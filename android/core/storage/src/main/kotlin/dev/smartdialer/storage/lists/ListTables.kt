package dev.smartdialer.storage.lists

/*
 * What the imported lists ask of their database, which is a file apart from the user's records: a
 * long import then never holds up a save made during a call.
 *
 * Each import writes its entries under a new generation. A list shows the entries of one generation,
 * so changing that one number replaces a whole list at once. Entries of a generation no list shows
 * are leftovers, of an import still running or one that ended early, and are removed in pieces.
 */

/** One listed number or prefix: the keyed hash it is found by and its sealed name, if it has one. */
internal class StoredEntry(val item: ByteArray, val body: ByteArray?)

/** What an import found, ready to be shown. [name] is sealed. */
internal class Publication(
    val generation: Long,
    val importedAt: Long,
    val numbers: Long,
    val prefixes: Long,
    val duplicates: Long,
    val invalid: Long,
    val name: ByteArray,
)

internal class StoredList(val id: Long, val kind: Long, val enabled: Boolean, val content: Publication)

/** An entry found in a list that is on. */
internal class Hit(val list: StoredList, val entry: StoredEntry)

/** Calls block. Each one happens wholly or not at all. */
internal interface ListTables : AutoCloseable {
    fun wrappedKey(): ByteArray?

    fun saveWrappedKey(wrapped: ByteArray)

    /** In the order they were added. */
    fun lists(): List<StoredList>

    /** A generation number never used before. */
    fun newGeneration(): Long

    /**
     * Adds the entries whose item the generation does not have yet. For each entry, true when it was
     * added.
     */
    fun addEntries(generation: Long, entries: List<StoredEntry>): BooleanArray

    /** Adds a list of [kind], switched on, and answers its id. */
    fun addList(kind: Long, content: Publication): Long

    /** Shows other content in a list. False, changing nothing, when there is no such list. */
    fun replaceContent(id: Long, content: Publication): Boolean

    /** False when there is no such list. */
    fun setEnabled(id: Long, enabled: Boolean): Boolean

    /** Removes the list, leaving its entries as leftovers. False when there is no such list. */
    fun removeList(id: Long): Boolean

    /** The entries with one of [items] in the lists that are on, all as of one moment. */
    fun find(items: List<ByteArray>): List<Hit>

    /** The generations no list shows. */
    fun leftovers(): List<Long>

    /** Removes up to [most] entries of a generation and answers how many. */
    fun deleteEntries(generation: Long, most: Int): Int

    /** Forgets a generation that has no entries left. */
    fun deleteGeneration(generation: Long)
}
