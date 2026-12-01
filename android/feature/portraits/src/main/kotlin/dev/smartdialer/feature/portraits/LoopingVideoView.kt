package dev.smartdialer.feature.portraits

import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.Surface
import android.view.TextureView
import android.view.View
import java.io.File
import java.util.concurrent.Executor

/**
 * A silent video that loops from a chosen moment, drawn where [place] says. The player exists only
 * while the view has a surface, and rests while the view or the screen cannot be seen. It never
 * takes audio focus, so a ringtone or a call is not disturbed. The player is opened and freed off
 * the main thread (see [VideoLoop]).
 */
internal class LoopingVideoView(context: Context) :
    TextureView(context),
    TextureView.SurfaceTextureListener {
    private val main = Handler(Looper.getMainLooper())
    private val loop = VideoLoop<Surface>(::MediaPlayerEngine, videoWorker) { main.post { onFailure() } }
    private var surface: Surface? = null
    private var visible = true
    private var screenOn = true
    private var placement: Placement? = null

    /** The video cannot be played. */
    var onFailure: () -> Unit = {}

    init {
        isOpaque = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        surfaceTextureListener = this
    }

    fun show(file: File, fromMillis: Long) = loop.show(file, fromMillis)

    fun setPlaying(on: Boolean) = loop.setPlaying(on)

    fun place(at: Placement) {
        placement = at
        applyPlacement()
    }

    /** Frees the player. The next [show] makes a new one. */
    fun release() = loop.release()

    private fun applyPlacement() {
        val at = placement ?: return
        if (width <= 0 || height <= 0) return
        // A TextureView stretches the video over itself; this puts it where the framing says.
        setTransform(
            Matrix().apply {
                setScale(at.width / width, at.height / height)
                postTranslate(at.left, at.top)
            },
        )
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        visible = isVisible
        loop.setSeen(visible && screenOn)
    }

    // Also when the screen goes dark against an ear during a call.
    override fun onScreenStateChanged(screenState: Int) {
        super.onScreenStateChanged(screenState)
        screenOn = screenState != View.SCREEN_STATE_OFF
        loop.setSeen(visible && screenOn)
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        applyPlacement()
        val target = Surface(texture)
        surface = target
        loop.attach(target)
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = applyPlacement()

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        val old = surface
        surface = null
        loop.detach {
            old?.release()
            texture.release()
        }
        // Released above, once the player has let go of it.
        return false
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
}

/**
 * The one thread that opens, drives and frees video players, whose callbacks arrive on it too. It
 * is made when a video is first shown and kept, idle, for the life of the process.
 */
private val videoWorker: Executor by lazy {
    val thread = HandlerThread("portrait-video").apply { start() }
    val handler = Handler(thread.looper)
    Executor { handler.post(it) }
}

/** Android's player, muted. It is made on [videoWorker]. */
private class MediaPlayerEngine(private val surface: Surface) : VideoEngine {
    private val player = MediaPlayer()

    override fun open(file: File, listener: VideoEngine.Listener) {
        // Silent before there is anything to play. A MediaPlayer asks for no audio focus.
        player.setVolume(0f, 0f)
        player.setSurface(surface)
        player.setDataSource(file.path)
        player.setOnPreparedListener { listener.prepared(it.duration.toLong()) }
        player.setOnCompletionListener { listener.completed() }
        player.setOnErrorListener { _, _, _ ->
            listener.failed()
            true
        }
        player.prepareAsync()
    }

    override fun seek(millis: Long) = player.seekTo(millis, MediaPlayer.SEEK_CLOSEST)

    override fun start() = player.start()

    override fun pause() = player.pause()

    override fun release() = player.release()
}
