package dev.smartdialer.feature.records.player

import dev.smartdialer.model.FileRef
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.time.Duration

/** Finds the stored file a [FileRef] names, or null when there is none. */
internal fun interface AudioFiles {
    fun find(audio: FileRef): File?
}

/** What decodes and plays one file. [StoredPlayer] decides what it does and when. */
internal interface AudioEngine {
    /** Where playing has got to. Only after [Listener.onReady]. */
    val position: Duration

    /** Reads [file] without blocking, and then tells [listener]. */
    fun open(file: File, listener: Listener)

    /** Starts or carries on at [speed]. Only after [Listener.onReady]. */
    fun start(speed: Float)

    fun pause()

    fun seekTo(position: Duration)

    /** Changes the speed of what is playing. Only while started. */
    fun setSpeed(speed: Float)

    /** Gives everything back. The engine is not used again. */
    fun release()

    interface Listener {
        fun onReady(duration: Duration)

        fun onFinished()

        fun onFailed()
    }
}

/** The right to be the one making sound. */
internal interface AudioFocus {
    /**
     * Asks for the sound. False when refused. [onLost] is called when it is taken away, or when
     * playing should stop because the headphones came out.
     */
    fun request(onLost: () -> Unit): Boolean

    fun abandon()
}

/** Plays stored audio files. */
internal class StoredPlayer(
    private val scope: CoroutineScope,
    private val files: AudioFiles,
    private val focus: AudioFocus,
    private val engines: () -> AudioEngine,
) : Player {
    private val current = MutableStateFlow(PlayerState())
    override val state: StateFlow<PlayerState> = current.asStateFlow()

    private var audio: FileRef? = null
    private var engine: AudioEngine? = null
    private var ready = false
    private var ticker: Job? = null

    override fun load(audio: FileRef?, duration: Duration) {
        if (audio == this.audio && current.value.duration > Duration.ZERO) return
        release()
        this.audio = audio
        current.update { PlayerState(duration = duration, speed = it.speed) }
    }

    // While the file is being read, playing means "play as soon as it can".
    override fun play() {
        val now = current.value
        if (now.playing) return
        val file = audio?.let(files::find) ?: return fail()
        if (!focus.request(::pause)) {
            current.update { it.copy(problem = PlaybackProblem.Busy) }
            return
        }
        val from = if (now.duration > Duration.ZERO && now.position >= now.duration) Duration.ZERO else now.position
        current.value = now.copy(playing = true, position = from, problem = null)
        val open = engine
        when {
            open == null -> openFile(file)
            ready -> start(open)
        }
    }

    private fun openFile(file: File) {
        val opened = engines()
        engine = opened
        ready = false
        opened.open(
            file,
            object : AudioEngine.Listener {
                override fun onReady(duration: Duration) {
                    if (engine !== opened) return
                    ready = true
                    if (duration > Duration.ZERO) current.update { it.copy(duration = duration) }
                    if (current.value.playing) start(opened) else opened.seekTo(current.value.position)
                }

                override fun onFinished() {
                    if (engine !== opened) return
                    current.update { it.copy(position = it.duration) }
                    pause()
                }

                override fun onFailed() {
                    if (engine === opened) fail()
                }
            },
        )
    }

    private fun start(engine: AudioEngine) {
        engine.seekTo(current.value.position)
        engine.start(current.value.speed)
        ticker?.cancel()
        ticker = scope.launch {
            while (isActive) {
                delay(TICK_MILLIS)
                current.update { it.copy(position = engine.position.within(it.duration)) }
            }
        }
    }

    override fun pause() {
        ticker?.cancel()
        ticker = null
        if (!current.value.playing) return
        val playing = engine?.takeIf { ready }
        playing?.pause()
        // At the end the engine may report a little less than the length.
        if (playing != null && current.value.position < current.value.duration) {
            current.update { it.copy(position = playing.position.within(it.duration)) }
        }
        current.update { it.copy(playing = false) }
        focus.abandon()
    }

    override fun seekTo(position: Duration) {
        current.update { it.copy(position = position.within(it.duration)) }
        engine?.takeIf { ready }?.seekTo(current.value.position)
        val now = current.value
        if (now.duration > Duration.ZERO && now.position >= now.duration) pause()
    }

    override fun setSpeed(speed: Float) {
        current.update { it.copy(speed = speed) }
        if (current.value.playing) engine?.takeIf { ready }?.setSpeed(speed)
    }

    override fun release() {
        pause()
        engine?.release()
        engine = null
        ready = false
    }

    private fun fail() {
        ticker?.cancel()
        ticker = null
        engine?.release()
        engine = null
        ready = false
        focus.abandon()
        current.update { it.copy(playing = false, problem = PlaybackProblem.Unreadable) }
    }
}
