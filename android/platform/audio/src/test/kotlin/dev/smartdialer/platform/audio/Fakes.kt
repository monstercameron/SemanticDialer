package dev.smartdialer.platform.audio

import dev.smartdialer.model.CallBearer
import dev.smartdialer.model.CallId
import dev.smartdialer.platform.audio.capability.CallSetup
import dev.smartdialer.platform.audio.capability.CallSetups
import dev.smartdialer.platform.audio.capability.PhoneAudioCapabilities
import dev.smartdialer.platform.audio.capability.SystemIdentity
import dev.smartdialer.platform.audio.privileged.CaptureRoute
import dev.smartdialer.platform.audio.privileged.CaptureSession
import dev.smartdialer.platform.audio.privileged.CaptureSide
import dev.smartdialer.platform.audio.privileged.Measurement
import dev.smartdialer.platform.audio.privileged.PrivilegedAudio
import dev.smartdialer.platform.audio.privileged.PrivilegedAudioProvider
import dev.smartdialer.platform.audio.privileged.ServiceCheck
import dev.smartdialer.platform.audio.privileged.SpeechRoute
import dev.smartdialer.platform.audio.privileged.SpeechSession
import dev.smartdialer.platform.audio.probe.AbilityResult
import dev.smartdialer.platform.audio.probe.AudioAbility
import dev.smartdialer.platform.audio.probe.ProbeFile
import dev.smartdialer.platform.audio.probe.ProbeResults
import dev.smartdialer.platform.audio.shizuku.ShizukuState
import dev.smartdialer.platform.audio.store.AudioKeyWrapper
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.Instant

val CALL = CallId("call-1")

/** A connected call whose configuration is all known. */
fun ordinaryCall(
    id: CallId = CALL,
    output: CallOutput = CallOutput.Earpiece,
    account: String? = "sim-account-1",
    bearer: CallBearer = CallBearer.Lte,
    device: String? = null,
) = AudioCall(id, connected = true, output = output, account = account, bearer = bearer, device = device)

class FakeCalls(vararg initial: AudioCall = arrayOf(ordinaryCall())) : LiveAudioCalls {
    override val calls = MutableStateFlow(initial.toList())

    fun change(change: (AudioCall) -> AudioCall) {
        calls.value = calls.value.map(change)
    }

    fun endAll() {
        calls.value = emptyList()
    }
}

class FakeMute(var state: Boolean = false) : MicrophoneMute {
    override val muted get() = state

    val changes = mutableListOf<Boolean>()

    override fun setMuted(muted: Boolean) {
        state = muted
        changes += muted
    }
}

class FakeFocus(var grant: Boolean = true) : CallAudioFocus {
    var lose: () -> Unit = {}
    var held = 0

    override fun request(onLost: () -> Unit): AutoCloseable? {
        if (!grant) return null
        lose = onLost
        held++
        return AutoCloseable { held-- }
    }
}

internal class FakeProbeFile(var text: String? = null) : ProbeFile {
    var broken = false

    override fun read(): String? = text

    override fun write(text: String) {
        if (broken) throw IOException("No space.")
        this.text = text
    }
}

internal const val BUILD = "maker/phone:17/ABC/1:user/release-keys"
internal const val PATCH = "2026-11-05"
internal const val SERVER = "uid 2000, api 13.5, app 1100"

/** Results that have read their file by the time they are returned. */
internal fun results(file: ProbeFile = FakeProbeFile()) = ProbeResults(file, CoroutineScope(Dispatchers.Unconfined))

internal fun setups(
    build: String = BUILD,
    patch: String = PATCH,
    server: MutableStateFlow<String?> = MutableStateFlow(SERVER),
) = CallSetups(SystemIdentity(build, patch), server)

/** The configuration of [call] on the usual system and Shizuku. */
internal fun setupOf(call: AudioCall = ordinaryCall()): CallSetup = checkNotNull(setups().of(call))

/** Results as a passed test of [call] would leave them. */
internal fun ProbeResults.prove(
    vararg abilities: AudioAbility = AudioAbility.entries.toTypedArray(),
    call: AudioCall = ordinaryCall(),
) = abilities.forEach {
    val route = if (it == AudioAbility.SpeakToCaller) SpeechRoute.Redirect.name else CaptureRoute.Direct.name
    save(AbilityResult(it, setupOf(call), true, route, null, Instant.EPOCH))
}

