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
import java.time.Duration

/** The player of sample pages: the position moves as playing would, and no sound is made. */
internal class SimulatedPlayer(private val scope: CoroutineScope) : Player {
    private val current = MutableStateFlow(PlayerState())
    override val state: StateFlow<PlayerState> = current.asStateFlow()

    private var audio: FileRef? = null
    private var ticker: Job? = null

    override fun load(audio: FileRef?, duration: Duration) {
        if (audio == this.audio && duration == current.value.duration) return
        pause()
        this.audio = audio
        current.update { PlayerState(duration = duration, speed = it.speed) }
    }

    override fun play() {
        val now = current.value
        if (now.playing || now.duration <= Duration.ZERO) return
        val from = if (now.position >= now.duration) Duration.ZERO else now.position
        current.value = now.copy(playing = true, position = from)
        ticker = scope.launch {
            while (isActive) {
                delay(TICK_MILLIS)
                val step = (TICK_MILLIS * current.value.speed).toLong()
                seekTo(current.value.position.plusMillis(step))
            }
        }
    }

    override fun pause() {
        ticker?.cancel()
        ticker = null
        current.update { it.copy(playing = false) }
    }

    override fun seekTo(position: Duration) {
        current.update { it.copy(position = position.within(it.duration)) }
        if (current.value.position >= current.value.duration) pause()
    }

    override fun setSpeed(speed: Float) = current.update { it.copy(speed = speed) }

    override fun release() = pause()
}
