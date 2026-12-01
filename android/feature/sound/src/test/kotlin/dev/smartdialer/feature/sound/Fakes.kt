package dev.smartdialer.feature.sound

import dev.smartdialer.feature.sound.device.BackupRingtone
import dev.smartdialer.feature.sound.device.BuiltInAudio
import dev.smartdialer.feature.sound.device.ContactRingtones
import dev.smartdialer.feature.sound.device.DeviceTone
import dev.smartdialer.feature.sound.device.DeviceTones
import dev.smartdialer.feature.sound.device.LoudnessReader
import dev.smartdialer.feature.sound.device.PhoneAudio
import dev.smartdialer.feature.sound.device.PhoneSoundState
import dev.smartdialer.feature.sound.device.PlaybackDevices
import dev.smartdialer.feature.sound.device.SoundDevices
import dev.smartdialer.feature.sound.device.SystemRing
import dev.smartdialer.feature.sound.device.ToneOrigin
import dev.smartdialer.feature.sound.device.TonePlayer
import dev.smartdialer.feature.sound.device.VibrationDevice
import dev.smartdialer.feature.sound.pattern.Waveform
import dev.smartdialer.feature.sound.pattern.builtInSoundCatalog
import dev.smartdialer.model.CallId
import dev.smartdialer.model.Contact
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonNumber
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.ToneId
import dev.smartdialer.testing.data.FakeRepositories
import dev.smartdialer.testing.data.FakeSoundRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description

internal const val DEFAULT_TONE = "content://default"

internal val phoneTone = DeviceTone("content://phone/1", "Orion", ToneOrigin.Phone)
internal val pickedTone = DeviceTone("content://files/song", "My song", ToneOrigin.File)

internal class FakeTonePlayer : TonePlayer {
    /** Addresses that cannot start. */
    val broken = mutableSetOf<String>()

    /** Addresses that start but are never heard. */
    val stalls = mutableSetOf<String>()
    override val isPlaying: Boolean get() = playing?.let { it !in stalls } == true
    var startMillis = 0L
        private set
    var asAlarm = false
        private set
    val started = mutableListOf<String>()
    var playing: String? = null
        private set
    var looping = false
        private set
    var volume = 0f
        private set
    private var onEnd: ((Boolean) -> Unit)? = null

    override fun play(
        uri: String,
        looping: Boolean,
        volume: Float,
        startMillis: Long,
        asAlarm: Boolean,
        onEnd: (failed: Boolean) -> Unit,
    ): Boolean {
        stop()
        if (uri in broken) return false
        this.startMillis = startMillis
        this.asAlarm = asAlarm
        started += uri
        playing = uri
        this.looping = looping
        this.volume = volume
        this.onEnd = onEnd
        return true
    }

    override fun setVolume(volume: Float) {
        this.volume = volume
    }

    override fun stop() {
        playing = null
        onEnd = null
    }

    /** What plays finishes, or fails. */
    fun end(failed: Boolean = false) {
        val callback = onEnd
        stop()
        callback?.invoke(failed)
    }
}

internal class FakeVibration(override var present: Boolean = true, override var strengthControl: Boolean = true) :
    VibrationDevice {
    var current: Waveform? = null
        private set
    var repeating = false
        private set
    var starts = 0
        private set
    var asAlarm = false
        private set

    override fun vibrate(waveform: Waveform, repeat: Boolean, asAlarm: Boolean) {
        current = waveform
        this.asAlarm = asAlarm
        repeating = repeat
        starts++
    }

    override fun cancel() {
        current = null
    }
}

internal class FakePhoneSound(var audio: PhoneAudio = PhoneAudio()) : PhoneSoundState {
    /** Null never answers. */
    var allows: Boolean? = false
    var asked: PhoneNumber? = null

    /** Whether the settings cannot be read. */
    var fails = false

    /** What an alarm is held to; null cannot be read. */
    var alarmShare: Float? = 1f

    override fun now(): PhoneAudio {
        check(!fails) { "No audio service" }
        return audio
    }

    override fun alarmShareOfRing(): Float = checkNotNull(alarmShare) { "No volumes" }

    override suspend fun doNotDisturbAllows(number: PhoneNumber?): Boolean {
        asked = number
        return allows ?: awaitCancellation()
    }
}

internal class FakeContactRingtones : ContactRingtones {
    val tones = mutableMapOf<PhoneNumber, String>()

    /** Whether a lookup fails, or never answers. */
    var fails = false
    var hangs = false

    override suspend fun of(number: PhoneNumber): String? {
        if (fails) error("No contacts")
        if (hangs) awaitCancellation()
        return tones[number]
    }
}

internal class FakeBackupRingtone : BackupRingtone {
    var available = true

