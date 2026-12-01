package dev.smartdialer.feature.sound

import android.app.NotificationManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.data.SoundRepository
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.feature.sound.device.AndroidBackupRingtone
import dev.smartdialer.feature.sound.device.AndroidContactRingtones
import dev.smartdialer.feature.sound.device.AndroidDeviceTones
import dev.smartdialer.feature.sound.device.AndroidLoudness
import dev.smartdialer.feature.sound.device.AndroidTonePlayer
import dev.smartdialer.feature.sound.device.BackupRingtone
import dev.smartdialer.feature.sound.device.PlaybackDevices
import dev.smartdialer.feature.sound.device.SoundDevices
import dev.smartdialer.feature.sound.device.TonePlayer
import dev.smartdialer.feature.sound.device.VibrationDevice
import dev.smartdialer.feature.sound.device.androidPlayback
import dev.smartdialer.feature.sound.model.RingtonesViewModel
import dev.smartdialer.feature.sound.model.deviceUri
import dev.smartdialer.feature.sound.pattern.Waveform
import dev.smartdialer.feature.sound.pattern.stepsFollowing
import dev.smartdialer.feature.sound.ring.AppRinger
import dev.smartdialer.feature.sound.ring.RingingCall
import dev.smartdialer.feature.sound.tones.SAMPLE_RATE
import dev.smartdialer.feature.sound.tones.wavOf
import dev.smartdialer.model.CallId
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonSound
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RingMode
import dev.smartdialer.model.SoundCatalog
import dev.smartdialer.model.Tone
import dev.smartdialer.model.ToneId
import dev.smartdialer.testing.data.FakeRepositories
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Duration
import kotlin.math.PI
import kotlin.math.sin

private const val WAIT_MILLIS = 10_000L

/** Long enough for a ringer that was going to make a sound to have started one. */
private const val SETTLE_MILLIS = 3_000L

private const val OFFSET_MILLIS = 3_000

/** How far from the asked place a player may land. */
private const val SLACK_MILLIS = 150

private const val LOUD = 20_000

/** Seconds of a 440 Hz tone, one amplitude for each second. */
private fun document(vararg seconds: Int): ByteArray = wavOf(
    ShortArray(seconds.size * SAMPLE_RATE) { i ->
        (seconds[i / SAMPLE_RATE] * sin(2 * PI * 440 * i / SAMPLE_RATE)).toInt().toShort()
    },
)

/** The phone's real player, noting what it was asked to play. */
private class NotingPlayer(private val real: AndroidTonePlayer) : TonePlayer {
    data class Start(val uri: String, val startMillis: Long, val asAlarm: Boolean)

    val starts = mutableListOf<Start>()
    val position: Int? get() = real.position

    override val isPlaying: Boolean get() = real.isPlaying

    override fun play(
        uri: String,
        looping: Boolean,
        volume: Float,
        startMillis: Long,
        asAlarm: Boolean,
        onEnd: (failed: Boolean) -> Unit,
    ): Boolean {
        starts += Start(uri, startMillis, asAlarm)
        return real.play(uri, looping, volume, startMillis, asAlarm, onEnd)
    }

    override fun setVolume(volume: Float) = real.setVolume(volume)

    override fun stop() = real.stop()
}

/** The phone's real system ringtone, counting how often it was needed. */
private class NotingBackup(private val real: BackupRingtone) : BackupRingtone by real {
    var starts = 0
        private set

    override fun start(asAlarm: Boolean, volume: Float): Boolean {
        starts++
        return real.start(asAlarm, volume)
    }
}

/** The phone's real vibrator, counting how often it was started. */
private class NotingVibrator(private val real: VibrationDevice) : VibrationDevice by real {
    var starts = 0
        private set

    override fun vibrate(waveform: Waveform, repeat: Boolean, asAlarm: Boolean) {
        starts++
        real.vibrate(waveform, repeat, asAlarm)
    }
}

