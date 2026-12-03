@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package dev.smartdialer.feature.records.player

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.records.R
import dev.smartdialer.feature.records.common.StatusLine
import dev.smartdialer.ui.a11y.orSnap
import dev.smartdialer.ui.a11y.rememberAnimationsRemoved
import dev.smartdialer.ui.components.WavyProgress
import dev.smartdialer.ui.format.DurationFormat
import dev.smartdialer.ui.format.rememberDurationFormat
import java.time.Duration

/**
 * Player card: play or pause button, wavy position bar you can seek, and times. It looks like
 * core:ui's player; here its words are translatable, a screen reader hears lengths in words, and
 * the button holds its shape when animations are removed.
 */
@Composable
internal fun PlayerCard(
    state: PlayerState,
    onPlayPause: () -> Unit,
    onSeek: (Duration) -> Unit,
    modifier: Modifier = Modifier,
    markers: List<Duration> = emptyList(),
) {
    val colors = MaterialTheme.colorScheme
    val formats = rememberDurationFormat()
    Surface(modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(48.dp), color = colors.surfaceBright) {
        Row(
            modifier = Modifier.padding(start = 12.dp, top = 12.dp, end = 20.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PlayButton(state.playing, onPlayPause)
            Column(Modifier.weight(1f)) {
                PositionBar(state, formats, markers, onSeek)
                val timeStyle = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
                // The slider says both times, in words.
                Row(
                    Modifier.fillMaxWidth().clearAndSetSemantics {},
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(formats.clock(state.position), style = timeStyle, color = colors.onSurfaceVariant)
                    Text(formats.clock(state.duration), style = timeStyle, color = colors.onSurfaceVariant)
                }
            }
        }
    }
}

/** Compact docked player bar for the bottom of Call Notes: slim scrubber + play/pause + inline tools. */
@Composable
internal fun CompactPlayerCard(
    state: PlayerState,
    onPlayPause: () -> Unit,
    onSeek: (Duration) -> Unit,
    modifier: Modifier = Modifier,
    markers: List<Duration> = emptyList(),
    controls: @Composable () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val formats = rememberDurationFormat()
    val timeStyle = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum")
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        color = colors.surfaceContainerHigh,
        tonalElevation = 4.dp,
        shadowElevation = 6.dp,
    ) {
        Column(
            modifier = Modifier.padding(start = 16.dp, top = 6.dp, end = 16.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    formats.clock(state.position),
                    Modifier.clearAndSetSemantics {},
                    style = timeStyle,
                    color = colors.onSurfaceVariant,
                )
                Box(Modifier.weight(1f)) {
                    PositionBar(state, formats, markers, onSeek)
                }
                Text(
                    formats.clock(state.duration),
                    Modifier.clearAndSetSemantics {},
                    style = timeStyle,
                    color = colors.onSurfaceVariant,
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                PlayButton(state.playing, onPlayPause, size = 40.dp)
                controls()
            }
        }
    }
}

/** Says why nothing is heard. */
@Composable
internal fun ProblemLine(problem: PlaybackProblem, modifier: Modifier = Modifier) {
    StatusLine(
        stringResource(
            when (problem) {
                PlaybackProblem.Unreadable -> R.string.records_player_failed
                PlaybackProblem.Busy -> R.string.records_player_busy
            },
        ),
        modifier.padding(bottom = 8.dp),
    )
}

@Composable
private fun PlayButton(playing: Boolean, onClick: () -> Unit, size: Dp = 56.dp) {
    // Round while paused, squarer while playing, squarest under the finger.
    val corner by animateDpAsState(
        targetValue = if (playing) (size / 3.5f) else (size / 2f),
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec<Dp>().orSnap(rememberAnimationsRemoved()),
        label = "play button corner",
    )
    FilledIconButton(
        onClick = onClick,
        shapes = IconButtonShapes(RoundedCornerShape(corner.coerceAtLeast(0.dp)), RoundedCornerShape(12.dp)),
        modifier = Modifier.size(size),
    ) {
        Icon(
            imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
            contentDescription = stringResource(
                if (playing) R.string.records_player_pause_description else R.string.records_player_play_description,
            ),
        )
    }
}

@Composable
private fun PositionBar(
    state: PlayerState,
    formats: DurationFormat,
    markers: List<Duration>,
    onSeek: (Duration) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val length = state.duration.toMillis().coerceAtLeast(0)
    val position = state.position.toMillis().coerceIn(0, length)
    val interaction = remember { MutableInteractionSource() }
    val dragged by interaction.collectIsDraggedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val seconds = position / 1000f
    val slider = remember(length) { SliderState(value = seconds, trackRange = 0f..(length / 1000f).coerceAtLeast(1f)) }
    // The player owns the position; the slider follows it.
    SideEffect { slider.value = seconds }
    val description = stringResource(R.string.records_player_position_description)
    val stateText = stringResource(
        R.string.records_player_position_state,
        formats.spoken(state.position),
        formats.spoken(state.duration),
    )
    Slider(
        state = slider,
        onValueChange = { onSeek(Duration.ofMillis((it * 1000).toLong())) },
        modifier = Modifier.fillMaxWidth().semantics {
            contentDescription = description
            stateDescription = stateText
        },
        enabled = length > 0,
        interactionSource = interaction,
        // The handle shows only while seeking or focused.
        thumb = {
            Box(
                Modifier
                    .size(width = 4.dp, height = 24.dp)
                    .background(if (dragged || focused) colors.primary else Color.Transparent, CircleShape),
            )
        },
        track = {
            val markerColor = colors.tertiary
            Box(
                modifier = Modifier.fillMaxWidth().height(24.dp).drawWithContent {
                    drawContent()
                    if (length > 0) {
                        val markerSize = Size(3.dp.toPx(), 6.dp.toPx())
                        markers.forEach { marker ->
                            val along = (marker.toMillis().toFloat() / length).coerceIn(0f, 1f)
                            val fraction = if (layoutDirection == LayoutDirection.Rtl) 1f - along else along
                            drawRoundRect(
                                color = markerColor,
                                topLeft = Offset(size.width * fraction - markerSize.width / 2f, 0f),
                                size = markerSize,
                                cornerRadius = CornerRadius(markerSize.width / 2f),
                            )
                        }
                    }
                },
                contentAlignment = Alignment.Center,
            ) {
                WavyProgress(
                    progress = if (length > 0) position.toFloat() / length else 0f,
                    playing = state.playing,
                    // The slider already reports the position.
                    modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
                )
            }
        },
    )
}
