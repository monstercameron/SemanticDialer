package dev.smartdialer.phone

/** How long each keypad tone sounds. */
internal const val TONE_MILLIS = 200L

/**
 * Sends keypad tones one at a time. Every tone that starts is stopped, either after [TONE_MILLIS]
 * or when the next key is pressed, even if the keypad has been closed by then.
 */
internal class ToneSender(
    private val play: (Char) -> Unit,
    private val stop: () -> Unit,
    private val schedule: (Runnable, Long) -> Unit,
    private val cancel: (Runnable) -> Unit,
) {
    private var sounding = false
    private val end = Runnable { finish() }

    fun send(key: Char) {
        finish()
        play(key)
        sounding = true
        schedule(end, TONE_MILLIS)
    }

    /** Stops the tone that is sounding, if any. */
    fun finish() {
        if (!sounding) return
        sounding = false
        cancel(end)
        stop()
    }
}