/**
 * An audio document handed over by another app is imported as the ringtone page does it, and rung
 * with the ringer of the call service on the phone's real player, sound settings and Do Not Disturb.
 * It changes the ringer switch, ring volume and Do Not Disturb, and puts them back.
 */
@RunWith(AndroidJUnit4::class)
class PickedRingtoneRingingTest {
    /** A screen in front, so that Android lets the sound be heard. */
    @get:Rule
    val screen = ActivityScenarioRule(ComponentActivity::class.java)

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val audio = context.getSystemService(AudioManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val dispatchers = AppDispatchers(Dispatchers.Main.immediate, Dispatchers.IO, Dispatchers.Default)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val real = androidPlayback(context, dispatchers)
    private val player = NotingPlayer(AndroidTonePlayer(context))
    private val vibrator = NotingVibrator(real.vibrator)
    private val backup = NotingBackup(AndroidBackupRingtone(context))
    private val playback = PlaybackDevices(player, vibrator, real.phone, real.defaultTone, real.builtIn)
    private val tones = AndroidDeviceTones(context, dispatchers)
    private val loudness = AndroidLoudness(context, dispatchers)
    private val data = FakeRepositories()
    private val person = PersonId("maya")
    private val call = RingingCall(
        CallId("picked"),
        number = PhoneNumber("+15550100100"),
        person = person,
        emergencyCallback = false,
    )
    private val imported = mutableListOf<String>()
    private val ringers = mutableListOf<AppRinger>()

    private var filter = NotificationManager.INTERRUPTION_FILTER_ALL
    private var switch = AudioManager.RINGER_MODE_NORMAL
    private var volume = 0
    private var notificationVolume = 0

    @Before
    fun aPhoneThatRings() {
        filter = notifications.currentInterruptionFilter
        switch = audio.ringerMode
        volume = audio.getStreamVolume(AudioManager.STREAM_RING)
        notificationVolume = audio.getStreamVolume(AudioManager.STREAM_NOTIFICATION)
        shell("cmd notification allow_dnd ${context.packageName}")
        doNotDisturb("off", NotificationManager.INTERRUPTION_FILTER_ALL)
        audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
        audio.setStreamVolume(AudioManager.STREAM_RING, audio.getStreamMaxVolume(AudioManager.STREAM_RING) / 2, 0)
    }

    @After
    fun putEverythingBack() {
        instrumentation.runOnMainSync { ringers.forEach { it.stop() } }
        scope.cancel()
        runBlocking { imported.forEach { tones.remove(it) } }
        audio.ringerMode = switch
        // A phone that was silent or on vibrate has no ring volume to put back.
        if (switch == AudioManager.RINGER_MODE_NORMAL) {
            audio.setStreamVolume(AudioManager.STREAM_RING, volume, 0)
            audio.setStreamVolume(AudioManager.STREAM_NOTIFICATION, notificationVolume, 0)
        }
        when (filter) {
            NotificationManager.INTERRUPTION_FILTER_PRIORITY -> shell("cmd notification set_dnd priority")
            NotificationManager.INTERRUPTION_FILTER_ALARMS -> shell("cmd notification set_dnd alarms")
            NotificationManager.INTERRUPTION_FILTER_NONE -> shell("cmd notification set_dnd none")
            else -> shell("cmd notification set_dnd off")
        }
        shell("cmd notification disallow_dnd ${context.packageName}")
    }

    @Test
    fun theImportedDocumentRingsAndIsReleasedOnAnswer() {
        val copy = import("plain.wav", document(LOUD, LOUD, LOUD))
        val ringer = ringer(data.repositories)

        onMain { ringer.ring(call) }

        await("the imported sound to be heard") { player.position != null }
        assertEquals(listOf(NotingPlayer.Start(copy, 0, false)), player.starts)
        await("a ringtone to be playing") { playing(AudioAttributes.USAGE_NOTIFICATION_RINGTONE) }

        answer(ringer)
    }

    @Test
    fun aToneIsPlayedFromItsStartTimeEachTimeRound() {
        val copy = import("offset.wav", document(LOUD, LOUD, LOUD, LOUD, LOUD))
        val tone = Tone(ToneId("offset"), "Offset", FileRef("offset"), Duration.ofMillis(OFFSET_MILLIS.toLong()))
        runBlocking { data.personPrefs.update(person) { it.copy(sound = it.sound.copy(tone = tone.id)) } }
        val ringer = ringer(withTone(tone), toneFile = { copy })

        onMain { ringer.ring(call) }

        await("the sound to be heard") { player.position != null }
        assertEquals(listOf(NotingPlayer.Start(copy, OFFSET_MILLIS.toLong(), false)), player.starts)
        // Two seconds are left after the start, so this watches it come round at least once.
        val seen = mutableListOf<Int>()
        val until = SystemClock.elapsedRealtime() + 4_500
        while (SystemClock.elapsedRealtime() < until) {
            onMain { player.position?.let(seen::add) }
            SystemClock.sleep(50)
        }
        assertTrue("Played before its start: $seen", seen.all { it >= OFFSET_MILLIS - SLACK_MILLIS })
        assertTrue("Never came round: $seen", seen.zipWithNext().any { (earlier, later) -> later < earlier })

        answer(ringer)
    }

    @Test
    fun doNotDisturbKeepsTheImportedSoundQuiet() {
        val copy = import("quiet.wav", document(LOUD, LOUD))
        runBlocking { data.personPrefs.update(person) { it.copy(sound = it.sound.copy(ringThroughSilent = true)) } }
        val ringer = ringer(data.repositories)
        doNotDisturb("none", NotificationManager.INTERRUPTION_FILTER_NONE)

        onMain { ringer.ring(call) }
        SystemClock.sleep(SETTLE_MILLIS)

        onMain {
            assertEquals(emptyList<NotingPlayer.Start>(), player.starts)
            assertNull(player.position)
            ringer.stop(call.id)
        }

        // The same call does ring once Do Not Disturb is off.
        doNotDisturb("off", NotificationManager.INTERRUPTION_FILTER_ALL)
        onMain { ringer.ring(call) }
        await("the sound to be heard") { player.position != null }
        assertEquals(copy, player.starts.single().uri)
        answer(ringer)
    }

    @Test
    fun onVibrateOnlySomeoneOptedInIsHeard() {
        val copy = import("through.wav", document(LOUD, LOUD, LOUD))
        val ringer = ringer(data.repositories)
        audio.ringerMode = AudioManager.RINGER_MODE_VIBRATE

        onMain { ringer.ring(call) }
        SystemClock.sleep(SETTLE_MILLIS)
        onMain {
            assertEquals(emptyList<NotingPlayer.Start>(), player.starts)
            ringer.stop(call.id)
        }

        runBlocking { data.personPrefs.update(person) { it.copy(sound = it.sound.copy(ringThroughSilent = true)) } }
        onMain { ringer.ring(call) }

        await("the sound to be heard") { player.position != null }
        assertEquals(listOf(NotingPlayer.Start(copy, 0, true)), player.starts)
        await("an alarm sound to be playing") { playing(AudioAttributes.USAGE_ALARM) }
        answer(ringer)
    }

    @Test
    fun everyCallInARowIsHeardAndARingOnlyPersonFeelsNothing() {
        val copy = import("series.wav", document(LOUD, LOUD, LOUD, LOUD))
        runBlocking { data.personPrefs.update(person) { it.copy(sound = it.sound.copy(mode = RingMode.Ring)) } }
        val ringer = ringer(data.repositories)

        repeat(4) {
            onMain { ringer.ring(call) }
            await("call ${it + 1} to be heard") { player.position != null }
            // Past the point where the ringer would have given up on the sound.
            SystemClock.sleep(SETTLE_MILLIS)
            onMain { assertNotNull(player.position) }
            answer(ringer)
        }

        assertEquals(List(4) { copy }, player.starts.map { it.uri })
        assertEquals(0, backup.starts)
        assertEquals(0, vibrator.starts)
    }

    @Test
    fun theRingVolumeDecidesNotTheNotificationVolume() {
        import("volume.wav", document(LOUD, LOUD, LOUD, LOUD))
        audio.setStreamVolume(AudioManager.STREAM_NOTIFICATION, 0, 0)
        // Phones that tie the two volumes together have nothing to tell apart.
        assumeTrue(audio.getStreamVolume(AudioManager.STREAM_RING) > 0)
        val ringer = ringer(data.repositories)

        onMain { ringer.ring(call) }

        await("the sound to be heard") { player.position != null }
        await("a ringtone to be playing") { playing(AudioAttributes.USAGE_NOTIFICATION_RINGTONE) }
        answer(ringer)
    }

    @Test
    fun losingAudioFocusDoesNotStopTheRinging() {
        import("focus.wav", document(LOUD, LOUD, LOUD, LOUD, LOUD, LOUD))
        val ringer = ringer(data.repositories)
        onMain { ringer.ring(call) }
        await("the sound to be heard") { player.position != null }
        val other = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).build()

        try {
            assertEquals(AudioManager.AUDIOFOCUS_REQUEST_GRANTED, audio.requestAudioFocus(other))
            SystemClock.sleep(SETTLE_MILLIS)

            onMain { assertNotNull(player.position) }
            assertEquals(0, backup.starts)
        } finally {
            audio.abandonAudioFocusRequest(other)
        }
        answer(ringer)
    }

