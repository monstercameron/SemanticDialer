package dev.smartdialer.feature.records.common

import org.junit.Assert.assertEquals
import org.junit.Test

class AudioDownloadsTest {
    @Test
    fun sanitizesNamesSafely() {
        assertEquals("voicemail_1_855_425-5647", sanitizeDownloadName("voicemail +1 (855) 425-5647"))
        assertEquals("audio", sanitizeDownloadName("   ///   "))
    }

    @Test
    fun detectsAudioContainerFormatsFromHeaderBytes() {
        val wav = "RIFF\u0000\u0000\u0000\u0000WAVE".toByteArray()
        assertEquals(AudioFormat("wav", "audio/wav"), detectAudioFormat(wav, wav.size))

        val amr = "#!AMR\n".toByteArray()
        assertEquals(AudioFormat("amr", "audio/amr"), detectAudioFormat(amr, amr.size))

        val ogg = "OggS\u0000\u0002".toByteArray()
        assertEquals(AudioFormat("ogg", "audio/ogg"), detectAudioFormat(ogg, ogg.size))

        val m4a = "\u0000\u0000\u0000\u0018ftypM4A ".toByteArray()
        assertEquals(AudioFormat("m4a", "audio/mp4"), detectAudioFormat(m4a, m4a.size))

        val mp3 = "ID3\u0003\u0000".toByteArray()
        assertEquals(AudioFormat("mp3", "audio/mpeg"), detectAudioFormat(mp3, mp3.size))
    }
}
