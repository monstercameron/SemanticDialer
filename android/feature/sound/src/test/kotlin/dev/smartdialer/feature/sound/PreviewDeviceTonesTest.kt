package dev.smartdialer.feature.sound

import dev.smartdialer.feature.sound.device.DeviceTone
import dev.smartdialer.feature.sound.device.DeviceTones
import dev.smartdialer.feature.sound.device.PreviewDeviceTones
import dev.smartdialer.feature.sound.device.ToneOrigin
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewDeviceTonesTest {
    /** The real phone, which a preview may only ask for its own ringtones. */
    private object Phone : DeviceTones {
        val bell = DeviceTone("content://media/1", "Bell", ToneOrigin.Phone)

        override suspend fun phoneTones() = listOf(bell)

        override suspend fun pickedFiles(): List<DeviceTone> = error("The user's files were read.")

        override suspend fun keep(uri: String): DeviceTone = error("A file was copied.")

        override suspend fun remove(uri: String): Boolean = error("A file was deleted.")
    }

    @Test
    fun aSamplePreviewTouchesNoRealFile() = runTest {
        val tones = PreviewDeviceTones(Phone, mutableListOf(), "Sample file")

        assertEquals(listOf(Phone.bell), tones.phoneTones())
        assertTrue(tones.pickedFiles().isEmpty())
        val kept = tones.keep("content://picked/7")
        tones.keep("content://picked/7")
        assertEquals(listOf(kept), tones.pickedFiles())
        assertTrue(tones.remove(kept.uri))
        assertTrue(tones.remove("file:///data/user/0/dev.smartdialer/files/sounds/real.audio"))
        assertTrue(tones.pickedFiles().isEmpty())
    }
}