    @Test
    fun underPriorityDoNotDisturbACallerAndroidLetsThroughIsHeard() {
        val copy = import("priority.wav", document(LOUD, LOUD, LOUD, LOUD))
        val ringer = ringer(data.repositories)
        // The starting policy of Do Not Disturb lets some callers through and allows alarms.
        doNotDisturb("priority", NotificationManager.INTERRUPTION_FILTER_PRIORITY)

        onMain { ringer.ring(call.copy(suppressedByDoNotDisturb = true)) }
        SystemClock.sleep(SETTLE_MILLIS)
        onMain {
            assertEquals(emptyList<NotingPlayer.Start>(), player.starts)
            assertEquals(0, vibrator.starts)
            ringer.stop(call.id)
        }

        // What Telecom says of a repeat or starred caller.
        onMain { ringer.ring(call.copy(suppressedByDoNotDisturb = false)) }

        await("the sound to be heard") { player.position != null }
        assertEquals(copy, player.starts.single().uri)
        // A ringtone would be muted, so it is played as an alarm.
        assertTrue(player.starts.single().asAlarm)
        assertEquals(1, vibrator.starts)
        answer(ringer)
    }

    @Test
    fun aMissingFileRingsWithTheSystemRingtone() {
        val copy = import("missing.wav", document(LOUD))
        assertTrue(File(requireNotNull(Uri.parse(copy).path)).delete())
        val ringer = ringer(data.repositories)

        onMain { ringer.ring(call) }

        awaitSystemRingtone(copy)
        assertNull(runBlocking { loudness.loudness(copy, 0, 125, 8) })
        answer(ringer)
    }

