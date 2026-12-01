package dev.smartdialer.platform.audio.store

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val KEYSTORE = "AndroidKeyStore"
private const val TRANSFORMATION = "AES/GCM/NoPadding"
private const val VERSION: Byte = 1
private const val TAG_BITS = 128
internal const val AUDIO_KEY_ALIAS = "smartdialer.audio.wrap.v1"

/**
 * Seals file keys with an AES-GCM key that stays inside the Android Keystore. A sealed value is a
 * version byte, the length of the nonce, the nonce and the ciphertext with its tag.
 */
internal class KeystoreAudioKeyWrapper(private val alias: String = AUDIO_KEY_ALIAS) : AudioKeyWrapper {
    private val store by lazy { KeyStore.getInstance(KEYSTORE).apply { load(null) } }

    private fun existing(): SecretKey? =
        if (store.containsAlias(alias)) store.getKey(alias, null) as SecretKey else null

    @Synchronized
    private fun key(): SecretKey = existing() ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        .run {
            init(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
            generateKey()
        }

    override fun wrap(key: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        // The Keystore picks the nonce.
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(alias.toByteArray())
        val sealed = cipher.doFinal(key)
        return byteArrayOf(VERSION, cipher.iv.size.toByte()) + cipher.iv + sealed
    }

    override fun unwrap(wrapped: ByteArray): ByteArray {
        require(wrapped.size > 2 && wrapped[0] == VERSION) { "Not a sealed key." }
        val start = 2 + wrapped[1]
        val key = checkNotNull(existing()) { "The wrapping key is gone." }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, wrapped, 2, start - 2))
        cipher.updateAAD(alias.toByteArray())
        return cipher.doFinal(wrapped, start, wrapped.size - start)
    }
}
