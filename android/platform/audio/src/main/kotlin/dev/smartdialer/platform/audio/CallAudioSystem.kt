package dev.smartdialer.platform.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import dev.smartdialer.domain.export.MediaKind
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.domain.recording.AudioSide
import dev.smartdialer.domain.recording.CallAudioCapture
import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.domain.recording.CallAudioInjector
import dev.smartdialer.domain.recording.RecordingGrant
import dev.smartdialer.model.CallId
import dev.smartdialer.platform.audio.capability.CallSetups
import dev.smartdialer.platform.audio.capability.PhoneAudioCapabilities
import dev.smartdialer.platform.audio.capability.SystemIdentity
import dev.smartdialer.platform.audio.capture.PrivilegedCallCapture
import dev.smartdialer.platform.audio.privileged.CAPTURE_RATE
import dev.smartdialer.platform.audio.privileged.CaptureSide
import dev.smartdialer.platform.audio.probe.AudioProbe
import dev.smartdialer.platform.audio.probe.DiskProbeFile
import dev.smartdialer.platform.audio.probe.ProbeResults
import dev.smartdialer.platform.audio.record.AudioLedger
import dev.smartdialer.platform.audio.record.CallRecorder
import dev.smartdialer.platform.audio.shizuku.AndroidShizukuApi
import dev.smartdialer.platform.audio.shizuku.ShizukuAccess
import dev.smartdialer.platform.audio.shizuku.ShizukuAudioProvider
import dev.smartdialer.platform.audio.speech.PrivilegedCallInjector
import dev.smartdialer.platform.audio.speech.SpeechPlayer
import dev.smartdialer.platform.audio.store.EncryptedMediaStore
import dev.smartdialer.platform.audio.store.recordingFiles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.onEach
import java.io.File

/**
 * The call audio of the app: make one for the process. It connects Shizuku, the tests, capture,
 * speech and the encrypted files. Nothing privileged starts until something is asked of it.
 *
 * The app supplies the [calls], the microphone switch and, for recording, a ledger. It needs a
 * visible foreground service while audio is in use, which is not this module's to start.
 */
class CallAudioSystem(
    context: Context,
    private val calls: LiveAudioCalls,
    mute: MicrophoneMute,
    private val dispatchers: AppDispatchers,
    private val time: TimeSource,
) {
    private val application = context.applicationContext

    val shizuku: ShizukuAccess = ShizukuAccess(AndroidShizukuApi(application))

    private val provider = ShizukuAudioProvider(application, shizuku, dispatchers.main, dispatchers.io)
    private val results = ProbeResults(
        DiskProbeFile(File(application.filesDir, "call-audio-test.txt")),
        CoroutineScope(dispatchers.io),
    )
    private val setups = CallSetups(
        SystemIdentity(Build.FINGERPRINT, Build.VERSION.SECURITY_PATCH),
        shizuku.server,
    )

    /** What tests on this phone have proven, and the probes for the feature registry. */
    val capabilities: PhoneAudioCapabilities = PhoneAudioCapabilities(results, shizuku.state, setups, calls)

    private val player = SpeechPlayer(provider, calls, mute, AndroidCallAudioFocus(application), setups)

    /** The guided test, run during a real call. */
    val probe: AudioProbe = AudioProbe(provider, calls, player, results, shizuku.state, mute, time, setups)

    /** Both sides of a call, for recording and live transcription. */
    val capture: CallAudioCapture = PrivilegedCallCapture(
        provider,
        calls,
        capabilities.routes,
        listOf(CaptureSide.Caller, CaptureSide.Own),
        time,
        autoFallback = true,
    )

    /** The caller alone, for taking a message. */
    val callerCapture: CallAudioCapture = PrivilegedCallCapture(
        provider,
        calls,
        capabilities.routes,
        listOf(CaptureSide.Caller),
        time,
        autoFallback = true,
    )

    private val lastFailure = MutableStateFlow<AudioFailure?>(null)

    /** Why the last speech did not play, or null. */
    val speechFailure: StateFlow<AudioFailure?> = lastFailure.asStateFlow()

    /** For the notice and the assistant's replies. The microphone is muted while it speaks. */
    val injector: CallAudioInjector =
        PrivilegedCallInjector(player, calls, capabilities.routes, true, lastFailure, autoFallback = true)

    /** For type-to-speak, where whether to mute the microphone is the user's choice. */
    fun typedSpeechInjector(muteMicrophone: Boolean): CallAudioInjector =
        PrivilegedCallInjector(player, calls, capabilities.routes, muteMicrophone, lastFailure, autoFallback = true)

    /** Recordings and messages, encrypted at rest. */
    val files: EncryptedMediaStore = recordingFiles(application)

    /**
     * Records both sides: channel 0 the caller, channel 1 the user. [tap] is given each piece of
     * sound while the grant lasts, so that live transcription shares the one capture.
     */
    fun recorder(ledger: AudioLedger, tap: (CallAudioChunk) -> Unit = {}): CallRecorder = CallRecorder(
        tapped(capture, tap),
        listOf(AudioSide.Them, AudioSide.Me),
        files,
        ledger,
        time,
        dispatchers,
        MediaKind.Recording,
        CAPTURE_RATE,
    )

    /** Records a caller's message. */
    fun messageRecorder(ledger: AudioLedger): CallRecorder = CallRecorder(
        callerCapture,
        listOf(AudioSide.Them),
        files,
        ledger,
        time,
        dispatchers,
        MediaKind.Message,
        CAPTURE_RATE,
    )
}

/** [capture], showing [tap] each piece it gives while the grant lasts. */
internal fun tapped(capture: CallAudioCapture, tap: (CallAudioChunk) -> Unit): CallAudioCapture =
    object : CallAudioCapture {
        override fun capture(call: CallId, grant: RecordingGrant): Flow<CallAudioChunk> =
            capture.capture(call, grant).onEach { if (grant.isActive) tap(it) }
    }

/** [CallAudioFocus] from Android, asked for as speech in a call. */
internal class AndroidCallAudioFocus(context: Context) : CallAudioFocus {
    private val audio = context.getSystemService(AudioManager::class.java)

    override fun request(onLost: () -> Unit): AutoCloseable? {
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setOnAudioFocusChangeListener { change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                    onLost()
                }
            }
            .build()
        if (audio.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return null
        return AutoCloseable { audio.abandonAudioFocusRequest(request) }
    }
}
