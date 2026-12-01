package dev.smartdialer.storage.db

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import dev.smartdialer.storage.LOG_TAG
import kotlinx.coroutines.withContext
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Where the user's own databases are. Sample data lives in another file. */
private fun slots(context: Context) = DatabaseSlots(checkNotNull(context.getDatabasePath("real-data.db").parentFile))

/**
 * Opens the real database, creating it empty the first time. Nothing is carried over from the
 * sample data. Main-safe. Call it once in the process.
 */
suspend fun openRealStorage(context: Context, parts: StorageParts): OpenResult = withContext(parts.dispatchers.io) {
    val slots = slots(context)
    val number = slots.current()
    if (number == null) {
        OpenResult.Unavailable(UnavailableReason.DatabaseUnreadable)
    } else {
        RealStorage.open(
            AndroidDatabase.opener(context, slots.databaseName(number)),
            KeystoreKeyWrapper(slots.keyAlias(number)),
            parts,
            log = { Log.w(LOG_TAG, it) },
        )
    }
}

/**
 * Makes a new, empty database to bring a backup into when [openRealStorage] could not use the
 * saved one, which is left exactly as it is. Null when none can be made. Main-safe.
 */
suspend fun openRecoveryStorage(context: Context, parts: StorageParts): FreshStorage? =
    withContext(parts.dispatchers.io) {
        openFreshStorage(
            slots(context),
            opener = { AndroidDatabase.opener(context, it) },
            wrapper = ::KeystoreKeyWrapper,
            remove = { context.deleteDatabase(it) },
            parts = parts,
            log = { Log.w(LOG_TAG, it) },
        )
    }

/**
 * TEST SEAM, used only by installed tests: opens a second, separate database called [name], with the
 * same SQLite helper and Keystore wrapping as [openRealStorage] but a key alias of its own, so that
 * two app instances can exist in one process without touching the user's data. Main-safe.
 * Remove it with [removeNamedStorage].
 */
suspend fun openNamedStorage(context: Context, parts: StorageParts, name: String): OpenResult =
    withContext(parts.dispatchers.io) {
        RealStorage.open(
            AndroidDatabase.opener(context, namedDatabase(name)),
            KeystoreKeyWrapper(namedAlias(name)),
            parts,
            log = { Log.w(LOG_TAG, it) },
        )
    }

/** Deletes what [openNamedStorage] made under [name]: the database and its Keystore key. */
fun removeNamedStorage(context: Context, name: String) {
    context.deleteDatabase(namedDatabase(name))
    KeyStore.getInstance(KEYSTORE).apply { load(null) }.deleteEntry(namedAlias(name))
}

private fun namedDatabase(name: String) = "named-$name.db"

private fun namedAlias(name: String) = "smartdialer.named.$name"

private const val KEYSTORE = "AndroidKeyStore"
private const val TRANSFORMATION = "AES/GCM/NoPadding"
private const val WRAPPED_VERSION: Byte = 1
private const val TAG_BITS = 128

/**
 * Wraps the data key with an AES-GCM key that stays inside the Android Keystore. A wrapped value is
 * a version byte, the length of the nonce, the nonce and the ciphertext with its tag.
 */
internal class KeystoreKeyWrapper(private val alias: String) : KeyWrapper {
    private val store by lazy { KeyStore.getInstance(KEYSTORE).apply { load(null) } }

    private fun existing(): SecretKey? =
        if (store.containsAlias(alias)) store.getKey(alias, null) as SecretKey else null

    private fun create(): SecretKey {
        val spec = KeyGenParameterSpec.Builder(
            alias,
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

    override fun wrap(key: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        // The Keystore picks the nonce.
        cipher.init(Cipher.ENCRYPT_MODE, existing() ?: create())
        cipher.updateAAD(alias.toByteArray())
        val sealed = cipher.doFinal(key)
        return byteArrayOf(WRAPPED_VERSION, cipher.iv.size.toByte()) + cipher.iv + sealed
    }

    override fun unwrap(wrapped: ByteArray): ByteArray {
        require(wrapped.size > 2 && wrapped[0] == WRAPPED_VERSION) { "Not a wrapped key." }
        val start = 2 + wrapped[1]
        val key = checkNotNull(existing()) { "The wrapping key is gone." }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, wrapped, 2, start - 2))
        cipher.updateAAD(alias.toByteArray())
        return cipher.doFinal(wrapped, start, wrapped.size - start)
    }
}
