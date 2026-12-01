package dev.smartdialer.feature.records.player

import androidx.compose.runtime.Immutable
import dev.smartdialer.model.FileRef
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import java.time.Duration

/** Why nothing is heard. */
internal enum class PlaybackProblem {
    /** The audio is missing or cannot be decoded. */
    Unreadable,

    /** Something else, such as a call, has the sound and would not give it up. */
    Busy,
}

@Immutable
internal data class PlayerState(
    val playing: Boolean = false,
    val position: Duration = Duration.ZERO,
    val duration: Duration = Duration.ZERO,
    val speed: Float = 1f,
    val problem: PlaybackProblem? = null,
)

/** The playback speeds offered, in the order the speed button goes through them. */
internal val PLAYBACK_SPEEDS = listOf(1f, 1.5f, 2f)

/** How far the back and forward buttons move. */
internal val SKIP: Duration = Duration.ofSeconds(10)

/**
 * Plays one piece of audio at a time. Call it from the main thread. What happens shows in [state].
 */
internal interface Player {
    val state: StateFlow<PlayerState>

    /**
     * Chooses what to play, from its start and paused. [duration] is shown until the audio itself
     * is read. Loading what is already loaded changes nothing.
     */
    fun load(audio: FileRef?, duration: Duration)

    /** Plays from the position, or from the start when it is at the end. */
    fun play()

    fun pause()

    /** Moves to [position], kept within the audio. Reaching the end stops playing. */
    fun seekTo(position: Duration)

    fun setSpeed(speed: Float)

    /** Pauses and gives back what playing holds. The position is kept, and [play] works again. */
    fun release()
}

/** Makes a player whose timers run in [scope]. */
internal fun interface PlayerFactory {
    fun create(scope: CoroutineScope): Player
}

internal fun Player.togglePlay() = if (state.value.playing) pause() else play()

internal fun Player.skip(by: Duration) = seekTo(state.value.position.plus(by))

internal fun Player.nextSpeed() =
    setSpeed(PLAYBACK_SPEEDS[(PLAYBACK_SPEEDS.indexOf(state.value.speed) + 1) % PLAYBACK_SPEEDS.size])

/** Moves to [position] and plays. */
internal fun Player.playFrom(position: Duration) {
    seekTo(position)
    play()
}

internal fun Duration.within(end: Duration): Duration = when {
    isNegative -> Duration.ZERO
    this > end -> end
    else -> this
}

/** How often a playing player reports its position. */
internal const val TICK_MILLIS = 250L
