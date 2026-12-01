package dev.smartdialer.storage.db

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Seals the data key under a key that never leaves the phone's keystore. */
internal interface KeyWrapper {
    fun wrap(key: ByteArray): ByteArray

    /** Throws when the wrapping key is gone or the value was changed. */
    fun unwrap(wrapped: ByteArray): ByteArray
}

internal const val DATA_KEY_BYTES = 32
private const val TRANSFORMATION = "AES/GCM/NoPadding"
private const val SEALED_VERSION: Byte = 1
private const val NONCE_BYTES = 12
private const val TAG_BITS = 128

/**
 * Seals column values with AES-GCM and makes the hashes rows are found by. Both keys come from the
 * data key, which is unwrapped once and kept only in memory.
 */
internal class ColumnCipher(dataKey: ByteArray, private val random: SecureRandom = SecureRandom()) {
    private val sealing = SecretKeySpec(derive(dataKey, "seal"), "AES")
    private val hashing = SecretKeySpec(derive(dataKey, "index"), HMAC)

    init {
        require(dataKey.size == DATA_KEY_BYTES) { "The data key has the wrong length." }
    }

    /** A version byte, a fresh nonce and the ciphertext with its tag. [context] is not stored. */
    fun seal(plain: ByteArray, context: ByteArray): ByteArray {
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, sealing, GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(context)
        return byteArrayOf(SEALED_VERSION) + nonce + cipher.doFinal(plain)
    }

    /** Throws for a value that was changed, moved to another [context] or sealed with another key. */
    fun open(sealed: ByteArray, context: ByteArray): ByteArray {
        require(sealed.size > 1 + NONCE_BYTES && sealed[0] == SEALED_VERSION) { "Not a sealed value." }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, sealing, GCMParameterSpec(TAG_BITS, sealed, 1, NONCE_BYTES))
        cipher.updateAAD(context)
        return cipher.doFinal(sealed, 1 + NONCE_BYTES, sealed.size - 1 - NONCE_BYTES)
    }

    /** The same [parts] of the same [kind] always give the same hash, which does not reveal them. */
    fun hash(kind: String, vararg parts: String): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            (listOf(kind) + parts).forEach {
                val text = it.toByteArray()
                out.writeInt(text.size)
                out.write(text)
            }
        }
        return Mac.getInstance(HMAC).run {
            init(hashing)
            doFinal(bytes.toByteArray())
        }
    }

    private companion object {
        const val HMAC = "HmacSHA256"

        fun derive(key: ByteArray, purpose: String): ByteArray = Mac.getInstance(HMAC).run {
            init(SecretKeySpec(key, HMAC))
            doFinal(purpose.toByteArray())
        }
    }
}