    @Test
    fun aFileTheDecoderRefusesRingsWithTheSystemRingtone() {
        val copy = import("broken.wav", ByteArray(4_096) { (it % 7).toByte() })
        val ringer = ringer(data.repositories)

        onMain { ringer.ring(call) }

        awaitSystemRingtone(copy)
        assertNull(runBlocking { loudness.loudness(copy, 0, 125, 8) })
        answer(ringer)
    }

    /** The chosen [copy] was tried once, and the system's ringtone took its place. */
    private fun awaitSystemRingtone(copy: String) {
        await("the system ringtone to take over") { backup.starts == 1 }
        await("the system ringtone to be playing") { backup.isPlaying }
        assertEquals(listOf(copy), player.starts.map { it.uri })
        assertNull(player.position)
    }

    @Test
    fun theImportedDocumentsLoudnessCanBeFollowed() {
        val copy = import("shape.wav", document(LOUD, 0, LOUD / 3))

        val whole = runBlocking { loudness.loudness(copy, 0, 125, 24) }
        val later = runBlocking { loudness.loudness(copy, 2_000, 125, 8) }

        assertNotNull(whole)
        assertEquals(List(8) { 3 } + List(8) { 0 } + List(8) { 1 }, stepsFollowing(checkNotNull(whole)))
        // From a later start the quieter part is the loudest there is.
        assertEquals(List(8) { 3 }, stepsFollowing(checkNotNull(later)))
    }

