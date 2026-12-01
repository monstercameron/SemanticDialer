package dev.smartdialer.feature.portraits

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.Playback
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.PortraitType
import dev.smartdialer.model.ScreenShape
import dev.smartdialer.ui.components.PortraitView
import kotlin.math.roundToInt

/**
 * A portrait filling its bounds. A portrait with a file shows it, cropped for [shape] (by default
 * the shape closest to the bounds). Typography stands in while it is decoded, and when it cannot
 * be shown. Movement runs only while [playing].
 */
@Composable
internal fun PortraitArtwork(
    portrait: Portrait,
    name: String,
    pictures: PortraitPictures?,
    modifier: Modifier = Modifier,
    playing: Boolean = false,
    shape: ScreenShape? = null,
    onArtwork: (CallArtwork) -> Unit = {},
) {
    val media = portrait.media
    val drawn: @Composable () -> Unit = {
        PortraitView(portrait.card(name), Modifier.fillMaxSize(), paused = !playing)
    }
    if (!portrait.type.usesFile || media == null || pictures == null) {
        Box(modifier) { drawn() }
        val kind = if (portrait.type == PortraitType.Preset) CallArtwork.Picture else CallArtwork.Name
        Report(kind, onArtwork)
        return
    }
    BoxWithConstraints(modifier.clipToBounds()) {
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else 0
        val height = if (constraints.hasBoundedHeight) constraints.maxHeight else 0
        val framing = media.framingFor(shape ?: screenShapeFor(width, height))
        val detail = detailFor(framing.zoom)
        // The last picture of this file stays up while a sharper or later one is decoded.
        val decoded by produceState<Pair<FileRef, Bitmap>?>(
            null,
            media.file,
            media.videoStart,
            pictures,
            width,
            height,
            detail,
        ) {
            value = pictures.still(media.file, width * detail, height * detail, media.videoStart)
                ?.let { media.file to it }
        }
        val bitmap = decoded?.takeIf { it.first == media.file }?.second
        if (bitmap == null) {
            drawn()
        } else {
            val image = remember(bitmap) { bitmap.asImageBitmap() }
            Canvas(Modifier.fillMaxSize()) {
                val at = placement(image.width, image.height, size.width, size.height, framing, media.showAll)
                if (media.showAll) drawRect(Color(LETTERBOX_COLOR))
                drawImage(
                    image,
                    dstOffset = IntOffset(at.left.roundToInt(), at.top.roundToInt()),
                    dstSize = IntSize(at.width.roundToInt(), at.height.roundToInt()),
                    filterQuality = FilterQuality.Medium,
                )
            }
            if (portrait.type.playback != Playback.Still) {
                MovingPicture(
                    type = portrait.type,
                    media = media,
                    pictures = pictures,
                    at = placement(
                        image.width,
                        image.height,
                        width.toFloat(),
                        height.toFloat(),
                        framing,
                        media.showAll,
                    ),
                    decodeSize = IntSize(width * detail, height * detail),
                    playing = playing,
                )
            }
        }
        Report(if (bitmap == null) CallArtwork.Name else CallArtwork.Picture, onArtwork)
    }
}

@Composable
private fun Report(kind: CallArtwork, onArtwork: (CallArtwork) -> Unit) {
    val report by rememberUpdatedState(onArtwork)
    LaunchedEffect(kind) { report(kind) }
}

/**
 * The renderer for the call screen. [pictures] is the media store of the caller's data; with null,
 * portraits with a file show their typography.
 */
fun callPortraitRenderer(pictures: PortraitPictures?): CallPortraitRenderer = MediaCallPortraitRenderer(pictures)

private class MediaCallPortraitRenderer(private val pictures: PortraitPictures?) : CallPortraitRenderer {
    @Composable
    override fun CallPortrait(
        portrait: Portrait,
        name: String,
        playing: Boolean,
        modifier: Modifier,
        onArtwork: (CallArtwork) -> Unit,
    ) {
        PortraitArtwork(portrait, name, pictures, modifier, playing = playing, onArtwork = onArtwork)
    }
}
