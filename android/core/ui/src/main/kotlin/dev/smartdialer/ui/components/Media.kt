@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package dev.smartdialer.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Report
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonShapes
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.smartdialer.ui.R
import dev.smartdialer.ui.a11y.orSnap
import dev.smartdialer.ui.a11y.rememberAnimationsRemoved
import dev.smartdialer.ui.data.PortraitCard
import dev.smartdialer.ui.data.PortraitType
import dev.smartdialer.ui.data.TypeLayout
import dev.smartdialer.ui.format.rememberDurationFormat
import java.time.Duration

private val WaveLength = 40.dp

/** Wavy progress (40dp wavelength, 3dp amplitude, 4dp track) that moves while [playing]. */
@Composable
fun WavyProgress(progress: Float, playing: Boolean, modifier: Modifier = Modifier) {
    val moving = playing && !rememberAnimationsRemoved()
    // The Material defaults give the 4dp strokes and, in their 10dp height, the 3dp amplitude.
    LinearWavyProgressIndicator(
        progress = { progress.coerceIn(0f, 1f) },
        modifier = modifier,
        amplitude = { 1f },
        wavelength = WaveLength,
        // One wavelength a second.
        waveSpeed = if (moving) WaveLength else 0.dp,
    )
}

/**
 * Player card: play or pause button, wavy position bar you can seek, and times. [markers] are
 * seconds marked on the bar; list what they mark elsewhere too, as the marks are only drawn.
 */
@Composable
fun AudioPlayer(
    playing: Boolean,
    onPlayPause: () -> Unit,
    positionSeconds: Float,
    durationSeconds: Int,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
    markers: List<Int> = emptyList(),
) {
    val colors = MaterialTheme.colorScheme
    val duration = durationSeconds.coerceAtLeast(0)
    val position = positionSeconds.coerceIn(0f, duration.toFloat())
    val interaction = remember { MutableInteractionSource() }
    val dragged by interaction.collectIsDraggedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val slider = remember(duration) {
        SliderState(value = position, trackRange = 0f..duration.coerceAtLeast(1).toFloat())
    }
    // The caller owns the position; the slider follows it.
    SideEffect { slider.value = position }
    // Round while paused, squarer while playing, squarest under the finger.
    val animationsRemoved = rememberAnimationsRemoved()
    val corner by animateDpAsState(
        targetValue = if (playing) 16.dp else 28.dp,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec<Dp>().orSnap(animationsRemoved),
        label = "play button corner",
    )
    val format = rememberDurationFormat()
    val elapsed = Duration.ofSeconds(position.toLong())
    val total = Duration.ofSeconds(duration.toLong())
    val positionName = stringResource(R.string.ui_player_position_description)
    val positionState = stringResource(
        R.string.ui_player_position_state_description,
        format.spoken(elapsed),
        format.spoken(total),
    )

    Surface(modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(48.dp), color = colors.surfaceBright) {
        Row(
            modifier = Modifier.padding(start = 12.dp, top = 12.dp, end = 20.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledIconButton(
                onClick = onPlayPause,
                shapes = IconButtonShapes(RoundedCornerShape(corner.coerceAtLeast(0.dp)), RoundedCornerShape(12.dp)),
                modifier = Modifier.size(56.dp),
            ) {
                Icon(
                    imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = stringResource(
                        if (playing) R.string.ui_player_pause_description else R.string.ui_player_play_description,
                    ),
                )
            }
            Column(Modifier.weight(1f)) {
                Slider(
                    state = slider,
                    onValueChange = onSeek,
                    modifier = Modifier.fillMaxWidth().semantics {
                        contentDescription = positionName
                        stateDescription = positionState
                    },
                    enabled = duration > 0,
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
                                if (duration > 0) {
                                    val markerSize = Size(3.dp.toPx(), 6.dp.toPx())
                                    markers.forEach { second ->
                                        val along = (second.toFloat() / duration).coerceIn(0f, 1f)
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
                                progress = if (duration > 0) position / duration else 0f,
                                playing = playing,
                                // The slider already reports the position.
                                modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
                            )
                        }
                    },
                )
                val timeStyle = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
                // The position bar already says both lengths in words.
                Row(
                    Modifier.fillMaxWidth().clearAndSetSemantics {},
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(format.clock(elapsed), style = timeStyle, color = colors.onSurfaceVariant)
                    Text(format.clock(total), style = timeStyle, color = colors.onSurfaceVariant)
                }
            }
        }
    }
}

/**
 * The shape-morphing Material 3 Expressive loading indicator. It stands still when animations are
 * removed. It has no words: show what is loading beside it.
 */
@Composable
fun LoadingShape(modifier: Modifier = Modifier, size: Dp = 48.dp) {
    if (rememberAnimationsRemoved()) {
        // The same container and first shape, standing still.
        Box(
            modifier = modifier
                .semantics(mergeDescendants = true) { progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate }
                .size(size)
                .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(size * 0.79f)
                    .background(MaterialTheme.colorScheme.onPrimaryContainer, MaterialShapes.Cookie9Sided.toShape()),
            )
        }
    } else {
        ContainedLoadingIndicator(modifier = modifier.size(size))
    }
}

