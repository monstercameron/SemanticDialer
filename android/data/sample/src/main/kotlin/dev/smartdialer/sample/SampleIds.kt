/*
 * Sample implementations of every repository and of the telecom gateway (ARCHITECTURE.md
 * section 4). Android services get only the real objects, never these.
 */
package dev.smartdialer.sample

import dev.smartdialer.domain.platform.IdSource
import dev.smartdialer.model.SAMPLE_ID_PREFIX
import java.util.concurrent.ConcurrentHashMap

/** Marks the ids from [source] as sample ids. */
class SampleIds(private val source: IdSource) : IdSource {
    override fun newId(): String = SAMPLE_ID_PREFIX + source.newId()
}

/**
 * Maps one kind of typed id to the plain key AppState uses, and back. A sample id is the key with
 * the sample prefix; the [builtIn] keys have none. Any other id is its own key, and is remembered
 * while the app runs so that it reads back as it was written.
 */
internal class Keys(private val builtIn: Set<String> = emptySet()) {
    private val others: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun key(id: String): String = when {
        id in builtIn -> id
        id.startsWith(SAMPLE_ID_PREFIX) -> id.removePrefix(SAMPLE_ID_PREFIX)
        else -> id.also { others.add(it) }
    }

    fun id(key: String): String = if (key in builtIn || key in others) key else SAMPLE_ID_PREFIX + key
}

/**
 * The same for the ids AppState keeps as numbers: number 2 of the kind `sim` is `sample:sim-2`. Any
 * other id gets a free number, and reads back as it was written only while the app runs.
 */
internal class NumberedKeys(kind: String) {
    private val prefix = "$SAMPLE_ID_PREFIX$kind-"
    private val others = ConcurrentHashMap<Int, String>()

    /** The number for [id]. [used] are the numbers that are taken. */
    @Synchronized
    fun number(id: String, used: Collection<Int>): Int {
        others.entries.firstOrNull { it.value == id }?.let { return it.key }
        val own = id.removePrefix(prefix).toIntOrNull()
        if (own != null && id == prefix + own && !others.containsKey(own)) return own
        val next = ((used + others.keys).maxOrNull() ?: 0) + 1
        others[next] = id
        return next
    }

    fun id(number: Int): String = others[number] ?: (prefix + number)
}
