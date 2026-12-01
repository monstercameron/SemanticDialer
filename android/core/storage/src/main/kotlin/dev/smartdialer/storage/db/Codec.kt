package dev.smartdialer.storage.db

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

/** The fields of one saved item: null, Boolean, Long, Double, String, lists and further fields. */
internal typealias Fields = Map<String, Any?>

/**
 * Turns [Fields] into bytes and back, the same way on the phone and on the computer. The first byte
 * is the format version; bytes of an unknown version, or with anything left over, are not read.
 */
internal object Codec {
    private const val VERSION = 1
    private const val NULL = 0
    private const val FALSE = 1
    private const val TRUE = 2
    private const val LONG = 3
    private const val DOUBLE = 4
    private const val TEXT = 5
    private const val LIST = 6
    private const val MAP = 7

    fun write(fields: Fields): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use {
            it.writeByte(VERSION)
            it.value(fields)
        }
        return bytes.toByteArray()
    }

    fun read(bytes: ByteArray): Fields {
        val input = DataInputStream(ByteArrayInputStream(bytes))
        require(input.readUnsignedByte() == VERSION) { "Unknown format." }
        val value = input.value()
        require(input.read() == -1) { "Unknown format." }
        @Suppress("UNCHECKED_CAST")
        return value as Fields
    }

    private fun DataOutputStream.text(text: String) {
        val bytes = text.toByteArray()
        writeInt(bytes.size)
        write(bytes)
    }

    private fun DataOutputStream.value(value: Any?) {
        when (value) {
            null -> writeByte(NULL)

            is Boolean -> writeByte(if (value) TRUE else FALSE)

            is Int -> value(value.toLong())

            is Long -> {
                writeByte(LONG)
                writeLong(value)
            }

            is Double -> {
                writeByte(DOUBLE)
                writeDouble(value)
            }

            is String -> {
                writeByte(TEXT)
                text(value)
            }

            is Collection<*> -> {
                writeByte(LIST)
                writeInt(value.size)
                value.forEach { value(it) }
            }

            is Map<*, *> -> {
                writeByte(MAP)
                writeInt(value.size)
                value.forEach { (key, item) ->
                    text(key as String)
                    value(item)
                }
            }

            else -> error("Cannot save a ${value.javaClass.simpleName}")
        }
    }

    /** A length that cannot be longer than what is left, so damaged bytes cannot ask for memory. */
    private fun DataInputStream.length(): Int = readInt().also { require(it in 0..available()) { "Damaged." } }

    private fun DataInputStream.text(): String = String(ByteArray(length()).also { readFully(it) })

    private fun DataInputStream.value(): Any? = when (readUnsignedByte()) {
        NULL -> null
        FALSE -> false
        TRUE -> true
        LONG -> readLong()
        DOUBLE -> readDouble()
        TEXT -> text()
        LIST -> List(length()) { value() }
        MAP -> LinkedHashMap<String, Any?>().also { map -> repeat(length()) { map[text()] = value() } }
        else -> error("Unknown format.")
    }
}
