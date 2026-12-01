// Framing by touch on the preview, and the same moves for a screen reader.

package dev.smartdialer.feature.portraits

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import dev.smartdialer.model.Framing
import kotlin.math.abs

/** How far one screen reader action moves or magnifies. */
private const val OFFSET_STEP = 0.2f
private const val ZOOM_STEP = 1.25f

/** A pinch smaller than this is taken for a resting hand. */
private const val ZOOM_SLOP = 0.02f

/** Drag to move and pinch to zoom. What is shown is saved when the last finger lifts. */
internal fun Modifier.framingGestures(
    picture: PictureDetails,
    framing: () -> Framing,
    actions: EditorActions,
    /** The picture is shown whole, so it is smaller than the view until zoomed. */
    showAll: Boolean = false,
): Modifier = pointerInput(picture, actions, showAll) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        var shown = framing()
        var travelled = Offset.Zero
        var pinched = 1f
        var started = false
        do {
            val event = awaitPointerEvent()
            var pan = event.calculatePan()
            var zoom = event.calculateZoom()
            if (!started) {
                travelled += pan
                pinched *= zoom
                started = travelled.getDistance() > viewConfiguration.touchSlop || abs(pinched - 1f) > ZOOM_SLOP
                pan = travelled
                zoom = pinched
            }
            if (started) {
                shown = shown.moved(
                    pan.x,
                    pan.y,
                    zoom,
                    picture.width,
                    picture.height,
                    size.width.toFloat(),
                    size.height.toFloat(),
                    showAll,
                )
                actions.previewFraming(shown)
                event.changes.forEach { if (it.positionChanged()) it.consume() }
            }
        } while (event.changes.any { it.pressed })
        if (started) actions.commitPicture()
    }
}

/**
 * Every move that dragging and pinching make, for the screen reader's actions menu. A picture shown
 * whole is moved itself, so with [showAll] the moves are worded that way.
 */
@Composable
internal fun framingAccessibilityActions(
    framing: Framing,
    actions: EditorActions,
    showAll: Boolean = false,
): List<CustomAccessibilityAction> {
    @Composable
    fun action(label: Int, next: Framing): CustomAccessibilityAction =
        CustomAccessibilityAction(stringResource(label)) {
            actions.previewFraming(next)
            actions.commitPicture()
            true
        }

    fun moved(x: Float = 0f, y: Float = 0f, zoom: Float = 1f) =
        framingOf(framing.zoom * zoom, framing.offsetX + x, framing.offsetY + y)

    return listOf(
        action(R.string.portraits_frame_zoom_in_action, moved(zoom = ZOOM_STEP)),
        action(R.string.portraits_frame_zoom_out_action, moved(zoom = 1f / ZOOM_STEP)),
        action(
            if (showAll) R.string.portraits_frame_move_left_action else R.string.portraits_frame_left_action,
            moved(x = -OFFSET_STEP),
        ),
        action(
            if (showAll) R.string.portraits_frame_move_right_action else R.string.portraits_frame_right_action,
            moved(x = OFFSET_STEP),
        ),
        action(
            if (showAll) R.string.portraits_frame_move_up_action else R.string.portraits_frame_up_action,
            moved(y = -OFFSET_STEP),
        ),
        action(
            if (showAll) R.string.portraits_frame_move_down_action else R.string.portraits_frame_down_action,
            moved(y = OFFSET_STEP),
        ),
        action(R.string.portraits_frame_centre_action, Framing()),
    )
}