internal fun capabilities(
    store: ProbeResults,
    shizuku: MutableStateFlow<ShizukuState> = MutableStateFlow(ShizukuState.Ready),
    calls: LiveAudioCalls = FakeCalls(),
    setups: CallSetups = setups(),
) = PhoneAudioCapabilities(store, shizuku, setups, calls)

/** A capture the test feeds. Closing it ends it. */
internal class FakeCaptureSession(val side: CaptureSide, val route: CaptureRoute) : CaptureSession {
    private val sound = Channel<ByteArray>(Channel.UNLIMITED)
    var closed = false
    var ending: AudioFailure? = null

    fun hear(pcm: ByteArray) {
        sound.trySend(pcm)
    }

    /** Ends the stream from the service's side. */
    fun end(failure: AudioFailure? = null) {
        ending = failure
        sound.close()
    }

    override suspend fun read(into: ByteArray): Int {
        val next = sound.receiveCatching().getOrNull() ?: return -1
        require(next.size <= into.size) { "Feed no more than one buffer at a time." }
        next.copyInto(into)
        return next.size
    }

    override suspend fun failure(): AudioFailure? = ending

    override fun close() {
        closed = true
        sound.close()
    }
}

internal class FakeSpeechSession(val route: SpeechRoute, val rate: Int) : SpeechSession {
    val played = ByteArrayOutputStream()
    var closed = false
    var finished = false

    /** What [finish] answers. */
    var ending: AudioFailure? = null

    /** When set, [finish] waits for it. */
    var hold: CompletableDeferred<Unit>? = null

    override suspend fun write(pcm: ByteArray) {
        check(!closed) { "Written after closing." }
        played.write(pcm)
    }

    override suspend fun finish(): AudioFailure? {
        hold?.await()
        finished = true
        return ending
    }

    override fun close() {
        closed = true
    }
}

/** The user service as the test wants it to behave. */
internal class FakeAudio :
    PrivilegedAudio,
    PrivilegedAudioProvider {
    var connections = 0
    var unavailable: AudioFailure? = null
    val captures = mutableListOf<FakeCaptureSession>()
    val speeches = mutableListOf<FakeSpeechSession>()
    val measured = mutableListOf<Pair<CaptureSide, CaptureRoute>>()
    var captureRefusal: (CaptureSide) -> AudioFailure? = { null }
    var speechRefusal: (SpeechRoute) -> AudioFailure? = { null }
    var prepareSpeech: (FakeSpeechSession) -> Unit = {}
    var measurement: (CaptureSide, CaptureRoute) -> Measurement = { _, _ -> Measurement(null, -20.0) }

    override suspend fun connect(): PrivilegedAudio {
        unavailable?.let { throw CallAudioException(it) }
        connections++
        return this
    }

    override suspend fun check(): ServiceCheck = ServiceCheck(
        shell = true,
        permissions = mapOf("android.permission.CALL_AUDIO_INTERCEPTION" to true),
        interceptable = true,
        telephonyInput = true,
        telephonyOutput = true,
    )

    override suspend fun openCapture(side: CaptureSide, route: CaptureRoute, sampleRate: Int): CaptureSession {
        captureRefusal(side)?.let { throw CallAudioException(it) }
        return FakeCaptureSession(side, route).also { captures += it }
    }

    override suspend fun openSpeech(route: SpeechRoute, sampleRate: Int, channels: Int): SpeechSession {
        speechRefusal(route)?.let { throw CallAudioException(it) }
        return FakeSpeechSession(route, sampleRate).also {
            prepareSpeech(it)
            speeches += it
        }
    }

    override suspend fun measure(side: CaptureSide, route: CaptureRoute, millis: Int): Measurement {
        measured += side to route
        delay(millis.toLong())
        return measurement(side, route)
    }
}

/** Seals nothing, but notices a changed value, like the keystore does. */
class FakeKeyWrapper : AudioKeyWrapper {
    override fun wrap(key: ByteArray): ByteArray = key.map { (it.toInt() xor 0x5A).toByte() }.toByteArray() + 1

    override fun unwrap(wrapped: ByteArray): ByteArray {
        require(wrapped.last() == 1.toByte())
        return wrapped.dropLast(1).map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
    }
}
