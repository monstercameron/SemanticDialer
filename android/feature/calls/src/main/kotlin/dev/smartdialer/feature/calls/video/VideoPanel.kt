// The pictures of a video call: the other person's, and the user's own as it is sent. The app
// connects the two surfaces to the call; nothing here knows the phone.

package dev.smartdialer.feature.calls.video

import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.smartdialer.feature.calls.R

/** Told when a picture's surface is there, changes its size, or goes away (null). */
fun interface VideoSurface {
    fun changed(texture: SurfaceTexture?, surface: Surface?)
}

/**
 * The other person fills the panel and the user's own picture sits in a corner. Without the camera
 * permission, [onAllowCamera] is offered instead of the own picture; the other side is still shown.
 */
@Composable
fun VideoPanel(
    theirs: VideoSurface,
    own: VideoSurface,
    cameraAllowed: Boolean,
    onAllowCamera: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.background(Color.Black)) {
        Picture(theirs, stringResource(R.string.calls_video_theirs), Modifier.fillMaxSize())
        if (cameraAllowed) {
            Picture(
                own,
                stringResource(R.string.calls_video_own),
                Modifier.align(Alignment.BottomEnd).padding(8.dp).width(96.dp).height(128.dp),
            )
        } else {
            Button(onClick = onAllowCamera, modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp)) {
                Text(stringResource(R.string.calls_video_allow_camera))
            }
        }
    }
}

@Composable
private fun Picture(target: VideoSurface, description: String, modifier: Modifier) {
    val current by rememberUpdatedState(target)
    AndroidView(
        factory = { context ->
            TextureView(context).apply {
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    private var surface: Surface? = null

                    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                        val made = Surface(texture)
                        surface = made
                        current.changed(texture, made)
                    }

                    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) =
                        current.changed(texture, surface)

                    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                        current.changed(null, null)
                        surface?.release()
                        surface = null
                        return true
                    }

                    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
                }
            }
        },
        modifier = modifier.semantics { contentDescription = description },
    )
}
