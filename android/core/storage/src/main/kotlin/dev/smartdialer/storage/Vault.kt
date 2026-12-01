package dev.smartdialer.storage

/** One saved item as it lies in the database. Only [section] is readable without the key. */
internal class Row(val key: Long, val section: String, val value: ByteArray)

internal interface RowStore {
    /** Every row, oldest first: a later row has a larger key. */
    fun readAll(): List<Row>
    fun insert(section: String, value: ByteArray): Long

    /** False when there is no row with this key. */
    fun update(key: Long, value: ByteArray): Boolean
}

/** Seals values. [context] is not stored, and opening needs the same one. */
internal interface ValueCipher {
    fun seal(plain: ByteArray, context: ByteArray): ByteArray
    fun open(sealed: ByteArray, context: ByteArray): ByteArray
}

/** Turns a tree of maps, lists, strings, numbers, booleans and nulls into bytes and back. */
internal interface TreeFormat {
    fun write(tree: Map<String, Any?>): ByteArray
    fun read(bytes: ByteArray): Map<*, *>
}

/** Something saved that could not be read or written. It carries no saved content. */
internal data class Problem(val section: String, val cause: String)

internal class Loaded<T>(val values: List<T>, val problems: List<Problem>)

private const val FORMAT = 1

/**
 * Private items, each sealed on its own. An item has a section, which is stored in the clear, and
 * an id inside that section, which is sealed with the value because it can name a person.
 *
 * A row that cannot be opened or understood is never changed or removed: the next change to its
 * item goes into a new row, and the newest readable row wins. Use from one thread at a time.
 */
internal class Vault(private val rows: RowStore, private val cipher: ValueCipher, private val format: TreeFormat) {
    /** The row that holds each item read or written here. */
    private val owned = HashMap<Pair<String, String>, Long>()

    /** The newest row of each section that could not be read. */
    private val unreadable = HashMap<String, Long>()

    /**
     * Reads every item. [decode] returns null for an item it does not know, which is left alone,
     * and throws for one it cannot understand.
     */
    fun <T : Any> load(decode: (section: String, id: String, data: Any?) -> T?): Loaded<T> {
        val found = LinkedHashMap<Pair<String, String>, T>()
        val problems = mutableListOf<Problem>()
        for (row in rows.readAll()) {
            try {
                val envelope = format.read(cipher.open(row.value, row.section.toByteArray()))
                require((envelope["v"] as Number).toInt() == FORMAT)
                val id = envelope["id"] as String
                val value = decode(row.section, id, envelope["data"]) ?: continue
                found[row.section to id] = value
                owned[row.section to id] = row.key
            } catch (e: Exception) {
                // Only the kind of failure: the message could quote the private value.
                unreadable[row.section] = row.key
                problems += Problem(row.section, e.javaClass.simpleName)
            }
        }
        return Loaded(found.values.toList(), problems)
    }

    fun write(section: String, id: String, data: Any?) {
        val envelope = mapOf("v" to FORMAT, "id" to id, "data" to data)
        val sealed = cipher.seal(format.write(envelope), section.toByteArray())
        val item = section to id
        // A row older than an unreadable one would lose to it if that one became readable again.
        val key = owned[item]?.takeIf { it > (unreadable[section] ?: 0L) }
        if (key == null || !rows.update(key, sealed)) owned[item] = rows.insert(section, sealed)
    }
}
