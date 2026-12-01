package dev.smartdialer.platform.audio.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.Binder
import android.os.IBinder
import android.os.ParcelFileDescriptor
import dev.smartdialer.platform.audio.AudioFailure
import dev.smartdialer.platform.audio.CallAudioException
import dev.smartdialer.platform.audio.privileged.CaptureRoute
import dev.smartdialer.platform.audio.privileged.CaptureSession
import dev.smartdialer.platform.audio.privileged.CaptureSide
import dev.smartdialer.platform.audio.privileged.Measurement
import dev.smartdialer.platform.audio.privileged.PrivilegedAudio
import dev.smartdialer.platform.audio.privileged.PrivilegedAudioProvider
import dev.smartdialer.platform.audio.privileged.ServiceCheck
import dev.smartdialer.platform.audio.privileged.SpeechRoute
import dev.smartdialer.platform.audio.privileged.SpeechSession
import dev.smartdialer.platform.audio.privileged.interruptible
import dev.smartdialer.platform.audio.service.CallAudioUserService
import dev.smartdialer.platform.audio.service.ICallAudioService
import dev.smartdialer.platform.audio.service.Wire
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import java.io.IOException

/** Raise it when the service or its interface changes, so that Shizuku starts the new one. */
private const val SERVICE_VERSION = 1
private const val BIND_TIMEOUT_MILLIS = 10_000L

/** Binds the user service through Shizuku. */
internal class ShizukuAudioProvider(
    context: Context,
    private val access: ShizukuAccess,
    private val main: CoroutineDispatcher,
    private val io: CoroutineDispatcher,
) : PrivilegedAudioProvider {
    private val arguments = Shizuku.UserServiceArgs(
        ComponentName(context.packageName, CallAudioUserService::class.java.name),
    )
        // It ends with the app's process.
        .daemon(false)
        .processNameSuffix("callaudio")
        .debuggable(false)
        .version(SERVICE_VERSION)

    /** Tells the service who owns its sessions, so that they end if this process does. */
    private val client = Binder()
    private val binding = Mutex()

    @Volatile
    private var bound: ICallAudioService? = null

    @Volatile
    private var waiting: CompletableDeferred<ICallAudioService>? = null

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            if (binder == null || !binder.pingBinder()) return
            val service = ICallAudioService.Stub.asInterface(binder)
            bound = service
            waiting?.complete(service)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            bound = null
        }
    }

    override suspend fun connect(): PrivilegedAudio = binding.withLock {
        access.refresh()
        if (access.state.value != ShizukuState.Ready) throw CallAudioException(AudioFailure.ShizukuUnavailable)
        val service = bound?.takeIf { it.asBinder().pingBinder() } ?: bind()
        BinderPrivilegedAudio(service, client, io)
    }

    private suspend fun bind(): ICallAudioService {
        val answer = CompletableDeferred<ICallAudioService>()
        waiting = answer
        try {
            withContext(main) { Shizuku.bindUserService(arguments, connection) }
        } catch (failed: RuntimeException) {
            throw CallAudioException(AudioFailure.ServiceLost, failed)
        }
        return withTimeoutOrNull(BIND_TIMEOUT_MILLIS) { answer.await() }
            ?: throw CallAudioException(AudioFailure.ServiceLost)
    }
}

/** Runs a binder call; a dead or refusing service is [AudioFailure.ServiceLost]. */
private fun <T> remote(block: () -> T): T = try {
    block()
} catch (failed: CallAudioException) {
    throw failed
} catch (failed: Exception) {
    throw CallAudioException(AudioFailure.ServiceLost, failed)
}

