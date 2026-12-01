package dev.smartdialer.storage.lists

import dev.smartdialer.storage.db.KeyWrapper
import dev.smartdialer.storage.db.MemoryKeyWrapper

/*
 * The computer's stand-in for the list database. It runs no SQL: the instrumented tests run these
 * same tests against SQLite.
 */

private class MemoryListData {
    var wrapped: ByteArray? = null
    val lists = LinkedHashMap<Long, StoredList>()
    val generations = LinkedHashSet<Long>()
    val entries = HashMap<Long, LinkedHashMap<List<Byte>, StoredEntry>>()
    var lastList = 0L
    var lastGeneration = 0L
}

private class MemoryListTables(private val data: MemoryListData) : ListTables {
    private var closed = false

    private fun <T> locked(block: MemoryListData.() -> T): T = synchronized(data) {
        check(!closed) { "The database is closed." }
        data.block()
    }

    override fun wrappedKey() = locked { wrapped }

    override fun saveWrappedKey(wrapped: ByteArray) = locked { this.wrapped = wrapped }

    override fun lists() = locked { lists.values.toList() }

    override fun newGeneration() = locked { (++lastGeneration).also(generations::add) }

    override fun addEntries(generation: Long, entries: List<StoredEntry>) = locked {
        val kept = this.entries.getOrPut(generation) { LinkedHashMap() }
        BooleanArray(entries.size) { kept.putIfAbsent(entries[it].item.toList(), entries[it]) == null }
    }

    override fun addList(kind: Long, content: Publication) = locked {
        val id = ++lastList
        lists[id] = StoredList(id, kind, true, content)
        id
    }

    private fun change(id: Long, to: (StoredList) -> StoredList) = locked {
        val old = lists[id]
        if (old != null) lists[id] = to(old)
        old != null
    }

    override fun replaceContent(id: Long, content: Publication) =
        change(id) { StoredList(id, it.kind, it.enabled, content) }

    override fun setEnabled(id: Long, enabled: Boolean) = change(id) { StoredList(id, it.kind, enabled, it.content) }

    override fun removeList(id: Long) = locked { lists.remove(id) != null }

    override fun find(items: List<ByteArray>) = locked {
        lists.values.filter { it.enabled }.flatMap { list ->
            val kept = entries[list.content.generation]
            items.mapNotNull { item -> kept?.get(item.toList())?.let { Hit(list, it) } }
        }
    }

    override fun leftovers() = locked {
        val shown = lists.values.map { it.content.generation }.toSet()
        generations.filterNot { it in shown }
    }

    override fun deleteEntries(generation: Long, most: Int) = locked {
        val kept = entries[generation] ?: return@locked 0
        val going = kept.keys.take(most)
        going.forEach(kept::remove)
        going.size
    }

    override fun deleteGeneration(generation: Long) = locked {
        check(entries[generation].isNullOrEmpty()) { "The generation still has entries." }
        entries.remove(generation)
        generations.remove(generation)
        Unit
    }

    override fun close() {
        closed = true
    }
}

private class MemoryListPlace : ListPlace() {
    private val data = MemoryListData()
    private val memoryWrapper = MemoryKeyWrapper()
    override val wrapper: KeyWrapper = memoryWrapper

    override fun openTables(): ListTables = MemoryListTables(data)

    override fun storedBytes(): List<ByteArray> = synchronized(data) {
        listOfNotNull(data.wrapped) +
            data.lists.values.map { it.content.name } +
            data.entries.values.flatMap { kept -> kept.values.flatMap { listOfNotNull(it.item, it.body) } }
    }

    override fun loseKey() = memoryWrapper.lose()
}

class ComputerListStoreTest : ListStoreTests() {
    override fun newPlace(): ListPlace = MemoryListPlace()
}
