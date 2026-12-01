package dev.smartdialer.storage

import dev.smartdialer.ui.data.AppState
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.util.concurrent.Executor

internal class FakeRows : RowStore {
    val rows = mutableListOf<Row>()
    var writes = 0

    override fun readAll(): List<Row> = rows.toList()

    override fun insert(section: String, value: ByteArray): Long {
        writes++
        val key = (rows.lastOrNull()?.key ?: 0L) + 1
        rows.add(Row(key, section, value))
        return key
    }

    override fun update(key: Long, value: ByteArray): Boolean {
        val index = rows.indexOfFirst { it.key == key }
        if (index < 0) return false
        writes++
        rows[index] = Row(key, rows[index].section, value)
        return true
    }
}

/**
 * Not real encryption: it flips every byte, so no text stays readable, and it refuses a value
 * sealed with another key or context.
 */
internal class FakeCipher(private val key: Byte = 0x5A) : ValueCipher {
    var broken = false

    private fun header(context: ByteArray) = byteArrayOf(key, context.size.toByte()) + context

    private fun flip(bytes: ByteArray) = ByteArray(bytes.size) { (bytes[it].toInt() xor key.toInt()).toByte() }

    override fun seal(plain: ByteArray, context: ByteArray): ByteArray {
        check(!broken)
        return header(context) + flip(plain)
    }

    override fun open(sealed: ByteArray, context: ByteArray): ByteArray {
        check(!broken)
        val header = header(context)
        require(sealed.size >= header.size && sealed.copyOf(header.size).contentEquals(header))
        return flip(sealed.copyOfRange(header.size, sealed.size))
    }
}

/** Java serialization stands in for org.json, which only exists on Android. */
internal object FakeFormat : TreeFormat {
    override fun write(tree: Map<String, Any?>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ObjectOutputStream(bytes).use { it.writeObject(tree) }
        return bytes.toByteArray()
    }

    override fun read(bytes: ByteArray): Map<*, *> =
        ObjectInputStream(ByteArrayInputStream(bytes)).use { it.readObject() as Map<*, *> }
}

internal class FakeSettings : PlainSettings {
    val values = mutableMapOf<String, Any>()
    var writes = 0

    override fun readAll(): Map<String, Any?> = values.toMap()

    override fun write(key: String, value: Any) {
        writes++
        values[key] = value
    }
}

/** What stays on the phone between runs of the app. */
internal class Disk {
    val rows = FakeRows()
    val settings = FakeSettings()
}

/** One run of the app: load what is on [disk], then watch for changes. */
internal class Run(disk: Disk, cipher: ValueCipher = FakeCipher()) {
    val app = AppState()
    val failures = mutableListOf<Problem>()
    private val keeper = Keeper(app, disk.settings, Vault(disk.rows, cipher, FakeFormat)) { failures.add(it) }
    private val direct = Executor { it.run() }

    val problems: List<Problem>
    private val watched: List<Watched>

    init {
        val settingProblems = keeper.restoreSettings()
        val loaded = keeper.readPrivate()
        loaded.values.forEach { it() }
        problems = settingProblems + loaded.problems
        watched = keeper.watchSettings(direct) + keeper.watchPrivate(direct)
    }

    /** On the phone each change is noticed by itself; here the test asks. */
    fun save() = watched.forEach { it.offer(it.read()) }
}
