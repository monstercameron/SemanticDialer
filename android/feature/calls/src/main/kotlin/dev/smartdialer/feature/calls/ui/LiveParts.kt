// Parts that only real calls use: what screening found, a covered phone and a caller's portrait.

package dev.smartdialer.feature.calls.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.calls.CallerPicture
import dev.smartdialer.feature.calls.CallerSignals
import dev.smartdialer.feature.calls.R
import dev.smartdialer.ui.components.PortraitView
import dev.smartdialer.ui.format.isolate

/** The lines about [signals], each naming where it comes from. */
@Composable
internal fun signalLines(signals: CallerSignals?): List<String> {
    if (signals == null) return emptyList()
    val source = signals.spamSource
    val spam = when {
        !signals.likelySpam -> null
        source.isNullOrBlank() -> stringResource(R.string.calls_signal_spam)
        else -> stringResource(R.string.calls_signal_spam_listed, isolate(source))
    }
    val name = signals.listedName?.let {
        stringResource(R.string.calls_signal_listed_name, isolate(it), isolate(signals.listedNameSource.orEmpty()))
    }
    val registry = signals.registrySource?.let { stringResource(R.string.calls_signal_registry, isolate(it)) }
    return listOfNotNull(spam, name, registry)
}

/** With [onArtwork] the line gets a ground of its own, since it lies on a picture. */
@Composable
internal fun CoveredLine(onArtwork: Boolean = false) {
    val line = @Composable { CallerLine(stringResource(R.string.calls_covered), Modifier.padding(horizontal = 12.dp)) }
    if (onArtwork) {
        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer) { line() }
    } else {
        line()
    }
}

/**
 * [content] that ignores touches while [blocked]. Hardware keys and accessibility actions are not
 * affected.
 */
@Composable
internal fun TouchGuard(blocked: Boolean, content: @Composable () -> Unit) {
    Box {
        content()
        if (blocked) {
            // Lies over the controls and takes every touch before they can.
            Box(
                Modifier.matchParentSize().pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                        }
                    }
                },
            )
        }
    }
}

/** A caller's portrait in a rounded square, where it does not fill the screen. */
@Composable
internal fun SmallPortrait(picture: CallerPicture, side: Dp) {
    val place = Modifier.size(side).clip(RoundedCornerShape(24.dp))
    Box(place) {
        val draw = picture.draw
        if (draw == null) {
            PortraitView(picture.portrait.toCard(picture.name), Modifier.fillMaxSize())
        } else {
            // Small pictures stand still.
            draw(false, Modifier.fillMaxSize()) {}
        }
    }
}
