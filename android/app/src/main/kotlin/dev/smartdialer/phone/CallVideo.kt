// Shows the pictures of a real video call, through Telecom's video connection of the call.

package dev.smartdialer.phone

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.telecom.Call
import android.telecom.InCallService
import android.telecom.VideoProfile
import android.util.Log
import android.view.Surface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import dev.smartdialer.feature.calls.video.VideoPanel
import dev.smartdialer.feature.calls.video.VideoSurface

private const val TAG = "SmartDialerVideo"
private const val QUARTER_TURN = 90

/** The connection of a call in progress that has video, if there is one. */
internal class VideoCallNow(val call: Call, val video: InCallService.VideoCall)

/**
 * The video call to show now, or null. [calls] is read so that this is looked at again whenever
 * the calls change; Telecom's own news of the video connection is listened for too.
 */
@Composable
internal fun rememberVideoCall(calls: Any): VideoCallNow? {
    var heard by remember { mutableIntStateOf(0) }
    val live = LiveCalls.calls.map { it.call }
    DisposableEffect(live) {
        val callback = object : Call.Callback() {
            override fun onDetailsChanged(call: Call, details: Call.Details) {
                heard++
            }

            override fun onVideoCallChanged(call: Call, videoCall: InCallService.VideoCall?) {
                heard++
            }
        }
        live.forEach { it.registerCallback(callback) }
        // Anything that changed before listening began.
        heard++
        onDispose { live.forEach { it.unregisterCallback(callback) } }
    }
    return remember(calls, live, heard) {
        live.firstNotNullOfOrNull { call ->
            @Suppress("DEPRECATION")
            val state = call.state
            val going = state == Call.STATE_ACTIVE || state == Call.STATE_DIALING
            val video = call.videoCall
            if (going && video != null && VideoProfile.isVideo(call.details.videoState)) {
                VideoCallNow(call, video)
            } else {
                null
            }
        }
    }
}

/** The pictures of [now], connected for as long as they are on screen. */
@Composable
internal fun CallVideo(now: VideoCallNow, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var allowed by remember {
        mutableStateOf(context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    val connection = remember(now.video) { VideoConnection(context, now) }
    DisposableEffect(connection) {
        connection.open()
        onDispose { connection.close() }
    }
    LaunchedEffect(connection, allowed) { connection.cameraAllowed(allowed) }
    val rotation = LocalView.current.display?.rotation ?: Surface.ROTATION_0
    LaunchedEffect(connection, rotation) { connection.turned(rotation * QUARTER_TURN) }
    VideoPanel(
        theirs = connection.theirs,
        own = connection.own,
        cameraAllowed = allowed,
        onAllowCamera = { ask.launch(Manifest.permission.CAMERA) },
        modifier = modifier,
    )
}

/** One call's video, wired to Telecom. A request Telecom refuses is only noted. */
private class VideoConnection(private val context: Context, private val now: VideoCallNow) {
    private var ownTexture: SurfaceTexture? = null
    private var ownSurface: Surface? = null
    private var theirTexture: SurfaceTexture? = null

    private val feed = VideoFeed(
        object : VideoLine<Surface> {
            override fun camera(id: String?) = ask {
                setCamera(id)
                // The size the preview must have comes back in the callback.
                if (id != null) requestCameraCapabilities()
            }

            override fun preview(surface: Surface?) = ask { setPreviewSurface(surface) }

            override fun display(surface: Surface?) = ask { setDisplaySurface(surface) }
        },
        ::frontCamera,
    )

    val own = VideoSurface { texture, surface ->
        ownTexture = texture
        ownSurface = surface
        feed.showOwn(surface)
    }

    val theirs = VideoSurface { texture, surface ->
        theirTexture = texture
        feed.showTheirs(surface)
    }

    private val callback = object : InCallService.VideoCall.Callback() {
        override fun onSessionModifyRequestReceived(videoProfile: VideoProfile) = ask {
            val state = answerToVideoRequest(videoProfile.videoState, now.call.details.videoState)
            sendSessionModifyResponse(VideoProfile(state))
        }

        override fun onSessionModifyResponseReceived(
            status: Int,
            requestedProfile: VideoProfile?,
            responseProfile: VideoProfile?,
        ) = Unit

        override fun onCallSessionEvent(event: Int) = Unit

        override fun onPeerDimensionsChanged(width: Int, height: Int) {
            if (width > 0 && height > 0) theirTexture?.setDefaultBufferSize(width, height)
        }

        override fun onVideoQualityChanged(videoQuality: Int) = Unit

        override fun onCallDataUsageChanged(dataUsage: Long) = Unit

        override fun onCameraCapabilitiesChanged(cameraCapabilities: VideoProfile.CameraCapabilities) {
            val texture = ownTexture ?: return
            texture.setDefaultBufferSize(cameraCapabilities.width, cameraCapabilities.height)
            feed.showOwn(ownSurface)
        }
    }

    fun open() = ask { registerCallback(callback) }

    fun cameraAllowed(allowed: Boolean) = feed.cameraAllowed(allowed)

    fun turned(degrees: Int) = ask { setDeviceOrientation(degrees) }

    fun close() {
        feed.close()
        ask { unregisterCallback(callback) }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun ask(request: InCallService.VideoCall.() -> Unit) {
        try {
            now.video.request()
        } catch (refused: RuntimeException) {
            Log.w(TAG, "A video request failed: ${refused.javaClass.simpleName}")
        }
    }

    private fun frontCamera(): String? = try {
        val cameras = checkNotNull(context.getSystemService(CameraManager::class.java))
        cameras.cameraIdList.firstOrNull {
            cameras.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) ==
                CameraCharacteristics.LENS_FACING_FRONT
        } ?: cameras.cameraIdList.firstOrNull()
    } catch (unreadable: Exception) {
        Log.w(TAG, "The cameras could not be listed: ${unreadable.javaClass.simpleName}")
        null
    }
}
