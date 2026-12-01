package dev.smartdialer.phone

import org.junit.Assert.assertEquals
import org.junit.Test

class ToneSenderTest {
    private val sent = mutableListOf<String>()
    private val waiting = mutableListOf<Runnable>()
    private val tones = ToneSender(
        play = { sent += "play $it" },
        stop = { sent += "stop" },
        schedule = { task, _ -> waiting += task },
        cancel = { waiting -= it },
    )

    @Test
    fun aToneStopsByItself() {
        tones.send('5')
        waiting.removeAt(0).run()
        assertEquals(listOf("play 5", "stop"), sent)
    }

    @Test
    fun theNextKeyStopsTheToneBeforeIt() {
        tones.send('1')
        tones.send('#')
        assertEquals(listOf("play 1", "stop", "play #"), sent)
        assertEquals(1, waiting.size)
    }

    @Test
    fun finishingTwiceStopsOnce() {
        tones.send('*')
        tones.finish()
        tones.finish()
        assertEquals(listOf("play *", "stop"), sent)
        assertEquals(0, waiting.size)
    }
}
