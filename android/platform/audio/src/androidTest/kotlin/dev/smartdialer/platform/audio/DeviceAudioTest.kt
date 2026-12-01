/*
 * Checks that need a phone but no call and no Shizuku. Compiled with the build; run them only on a
 * test device. None of them records or plays anything.
 */
package dev.smartdialer.platform.audio

import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.smartdialer.domain.export.MediaKind
import dev.smartdialer.platform.audio.service.CALL_AUDIO_MODES
import dev.smartdialer.platform.audio.service.HiddenCallAudio
import dev.smartdialer.platform.audio.service.TELEPHONY_DEVICE
import dev.smartdialer.platform.audio.shizuku.AndroidShizukuApi
import dev.smartdialer.platform.audio.shizuku.ShizukuAccess
import dev.smartdialer.platform.audio.shizuku.ShizukuState
import dev.smartdialer.platform.audio.store.EncryptedMediaStore
import dev.smartdialer.platform.audio.store.KeystoreAudioKeyWrapper
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class DeviceAudioTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun theCopiedConstantsMatchAndroid() {
        assertEquals(android.media.AudioDeviceInfo.TYPE_TELEPHONY, TELEPHONY_DEVICE)
        assertEquals(
            setOf(
                android.media.AudioManager.MODE_IN_CALL,
                android.media.AudioManager.MODE_CALL_SCREENING,
                android.media.AudioManager.MODE_CALL_REDIRECT,
            ),
            CALL_AUDIO_MODES,
        )
    }

    @Test
    fun filesSealedWithTheKeystoreOpenAgain() {
        val directory = File(context.cacheDir, "sealed-test")
        val store = EncryptedMediaStore(directory, KeystoreAudioKeyWrapper("smartdialer.audio.test"))
        val file = store.newFile(MediaKind.Recording)
        val content = ByteArray(100_000) { it.toByte() }
        try {
            store.write(file).use { it.write(content) }
            assertArrayEquals(content, store.read(file)!!.use { it.readBytes() })
            assertTrue(store.isWhole(file))
        } finally {
            store.delete(file)
        }
    }

    @Test
    fun theAppItselfIsNotTheShell() {
        assertEquals(false, HiddenCallAudio(context).isShell())
    }

    @Test
    fun shizukuIsNeverReadyWithoutItsPermission() {
        val state = ShizukuAccess(AndroidShizukuApi(context)).state.value
        val held = context.checkSelfPermission("moe.shizuku.manager.permission.API_V23")
        if (held != PackageManager.PERMISSION_GRANTED) assertTrue(state != ShizukuState.Ready)
    }

    @Test
    fun theShizukuProviderIsDeclaredAndGuarded() {
        val provider = context.packageManager.resolveContentProvider(
            "${context.packageName}.shizuku",
            PackageManager.ComponentInfoFlags.of(0),
        )
        assertEquals("android.permission.INTERACT_ACROSS_USERS_FULL", provider?.readPermission)
    }
}
