package dev.smartdialer.feature.calls.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.smartdialer.feature.calls.R
import dev.smartdialer.model.LetterStyle
import dev.smartdialer.model.NumberKind
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.PortraitType
import dev.smartdialer.model.TypeLayout
import dev.smartdialer.ui.components.PortraitView
import dev.smartdialer.ui.format.isolate

/**
 * Ringing from a person with a portrait: the portrait fills the page, and the answer controls are
 * those of every other call. The shell leaves this page full bleed, so the content stays clear of
 * the system bars here. The page is shown in a dark theme.
 */
@Composable
internal fun PortraitIncoming(
    artwork: CallerArtwork,
    region: String?,
    controls: @Composable (CallSize) -> Unit,
    modifier: Modifier = Modifier,
    /** Lines under the name, such as what the carrier and screening say. */
    lines: List<String> = emptyList(),
) {
    val card = artwork.portrait.toCard(artwork.name)
    val draw = artwork.draw
    var nameDrawn by remember { mutableStateOf(true) }
    var playing by rememberSaveable { mutableStateOf(true) }
    val typography = if (draw == null) artwork.portrait.type != PortraitType.Preset else nameDrawn
    val scrim = MaterialTheme.colorScheme.scrim
    CallSurface(modifier, color = MaterialTheme.colorScheme.surfaceContainer) {
        Box(Modifier.fillMaxSize()) {
            if (draw == null) {
                PortraitView(card, Modifier.fillMaxSize())
            } else {
                draw(playing, Modifier.fillMaxSize()) { nameDrawn = it }
            }
            // Fixed overlay strengths over artwork, so that text stays readable on any picture.
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to scrim.copy(alpha = 0.55f),
                        0.32f to Color.Transparent,
                        0.55f to Color.Transparent,
                        1f to scrim.copy(alpha = 0.65f),
                    ),
                ),
            )
            CallLayout(
                modifier = Modifier.safeDrawingPadding(),
                placement = if (artwork.portrait.nameAtBottom && !typography) {
                    CallerPlacement.Bottom
                } else {
                    CallerPlacement.Top
                },
                caller = { size ->
                    val top = when {
                        size.short -> 4.dp
                        typography -> 12.dp
                        else -> 32.dp
                    }
                    Spacer(Modifier.height(top))
                    Name(artwork, typography, size)
                    OnArtwork(Modifier.padding(top = 6.dp)) {
                        val kind = artwork.kind?.let(::kindName)
                        Text(
                            if (kind == null) {
                                stringResource(R.string.calls_status_incoming)
                            } else {
                                stringResource(R.string.calls_incoming_kind, stringResource(kind))
                            },
                            Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    lines.forEach { line ->
                        OnArtwork(Modifier.padding(top = 6.dp)) {
                            Text(
                                line,
                                Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                    if (region != null) OnArtwork(Modifier.padding(top = 6.dp)) { PlaceRow(region) }
                },
                controls = {},
                pinned = { controls(it) },
            )
            // A way to stop what moves.
            if (draw != null && artwork.portrait.mayMove()) {
                IconButton(
                    onClick = { playing = !playing },
                    modifier = Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(4.dp),
                ) {
                    Icon(
                        if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(
                            if (playing) R.string.calls_portrait_pause else R.string.calls_portrait_play,
                        ),
                    )
                }
            }
        }
    }
}

private fun Portrait.mayMove(): Boolean = when (type) {
    PortraitType.Gif, PortraitType.Video, PortraitType.Preset -> true
    PortraitType.Typography -> layout == TypeLayout.Flow
    PortraitType.Photo -> false
}

private fun kindName(kind: NumberKind): Int? = when (kind) {
    NumberKind.Mobile -> R.string.calls_number_mobile
    NumberKind.Home -> R.string.calls_number_home
    NumberKind.Work -> R.string.calls_number_work
    NumberKind.Other -> null
}

@Composable
private fun Name(artwork: CallerArtwork, typography: Boolean, size: CallSize) {
    if (typography) {
        // The artwork already shows the name large, so the caption stays small.
        OnArtwork {
            Text(
                isolate(artwork.name),
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp).semantics { heading() },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
        }
        return
    }
    OnArtwork(alpha = 0.35f) {
        val big = if (size.short) 40.sp else 64.sp
        val full = isolate(artwork.name)
        // Only the first name is drawn large; a screen reader hears the whole name.
        Text(
            isolate(artwork.name.substringBefore(' ')),
            Modifier.padding(horizontal = 16.dp, vertical = 4.dp).semantics {
                heading()
                contentDescription = full
            },
            fontSize = big,
            lineHeight = big,
            fontWeight = when (artwork.portrait.letterStyle) {
                LetterStyle.Wide -> FontWeight.ExtraBold
                LetterStyle.Bold -> FontWeight.Black
                LetterStyle.Light -> FontWeight.ExtraLight
            },
            textAlign = TextAlign.Center,
        )
    }
}

/** A dark pill that keeps text readable over any artwork. */
@Composable
private fun OnArtwork(modifier: Modifier = Modifier, alpha: Float = 0.6f, content: @Composable () -> Unit) {
    Surface(
        modifier,
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.scrim.copy(alpha = alpha),
        contentColor = MaterialTheme.colorScheme.onSurface,
        content = content,
    )
}