    /** Whether it starts but is never heard. */
    var mute = false
    var ringing = false
        private set
    var asAlarm = false
        private set
    var volume = 0f
        private set
    override val isPlaying: Boolean get() = ringing && !mute

    override fun start(asAlarm: Boolean, volume: Float): Boolean {
        ringing = available
        this.asAlarm = asAlarm
        this.volume = volume
        return available
    }

    override fun cancel() {
        ringing = false
    }
}

internal class FakeSystemRing : SystemRing {
    data class Asked(val number: PhoneNumber?, val sound: Boolean, val vibrate: Boolean)

    var available = true

    /** Whether Android takes what it is asked to ring with; false drops it silently. */
    var takes = true

    /** The call Android was asked to ring for. */
    var call: CallId? = null
        private set

    /** What Android is ringing for now. */
    var ringing: Asked? = null
        private set

    override val isUp: Boolean get() = ringing != null && takes

    override fun start(call: CallId, number: PhoneNumber?, sound: Boolean, vibrate: Boolean): Boolean {
        ringing = Asked(number, sound, vibrate).takeIf { available }
        this.call = call.takeIf { available }
        return available
    }

    override fun cancel() {
        ringing = null
        call = null
    }
}

internal class FakeDeviceTones : DeviceTones {
    val phone = mutableListOf(phoneTone)
    val files = mutableListOf<DeviceTone>()

    /** What keeping a picked file gives, by address. */
    val readable = mutableMapOf(pickedTone.uri to pickedTone)

    override suspend fun phoneTones() = phone.toList()

    override suspend fun pickedFiles() = files.toList()

    override suspend fun keep(uri: String): DeviceTone? = readable[uri]?.also { files += it }

    /** Whether a file stays when asked to be removed. */
    var stuck = false

    override suspend fun remove(uri: String): Boolean {
        if (!stuck) files.removeAll { it.uri == uri }
        return !stuck
    }
}

internal fun builtInUri(id: String) = "file:/tones/$id.wav"

internal class FakeBuiltInAudio : BuiltInAudio {
    /** Whether no sound can be made. */
    var fails = false

    override suspend fun uri(id: ToneId): String? =
        builtInUri(id.value).takeIf { !fails && builtInSoundCatalog.tones.any { it.id == id } }
}

internal class FakeLoudness : LoudnessReader {
    /** What reading gives, spread over the steps asked for; null cannot be read. */
    var values: List<Double>? = listOf(1.0, 0.5, 0.3, 0.0)

    /** Each sound read, as its address and where reading started. */
    val read = mutableListOf<Pair<String, Long>>()

    /** When set, reading waits for it. */
    var gate: CompletableDeferred<Unit>? = null

    override suspend fun loudness(uri: String, startMillis: Long, stepMillis: Int, steps: Int): List<Double>? {
        read += uri to startMillis
        gate?.await()
        val known = values ?: return null
        return List(steps) { known[it % known.size] }
    }
}

/** Fake devices that tests can look into. */
internal class Rig {
    val player = FakeTonePlayer()
    val vibrator = FakeVibration()
    val phone = FakePhoneSound()
    val tones = FakeDeviceTones()
    val contactTones = FakeContactRingtones()
    val backup = FakeBackupRingtone()
    val builtIn = FakeBuiltInAudio()
    val systemRing = FakeSystemRing()
    val playback = PlaybackDevices(player, vibrator, phone, DEFAULT_TONE, builtIn, systemRing)
    val loudness = FakeLoudness()
    val devices = SoundDevices(tones, playback, loudness)
}

internal val maya = PersonId("maya")
internal val mayaNumber = PhoneNumber("+15550100100")

/** Repositories holding the built-in sounds and two contacts. */
internal suspend fun repositories(): FakeRepositories {
    val data = FakeRepositories()
    data.contacts.put(Contact(maya, "Maya Chen", listOf(PersonNumber(mayaNumber))))
    data.contacts.put(Contact(PersonId("sam"), "Sam Roy"))
    builtInSoundCatalog.patterns
        .filter { pattern -> FakeSoundRepository.builtInSounds.patterns.none { it.id == pattern.id } }
        .forEach { data.sounds.save(it.copy(builtIn = false, name = "Mine ${it.name}")) }
    return data
}

/** Runs view model scopes on a test dispatcher. */
@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(val dispatcher: TestDispatcher = UnconfinedTestDispatcher()) : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)

    override fun finished(description: Description) = Dispatchers.resetMain()
}

/** Keeps [flow] collected for the rest of the test, as a screen does. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun <T> TestScope.watch(flow: Flow<T>) {
    backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { flow.collect {} }
}
