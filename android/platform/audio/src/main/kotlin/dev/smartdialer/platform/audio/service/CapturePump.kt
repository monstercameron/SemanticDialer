package dev.smartdialer.platform.audio.service

import dev.smartdialer.platform.audio.AudioFailure
import java.io.IOException
import java.io.OutputStream

internal const val ROUTE_TIMEOUT_MILLIS = 2_000L
private const val IDLE_MILLIS = 10L

/**
 * Moves one side of a call from a recorder into [sink]. Not a byte is passed on before Android has
 * said that the audio comes from the telephone network, and every piece is checked again, so that
 * the microphone is never taken for the caller. Run it once.
 */
internal class CapturePump(
    private val platform: CallAudioPlatform,
    private val recorder: PlatformRecorder,
    private val sink: OutputStream,
    private val chunkBytes: Int,
    private val clock: PumpClock = PumpClock.Real,
    private val allowedModes: Set<Int> = CALL_AUDIO_MODES,
    private val acceptsDevice: (Int) -> Boolean = { it == TELEPHONY_DEVICE },
) {
    @Volatile
    var stopRequested = false
        private set

    fun requestStop() {
        stopRequested = true
        // Ends a read that is waiting.
        runCatching { recorder.stop() }
    }

    /** Null when it was asked to stop, or the reader went away. */
    fun run(): AudioFailure? = try {
        if (platform.audioMode() !in allowedModes) {
            AudioFailure.WrongAudioMode
        } else if (stopRequested) {
            null
        } else {
            recorder.start()
            pump()
        }
    } catch (_: SecurityException) {
        AudioFailure.PermissionMissing
    } catch (_: Exception) {
        if (stopRequested) null else AudioFailure.OpenFailed
    } finally {
        runCatching { recorder.stop() }
        runCatching { recorder.release() }
    }

    private fun pump(): AudioFailure? {
        val buffer = ByteArray(chunkBytes)
        val deadline = clock.millis() + ROUTE_TIMEOUT_MILLIS
        var verified = false
        while (!stopRequested) {
            if (platform.audioMode() !in allowedModes) return AudioFailure.WrongAudioMode
            val read = recorder.read(buffer)
            if (stopRequested) break
            if (read < 0) return AudioFailure.Failed
            // Asked after reading: what was read is passed on only if the route is still right.
            val device = recorder.routedDeviceType()
            if (device != null && !acceptsDevice(device)) {
                return if (verified) AudioFailure.RouteChanged else AudioFailure.RouteNotTelephony
            }
            if (recorder.silenced()) return AudioFailure.Silenced
            if (device == null) {
                if (verified) return AudioFailure.RouteChanged
                if (clock.millis() >= deadline) return AudioFailure.RouteNotTelephony
                if (read == 0) clock.sleep(IDLE_MILLIS)
                continue
            }
            verified = true
            if (read == 0) {
                clock.sleep(IDLE_MILLIS)
                continue
            }
            try {
                sink.write(buffer, 0, read)
            } catch (_: IOException) {
                break
            }
        }
        return null
    }
}
