package dev.smartdialer.feature.portraits

import android.graphics.Matrix
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.ImageView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import dev.smartdialer.model.Playback
import dev.smartdialer.model.PortraitMedia
import dev.smartdialer.model.PortraitType
import dev.smartdialer.ui.a11y.rememberAnimationsRemoved
import java.io.File

/**
 * The movement of a GIF or video, laid over its still picture. Nothing is decoded or played until
 * movement is first wanted, and never while "remove animations" is on. A paused one keeps its
 * frame.
 */
@Composable
internal fun MovingPicture(
    type: PortraitType,
    media: PortraitMedia,
    pictures: PortraitPictures,
    at: Placement,
    decodeSize: IntSize,
    playing: Boolean,
) {
    var wanted by remember(media.file) { mutableStateOf(playing) }
    LaunchedEffect(media.file, playing) { if (playing) wanted = true }
    // Asked only once movement is wanted, so that a list of stills watches no system setting.
    if (!wanted || rememberAnimationsRemoved()) return
    when (type.playback) {
        Playback.Still -> Unit
        Playback.Animation -> LoopingImage(media, pictures, at, decodeSize, playing)
        Playback.Video -> LoopingVideo(media, pictures, at, playing)
    }
}

@Composable
private fun LoopingVideo(media: PortraitMedia, pictures: PortraitPictures, at: Placement, playing: Boolean) {
    val file by produceState<File?>(null, media.file, pictures) { value = pictures.videoFile(media.file) }
    var failed by remember(media.file) { mutableStateOf(false) }
    val source = file
    // The still picture underneath remains when the video cannot be played.
    if (source == null || failed) return
    AndroidView(
        factory = { LoopingVideoView(it) },
        modifier = Modifier.fillMaxSize(),
        onRelease = { it.release() },
        update = { view ->
            view.onFailure = { failed = true }
            view.place(at)
            view.show(source, media.videoStart.toMillis())
            view.setPlaying(playing)
        },
    )
}

@Composable
private fun LoopingImage(
    media: PortraitMedia,
    pictures: PortraitPictures,
    at: Placement,
    decodeSize: IntSize,
    playing: Boolean,
) {
    val decoded by produceState<Drawable?>(null, media.file, pictures, decodeSize) {
        value = pictures.animation(media.file, decodeSize.width, decodeSize.height)
    }
    val drawable = decoded ?: return
    AndroidView(
        factory = { context ->
            ImageView(context).apply {
                scaleType = ImageView.ScaleType.MATRIX
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
        },
        modifier = Modifier.fillMaxSize(),
        onRelease = { view ->
            (view.drawable as? AnimatedImageDrawable)?.stop()
            view.setImageDrawable(null)
        },
        update = { view ->
            if (view.drawable !== drawable) {
                (view.drawable as? AnimatedImageDrawable)?.stop()
                view.setImageDrawable(drawable)
            }
            if (drawable.intrinsicWidth > 0 && drawable.intrinsicHeight > 0) {
                view.imageMatrix = Matrix().apply {
                    setScale(at.width / drawable.intrinsicWidth, at.height / drawable.intrinsicHeight)
                    postTranslate(at.left, at.top)
                }
            }
            if (drawable is AnimatedImageDrawable) {
                drawable.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                if (playing) drawable.start() else drawable.stop()
            }
        },
    )
}