    /** Imports a document as the ringtone page does, and returns the address of the app's copy. */
    private fun import(name: String, bytes: ByteArray): String {
        val document = TestAudioProvider.publish(context.cacheDir, name, bytes)
        onMain {
            RingtonesViewModel(
                person,
                data.contacts,
                data.personPrefs,
                data.sounds,
                data.repositories.settings.ring,
                SoundDevices(tones, playback, loudness),
            ).addFile(document.toString())
        }
        var chosen: ToneId? = null
        await("$name to be chosen") {
            chosen = runBlocking { data.personPrefs.prefs(person).first().sound.tone }
            chosen != null
        }
        val copy = checkNotNull(chosen?.deviceUri())
        imported += copy
        assertTrue("Not the app's own copy: $copy", copy.startsWith("file:"))
        return copy
    }

    private fun ringer(repositories: Repositories, toneFile: suspend (FileRef) -> String? = { null }) = AppRinger(
        repositories,
        playback,
        AndroidContactRingtones(context),
        backup,
        scope,
        dispatchers,
        toneFile,
    ).also { ringers += it }

    private fun withTone(tone: Tone): Repositories = with(data.repositories) {
        val before = sounds
        val more = object : SoundRepository by before {
            override fun catalog(): Flow<SoundCatalog> = before.catalog().map { it.copy(tones = it.tones + tone) }
        }
        Repositories(
            DataOrigin.Real, contacts, callLog, notes, transcripts, recordings,
            messages, personPrefs, rules, places, portraits, more, settings,
        )
    }

    /** The call is answered: the player is given up, and nothing starts again. */
    private fun answer(ringer: AppRinger) {
        var starts = 0
        onMain {
            ringer.stop(call.id)
            starts = player.starts.size
            assertNull(player.position)
        }
        await("nothing to be playing") {
            !playing(AudioAttributes.USAGE_NOTIFICATION_RINGTONE) && !playing(AudioAttributes.USAGE_ALARM)
        }
        SystemClock.sleep(500)
        onMain {
            assertNull(player.position)
            assertFalse(backup.isPlaying)
            assertEquals(starts, player.starts.size)
        }
    }

    private fun playing(usage: Int) = audio.activePlaybackConfigurations.any { it.audioAttributes.usage == usage }

    private fun doNotDisturb(setting: String, expected: Int) {
        shell("cmd notification set_dnd $setting")
        await("Do Not Disturb to be $setting") { notifications.currentInterruptionFilter == expected }
    }

    private fun shell(command: String) {
        val output = instrumentation.uiAutomation.executeShellCommand(command)
        ParcelFileDescriptor.AutoCloseInputStream(output).use { it.readBytes() }
    }

    private fun onMain(action: () -> Unit) = instrumentation.runOnMainSync(action)

    /** Waits for [condition], which is looked at on the main thread. */
    private fun await(what: String, condition: () -> Boolean) {
        val until = SystemClock.elapsedRealtime() + WAIT_MILLIS
        var met = false
        while (!met) {
            onMain { met = condition() }
            if (!met) {
                assertTrue("Timed out waiting for $what", SystemClock.elapsedRealtime() < until)
                SystemClock.sleep(50)
            }
        }
    }
}
