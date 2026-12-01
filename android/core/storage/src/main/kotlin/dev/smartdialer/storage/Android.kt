package dev.smartdialer.storage

import android.content.ContentValues
import android.content.Context
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

// The parts of storage that only exist on Android. Everything else is tested on the computer.

internal const val LOG_TAG = "SmartDialerStorage"

/**
 * Holds the invented sample data and nothing else. Real data, when it arrives, goes in its own
 * file, so the two can never mix and deleting this one wipes the samples.
 */
private const val SAMPLE_DATABASE = "sample-data.db"
private const val VERSION = 1
private const val TABLE = "item"

/** Android's default deletes a damaged database. This keeps the file as it is. */
private val keepDamagedFile = DatabaseErrorHandler {
    Log.e(LOG_TAG, "The database is damaged. It was left in place.")
}

internal class SqliteRows(context: Context) :
    SQLiteOpenHelper(context, SAMPLE_DATABASE, null, VERSION, keepDamagedFile),
    RowStore {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS $TABLE (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, section TEXT NOT NULL, value BLOB NOT NULL)",
        )
    }

    /** A later version changes or adds to the tables here. It never drops them. */
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    /** An older app opens a newer database as it is, instead of failing or clearing it. */
    override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    override fun readAll(): List<Row> =
        readableDatabase.query(TABLE, arrayOf("id", "section", "value"), null, null, null, null, "id").use {
            buildList { while (it.moveToNext()) add(Row(it.getLong(0), it.getString(1), it.getBlob(2))) }
        }

    override fun insert(section: String, value: ByteArray): Long {
        val row = ContentValues().apply {
            put("section", section)
            put("value", value)
        }
        return writableDatabase.insertOrThrow(TABLE, null, row)
    }

    override fun update(key: Long, value: ByteArray): Boolean {
        val row = ContentValues().apply { put("value", value) }
        return writableDatabase.update(TABLE, row, "id = ?", arrayOf(key.toString())) == 1
    }
}

private const val KEYSTORE = "AndroidKeyStore"
private const val KEY_ALIAS = "smartdialer.private.v1"
private const val TRANSFORMATION = "AES/GCM/NoPadding"
private const val SEALED_VERSION: Byte = 1
private const val TAG_BITS = 128

/**
 * AES-GCM under a key that stays inside the Android Keystore. A sealed value is a version byte,
 * the length of the nonce, the nonce and the ciphertext with its tag.
 */
internal class KeystoreCipher : ValueCipher {
    private val store by lazy { KeyStore.getInstance(KEYSTORE).apply { load(null) } }

    /** The key, or null when none was ever made. A key that exists is never replaced. */
    private fun existingKey(): SecretKey? =
        if (store.containsAlias(KEY_ALIAS)) store.getKey(KEY_ALIAS, null) as SecretKey else null

    private fun newKey(): SecretKey {
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).run {
            init(spec)
            generateKey()
        }
    }

    override fun seal(plain: ByteArray, context: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        // The Keystore picks a fresh nonce for every value.
        cipher.init(Cipher.ENCRYPT_MODE, existingKey() ?: newKey())
        cipher.updateAAD(context)
        val sealed = cipher.doFinal(plain)
        return byteArrayOf(SEALED_VERSION, cipher.iv.size.toByte()) + cipher.iv + sealed
    }

    override fun open(sealed: ByteArray, context: ByteArray): ByteArray {
        require(sealed.size > 2 && sealed[0] == SEALED_VERSION)
        val start = 2 + sealed[1]
        val key = checkNotNull(existingKey()) { "The key is gone." }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, sealed, 2, start - 2))
        cipher.updateAAD(context)
        return cipher.doFinal(sealed, start, sealed.size - start)
    }
}

internal object JsonFormat : TreeFormat {
    override fun write(tree: Map<String, Any?>): ByteArray = toJson(tree).toString().toByteArray()

    override fun read(bytes: ByteArray): Map<*, *> = fromJson(JSONObject(String(bytes))) as Map<*, *>

    private fun toJson(value: Any?): Any = when (value) {
        null -> JSONObject.NULL

        is Map<*, *> -> JSONObject().also { json ->
            value.forEach { (key, item) -> json.put(key as String, toJson(item)) }
        }

        is List<*> -> JSONArray().also { json -> value.forEach { json.put(toJson(it)) } }

        is String, is Boolean, is Int, is Long -> value

        else -> error("Cannot save a ${value.javaClass.simpleName}")
    }

    private fun fromJson(value: Any?): Any? = when (value) {
        JSONObject.NULL -> null
        is JSONObject -> value.keys().asSequence().associateWith { fromJson(value.get(it)) }
        is JSONArray -> List(value.length()) { fromJson(value.get(it)) }
        else -> value
    }
}

/** Unencrypted preferences, for settings only. */
internal class PreferenceSettings(context: Context) : PlainSettings {
    private val preferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    override fun readAll(): Map<String, Any?> = preferences.all

    override fun write(key: String, value: Any) {
        val edit = preferences.edit()
        when (value) {
            is String -> edit.putString(key, value)
            is Boolean -> edit.putBoolean(key, value)
            is Int -> edit.putInt(key, value)
            is Set<*> -> edit.putStringSet(key, value.map { it as String }.toSet())
            else -> error("Cannot save a ${value.javaClass.simpleName}")
        }
        // commit, not apply: this already runs off the main thread, and the value must be on disk
        // even if the app is stopped a moment later.
        check(edit.commit()) { "The settings file could not be written." }
    }
}
