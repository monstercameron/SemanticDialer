package dev.smartdialer.platform.audio.service

import android.content.Context
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.RemoteException
import dev.smartdialer.platform.audio.AudioFailure
import dev.smartdialer.platform.audio.privileged.CAPTURE_RATE
import dev.smartdialer.platform.audio.privileged.CaptureRoute
import dev.smartdialer.platform.audio.privileged.CaptureSide
import dev.smartdialer.platform.audio.privileged.SpeechRoute
import kotlin.system.exitProcess

/**
 * The privileged user service. Shizuku runs it as the shell, in its own process. It owns every
 * privileged audio object, passes audio through pipes and writes none of it to storage. Only this
 * app may use it, and its sessions end when the app's process does.
 */
class CallAudioUserService(context: Context) : ICallAudioService.Stub() {
    private val appUid = context.applicationInfo.uid
    private val sessions = CallAudioSessions(HiddenCallAudio(context))
    private val watched = HashSet<IBinder>()

    private fun requireApp() {
        val caller = Binder.getCallingUid()
        if (caller != appUid && caller != Process.myUid()) throw SecurityException("Not this app.")
    }

    private inline fun <T> asShell(block: () -> T): T {
        val token = Binder.clearCallingIdentity()
        return try {
            block()
        } finally {
            Binder.restoreCallingIdentity(token)
        }
    }

    /** Ends this client's sessions if its process dies. False when it is already dead. */
    private fun watch(client: IBinder): Boolean = synchronized(watched) {
        if (client in watched) return true
        try {
            client.linkToDeath(
                {
                    synchronized(watched) { watched.remove(client) }
                    sessions.closeOwner(client)
                },
                0,
            )
        } catch (_: RemoteException) {
            return false
        }
        watched.add(client)
        true
    }

    override fun destroy() {
        requireApp()
        sessions.closeAll()
        exitProcess(0)
    }

    override fun check(): Bundle {
        requireApp()
        return asShell { Wire.check(sessions.check()) }
    }

    override fun openCapture(
        side: Int,
        route: Int,
        sampleRate: Int,
        sink: ParcelFileDescriptor,
        client: IBinder,
    ): Bundle {
        requireApp()
        return asShell {
            val stream = ParcelFileDescriptor.AutoCloseOutputStream(sink)
            if (!watch(client)) {
                stream.close()
                return@asShell Wire.opened(Opened(0, AudioFailure.ServiceLost))
            }
            Wire.opened(
                sessions.openCapture(CaptureSide.entries[side], CaptureRoute.entries[route], sampleRate, stream, client),
            )
        }
    }

    override fun openSpeech(
        route: Int,
        sampleRate: Int,
        channels: Int,
        source: ParcelFileDescriptor,
        client: IBinder,
    ): Bundle {
        requireApp()
        return asShell {
            val stream = ParcelFileDescriptor.AutoCloseInputStream(source)
            if (!watch(client)) {
                stream.close()
                return@asShell Wire.opened(Opened(0, AudioFailure.ServiceLost))
            }
            Wire.opened(sessions.openSpeech(SpeechRoute.entries[route], sampleRate, channels, stream, client))
        }
    }

    override fun awaitEnd(session: Int, expectedBytes: Long): String {
        requireApp()
        return sessions.awaitEnd(session, expectedBytes)?.name.orEmpty()
    }

    override fun close(session: Int) {
        requireApp()
        asShell { sessions.close(session) }
    }

    override fun measure(side: Int, route: Int, millis: Int, client: IBinder): Bundle {
        requireApp()
        return asShell {
            if (!watch(client)) return@asShell Wire.measurement(AudioFailure.ServiceLost)
            Wire.measurement(
                sessions.measure(
                    CaptureSide.entries[side],
                    CaptureRoute.entries[route],
                    millis.coerceIn(1, MAX_MEASURE_MILLIS),
                    CAPTURE_RATE,
                    client,
                ),
            )
        }
    }
}
