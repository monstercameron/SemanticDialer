package dev.smartdialer.feature.records.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaDataSource
import android.media.MediaPlayer
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.feature.records.SealedAudio
import dev.smartdialer.model.FileRef
import java.io.File
import java.io.IOException
import java.time.Duration

private val speech: AudioAttributes = AudioAttributes.Builder()
    .setUsage(AudioAttributes.USAGE_MEDIA)
    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
    .build()

/** The player for pages of [origin]: sample pages only pretend to play. */
internal fun playerFactory(context: Context, origin: DataOrigin, sealed: SealedAudio? = null): PlayerFactory = when (
    origin
) {
    DataOrigin.Sample -> PlayerFactory(::SimulatedPlayer)

    DataOrigin.Real -> {
        val app = context.applicationContext
        PlayerFactory { scope ->
            val files = AppAudioFiles(app.filesDir)
            StoredPlayer(
                scope,
                { audio -> sealed?.find(audio) ?: files.find(audio) },
                AndroidAudioFocus(app),
            ) { MediaPlayerEngine(sealed) }
        }
    }
}

/**
 * Reads a [FileRef] as a path inside the app's own [folder]. Nothing outside it is ever opened.
 * The contracts do not yet say how a file reference is opened, so this is an assumption to
 * replace when the real data layer arrives.
 */
internal class AppAudioFiles(private val folder: File) : AudioFiles {
    override fun find(audio: FileRef): File? = try {
        val root = folder.canonicalFile
        val file = File(root, audio.value).canonicalFile
        file.takeIf { it.isFile && it.path.startsWith(root.path + File.separator) }
    } catch (unreadable: IOException) {
        null
    }
}

/** [AudioEngine] over Android's [MediaPlayer]. */
internal class MediaPlayerEngine(private val sealed: SealedAudio? = null) : AudioEngine {
    private val player = MediaPlayer()
    private var source: MediaDataSource? = null

    override val position: Duration
        get() = Duration.ofMillis(attempt(0) { player.currentPosition }.toLong())

    override fun open(file: File, listener: AudioEngine.Listener) {
        player.setAudioAttributes(speech)
        player.setOnPreparedListener { listener.onReady(Duration.ofMillis(it.duration.toLong())) }
        player.setOnCompletionListener { listener.onFinished() }
        player.setOnErrorListener { _, _, _ ->
            listener.onFailed()
            true
        }
        try {
            val opened = sealed?.open(file)
            if (opened == null) {
                player.setDataSource(file.path)
            } else {
                source = opened
                player.setDataSource(opened)
            }
            player.prepareAsync()
        } catch (unreadable: IOException) {
            listener.onFailed()
        } catch (refused: RuntimeException) {
            listener.onFailed()
        }
    }

    override fun start(speed: Float) {
        // Setting a speed starts the player, so it is only done when playing.
        setSpeed(speed)
        // A speed the phone refuses must not keep the recording from playing.
        attempt(Unit) { player.start() }
    }

    override fun pause() = attempt(Unit) { player.pause() }

    override fun seekTo(position: Duration) =
        attempt(Unit) { player.seekTo(position.toMillis(), MediaPlayer.SEEK_CLOSEST) }

    override fun setSpeed(speed: Float) = attempt(Unit) {
        player.playbackParams = player.playbackParams.setSpeed(speed)
    }

    override fun release() {
        player.release()
        runCatching { source?.close() }
    }

    // MediaPlayer throws when asked something its state does not allow, such as after an error.
    private inline fun <T> attempt(ifRefused: T, action: () -> T): T = try {
        action()
    } catch (refused: IllegalStateException) {
        ifRefused
    } catch (refused: IllegalArgumentException) {
        ifRefused
    }
}

/**
 * Audio focus, given up for good or for a while alike: playing pauses and the user starts it
 * again. Unplugging headphones counts as losing it, so that a recording never plays aloud by
 * surprise.
 */
internal class AndroidAudioFocus(private val context: Context) : AudioFocus {
    private val audio = context.getSystemService(AudioManager::class.java)
    private var lost: () -> Unit = {}
    private var held: AudioFocusRequest? = null

    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = lost()
    }

    override fun request(onLost: () -> Unit): Boolean {
        abandon()
        lost = onLost
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(speech)
            .setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener { change -> if (change < 0) lost() }
            .build()
        if (audio?.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false
        held = request
        context.registerReceiver(
            unplugged,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            Context.RECEIVER_NOT_EXPORTED,
        )
        return true
    }

    override fun abandon() {
        val request = held ?: return
        held = null
        audio?.abandonAudioFocusRequest(request)
        context.unregisterReceiver(unplugged)
    }
}