/** The user service over its binder. Audio goes through pipes. */
internal class BinderPrivilegedAudio(
    private val service: ICallAudioService,
    private val client: IBinder,
    private val io: CoroutineDispatcher,
) : PrivilegedAudio {
    override suspend fun check(): ServiceCheck = withContext(io) { remote { Wire.readCheck(service.check()) } }

    override suspend fun openCapture(side: CaptureSide, route: CaptureRoute, sampleRate: Int): CaptureSession =
        opening({ ours, theirs ->
            val opened = Wire.readOpened(service.openCapture(side.ordinal, route.ordinal, sampleRate, theirs, client))
            opened.failure?.let { throw CallAudioException(it) }
            BinderCapture(service, opened.session, ours, io)
        }, serviceWrites = true)

    override suspend fun openSpeech(route: SpeechRoute, sampleRate: Int, channels: Int): SpeechSession =
        opening({ ours, theirs ->
            val opened = Wire.readOpened(service.openSpeech(route.ordinal, sampleRate, channels, theirs, client))
            opened.failure?.let { throw CallAudioException(it) }
            BinderSpeech(service, opened.session, ours, io)
        }, serviceWrites = false)

    /**
     * Makes a pipe and gives one end to the service. Our copy of that end is closed afterwards, so
     * that the service closing its own ends the stream. Our end is closed unless a session owns it.
     */
    private suspend fun <T : Any> opening(
        open: (ours: ParcelFileDescriptor, theirs: ParcelFileDescriptor) -> T,
        serviceWrites: Boolean,
    ): T {
        var made: T? = null
        try {
            withContext(io) {
                remote {
                    val (readEnd, writeEnd) = ParcelFileDescriptor.createPipe()
                    val ours = if (serviceWrites) readEnd else writeEnd
                    try {
                        (if (serviceWrites) writeEnd else readEnd).use { made = open(ours, it) }
                    } finally {
                        if (made == null) ours.close()
                    }
                }
            }
        } catch (failed: Throwable) {
            // Also when cancelled just after opening: a session nobody gets must not stay open.
            (made as? CaptureSession)?.close()
            (made as? SpeechSession)?.close()
            throw failed
        }
        return checkNotNull(made)
    }

    // The service bounds how long this blocks.
    override suspend fun measure(side: CaptureSide, route: CaptureRoute, millis: Int): Measurement = withContext(io) {
        remote { Wire.readMeasurement(service.measure(side.ordinal, route.ordinal, millis, client)) }
    }
}

private class BinderCapture(
    private val service: ICallAudioService,
    private val session: Int,
    pipe: ParcelFileDescriptor,
    private val io: CoroutineDispatcher,
) : CaptureSession {
    private val input = ParcelFileDescriptor.AutoCloseInputStream(pipe)

    override suspend fun read(into: ByteArray): Int = interruptible(io, ::close) {
        try {
            input.read(into)
        } catch (_: IOException) {
            -1
        }
    }

    override suspend fun failure(): AudioFailure? = interruptible(io, ::close) {
        remote { Wire.failure(service.awaitEnd(session, 0)) }
    }

    override fun close() {
        // The service first: that ends the stream and wakes a waiting read.
        runCatching { service.close(session) }
        runCatching { input.close() }
    }
}

private class BinderSpeech(
    private val service: ICallAudioService,
    private val session: Int,
    pipe: ParcelFileDescriptor,
    private val io: CoroutineDispatcher,
) : SpeechSession {
    private val output = ParcelFileDescriptor.AutoCloseOutputStream(pipe)

    @Volatile
    private var sent = 0L

    override suspend fun write(pcm: ByteArray) = interruptible(io, ::close) {
        try {
            output.write(pcm)
            sent += pcm.size
        } catch (broken: IOException) {
            // The service stopped listening; it knows why.
            val why = remote { Wire.failure(service.awaitEnd(session, sent)) }
            throw CallAudioException(why ?: AudioFailure.Failed, broken)
        }
    }

    override suspend fun finish(): AudioFailure? = interruptible(io, ::close) {
        runCatching { output.close() }
        remote { Wire.failure(service.awaitEnd(session, sent)) }
    }

    override fun close() {
        // The service first, so that it does not take the end of the pipe for the end of the speech.
        runCatching { service.close(session) }
        runCatching { output.close() }
    }
}
