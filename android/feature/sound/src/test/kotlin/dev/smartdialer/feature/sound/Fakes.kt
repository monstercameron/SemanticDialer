package dev.smartdialer.feature.sound

import dev.smartdialer.feature.sound.device.DeviceTone
import dev.smartdialer.feature.sound.device.DeviceTones
import dev.smartdialer.feature.sound.device.PhoneAudio
import dev.smartdialer.feature.sound.device.PhoneSoundState
import dev.smartdialer.feature.sound.device.PlaybackDevices
import dev.smartdialer.feature.sound.device.SoundDevices
import dev.smartdialer.feature.sound.device.ToneOrigin
import dev.smartdialer.feature.sound.device.TonePlayer
import dev.smartdialer.feature.sound.device.VibrationDevice
import dev.smartdialer.feature.sound.pattern.Waveform
import dev.smartdialer.feature.sound.pattern.builtInSoundCatalog
import dev.smartdialer.model.Contact
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonNumber
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.testing.data.FakeRepositories
import dev.smartdialer.testing.data.FakeSoundRepository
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
    val started = mutableListOf<String>()
    var playing: String? = null
        private set
    var looping = false
        private set
    var volume = 0f
        private set
    private var onEnd: ((Boolean) -> Unit)? = null

    override fun play(uri: String, looping: Boolean, volume: Float, onEnd: (failed: Boolean) -> Unit): Boolean {
        stop()
        if (uri in broken) return false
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

    override fun vibrate(waveform: Waveform, repeat: Boolean) {
        current = waveform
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

    override fun now() = audio

    override suspend fun doNotDisturbAllows(number: PhoneNumber?): Boolean {
        asked = number
        return allows ?: awaitCancellation()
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
}

/** Fake devices that tests can look into. */
internal class Rig {
    val player = FakeTonePlayer()
    val vibrator = FakeVibration()
    val phone = FakePhoneSound()
    val tones = FakeDeviceTones()
    val playback = PlaybackDevices(player, vibrator, phone, DEFAULT_TONE)
    val devices = SoundDevices(tones, playback)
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
