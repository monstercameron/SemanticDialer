package dev.smartdialer.platform.audio.service

import dev.smartdialer.platform.audio.AudioFailure
import java.io.IOException
import java.io.InputStream

internal const val WRITE_STALL_MILLIS = 3_000L
internal const val DRAIN_TIMEOUT_MILLIS = 5_000L
private const val WAIT_MILLIS = 5L

/**
 * Plays [source] into a call. Only silence is written until Android has said that the track goes to
 * the telephone network, so speech never reaches a loudspeaker; if the route moves, the sound is
 * thrown away at once. Run it once.
 */
internal class SpeechPump(
    private val platform: CallAudioPlatform,
    private val player: PlatformPlayer,
    private val source: InputStream,
    private val clock: PumpClock = PumpClock.Real,
) {
    @Volatile
    var stopRequested = false
        private set

    /** The speech bytes read from the source. Final once [run] has returned. */
    @Volatile
    var bytesTaken = 0L
        private set

    /** Bytes handed to the player, silence included. */
    private var bytesWritten = 0L

    fun requestStop() {
        stopRequested = true
        runCatching { player.stopNow() }
    }

    /** Null only when all of the source was played, to its end. */
    fun run(): AudioFailure? = try {
        if (platform.audioMode() !in CALL_AUDIO_MODES) {
            AudioFailure.WrongAudioMode
        } else if (stopRequested) {
            AudioFailure.CallEnded
        } else {
            player.start()
            verifyRoute() ?: play() ?: drain()
        }
    } catch (_: SecurityException) {
        AudioFailure.PermissionMissing
    } catch (_: IOException) {
        if (stopRequested) AudioFailure.CallEnded else AudioFailure.Failed
    } catch (_: Exception) {
        AudioFailure.OpenFailed
    } finally {
        runCatching { player.stopNow() }
        runCatching { player.release() }
    }

    private fun silence() = ByteArray(player.chunkBytes)

    /** Why playing may not go on, or null. */
    private fun blocker(): AudioFailure? = when {
        stopRequested -> AudioFailure.CallEnded

        // Once speech has begun, leaving the call mode means the call is over.
        platform.audioMode() !in CALL_AUDIO_MODES -> AudioFailure.CallEnded

        player.routedDeviceType() != TELEPHONY_DEVICE -> AudioFailure.RouteChanged

        else -> null
    }

    private fun verifyRoute(): AudioFailure? {
        val deadline = clock.millis() + ROUTE_TIMEOUT_MILLIS
        val quiet = silence()
        while (!stopRequested) {
            if (platform.audioMode() !in CALL_AUDIO_MODES) return AudioFailure.WrongAudioMode
            val written = player.write(quiet, 0, quiet.size)
            if (written < 0) return AudioFailure.Failed
            bytesWritten += written
            when (player.routedDeviceType()) {
                TELEPHONY_DEVICE -> return null
                null -> Unit
                else -> return AudioFailure.RouteNotTelephony
            }
            if (clock.millis() >= deadline) return AudioFailure.RouteNotTelephony
            clock.sleep(WAIT_MILLIS)
        }
        return AudioFailure.CallEnded
    }

    private fun play(): AudioFailure? {
        val buffer = ByteArray(player.chunkBytes)
        var held = 0
        while (true) {
            blocker()?.let { return it }
            val read = source.read(buffer, held, buffer.size - held)
            if (read < 0) break
            bytesTaken += read
            held += read
            // Only whole frames go to the track.
            val whole = held - held % player.frameBytes
            if (whole > 0) {
                writeAll(buffer, whole)?.let { return it }
                System.arraycopy(buffer, whole, buffer, 0, held - whole)
                held -= whole
            }
        }
        return null
    }

    private fun writeAll(data: ByteArray, length: Int): AudioFailure? {
        var from = 0
        var deadline = clock.millis() + WRITE_STALL_MILLIS
        while (from < length) {
            // The route is checked before every piece.
            blocker()?.let { return it }
            val written = player.write(data, from, length - from)
            when {
                written < 0 -> return if (stopRequested) AudioFailure.CallEnded else AudioFailure.Failed

                written == 0 -> {
                    if (clock.millis() >= deadline) return AudioFailure.Stalled
                    clock.sleep(WAIT_MILLIS)
                }

                else -> {
                    from += written
                    bytesWritten += written
                    deadline = clock.millis() + WRITE_STALL_MILLIS
                }
            }
        }
        return null
    }

    /** Waits until the last speech frame has been played, pushing it out with silence. */
    private fun drain(): AudioFailure? {
        val target = bytesWritten / player.frameBytes
        val quiet = silence()
        val deadline = clock.millis() + DRAIN_TIMEOUT_MILLIS
        while (true) {
            blocker()?.let { return it }
            if (player.playedFrames() >= target) return null
            if (clock.millis() >= deadline) return AudioFailure.Stalled
            if (player.write(quiet, 0, quiet.size) < 0) return AudioFailure.Failed
            clock.sleep(WAIT_MILLIS)
        }
    }
}