/**
 * A chat bubble for transcripts; [label] is a small speaker and time line. Without a label, a
 * screen reader is told whose side the line is on, which is otherwise shown only by its place.
 */
@Composable
fun TranscriptBubble(text: String, fromMe: Boolean, modifier: Modifier = Modifier, label: String? = null) {
    val colors = MaterialTheme.colorScheme
    val side = if (fromMe) Alignment.CenterEnd else Alignment.CenterStart
    // The corner nearest the speaker's side is tight, like a tail.
    val shape = RoundedCornerShape(
        topStart = 20.dp,
        topEnd = 20.dp,
        bottomEnd = if (fromMe) 4.dp else 20.dp,
        bottomStart = if (fromMe) 20.dp else 4.dp,
    )
    val ownSide = stringResource(R.string.ui_transcript_own_side_description)
    val otherSide = stringResource(R.string.ui_transcript_other_side_description)
    val unlabeledSide = when {
        label != null -> null
        fromMe -> ownSide
        else -> otherSide
    }
    Box(modifier.fillMaxWidth(), contentAlignment = side) {
        // A bubble takes at most 82% of the line.
        Box(Modifier.fillMaxWidth(0.82f), contentAlignment = side) {
            Surface(
                modifier = Modifier.semantics(mergeDescendants = true) {
                    if (unlabeledSide != null) stateDescription = unlabeledSide
                },
                shape = shape,
                color = if (fromMe) colors.primaryContainer else colors.surfaceBright,
                contentColor = if (fromMe) colors.onPrimaryContainer else colors.onSurface,
            ) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    if (label != null) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        )
                    }
                    Text(text, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

/**
 * A round avatar with the picture of [subject] where [LocalAvatarPictures] has one, otherwise with
 * initials, or a person icon for bare numbers and empty names. Large sizes may use scalloped shapes
 * ([shaped]).
 *
 * [spam] draws the warning picture, never the person's own, and says "Likely spam" to screen
 * readers. Take it from typed data, such as a spam list match: the [name] is never read to decide
 * it. Otherwise the avatar is silent, as the name is shown beside it.
 */
@Composable
fun Avatar(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    shaped: Boolean = false,
    spam: Boolean = false,
    subject: AvatarSubject? = null,
) {
    val colors = MaterialTheme.colorScheme
    val face = avatarFace(name, spam)
    val picture = if (spam || subject == null) null else avatarPicture(subject, size)
    // Each name keeps one of the dynamic color pairs.
    val (container, content) = if (face == AvatarFace.Spam) {
        colors.errorContainer to colors.onErrorContainer
    } else {
        when (avatarColorIndex(name)) {
            0 -> colors.primaryContainer to colors.onPrimaryContainer
            1 -> colors.tertiaryContainer to colors.onTertiaryContainer
            2 -> colors.secondaryContainer to colors.onSecondaryContainer
            3 -> colors.primaryFixedDim to colors.onPrimaryFixed
            else -> colors.tertiaryFixedDim to colors.onTertiaryFixed
        }
    }
    val shape = if (shaped) MaterialShapes.Cookie9Sided.toShape() else CircleShape
    Box(
        modifier = modifier.size(size).clip(shape).background(container),
        contentAlignment = Alignment.Center,
    ) {
        if (picture != null) {
            // The name is shown beside the avatar, so the picture has no words of its own.
            Image(picture, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            return@Box
        }
        when (face) {
            AvatarFace.Spam -> Icon(
                Icons.Outlined.Report,
                contentDescription = stringResource(R.string.ui_avatar_spam_description),
                modifier = Modifier.size(size * 0.55f),
                tint = content,
            )

            AvatarFace.Unnamed ->
                Icon(Icons.Filled.Person, contentDescription = null, Modifier.size(size * 0.6f), tint = content)

            AvatarFace.Initials -> {
                // Sized from the circle, so large font settings cannot push the initials outside it.
                val textSize = with(LocalDensity.current) { (size * 0.38f).toSp() }
                Text(
                    text = avatarInitials(name),
                    // The name is shown beside the avatar, so the initials are not read out.
                    modifier = Modifier.clearAndSetSemantics {},
                    color = content,
                    maxLines = 1,
                    softWrap = false,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = textSize,
                        lineHeight = textSize * 1.2f,
                        letterSpacing = 0.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
            }
        }
    }
}

/**
 * A person's portrait filling its bounds: typography built from the name, or a preset
 * gradient. [paused] stops movement, and so does the "remove animations" setting. It is artwork
 * with no words for screen readers: show the name beside it.
 */
@Composable
fun PortraitView(card: PortraitCard, modifier: Modifier = Modifier, paused: Boolean = false) {
    val moves = when (card.type) {
        PortraitType.Typography -> card.layout == TypeLayout.Flow
        PortraitType.Preset -> card.preset.moving
    }
    val running = moves && !paused && !rememberAnimationsRemoved()
    val clock = rememberMediaClock(running)
    Spacer(
        modifier
            .fillMaxSize()
            .clipToBounds()
            .drawWithCache {
                when (card.type) {
                    PortraitType.Typography -> typePortrait(card, clock)
                    PortraitType.Preset -> presetPortrait(card.preset, clock)
                }
            },
    )
}
