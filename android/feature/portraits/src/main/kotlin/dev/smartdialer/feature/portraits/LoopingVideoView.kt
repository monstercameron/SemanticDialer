package dev.smartdialer.feature.portraits

import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import java.io.File
import java.io.IOException

/**
 * A silent video that loops from a chosen moment, drawn where [place] says. The player exists only
 * while the view has a surface, and rests while the view cannot be seen. It never takes audio
 * focus, so a ringtone is not disturbed.
 */
internal class LoopingVideoView(context: Context) :
    TextureView(context),
    TextureView.SurfaceTextureListener {
    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var source: File? = null
    private var startMillis = 0L
    private var prepared = false
    private var playing = false
    private var seen = true
    private var placement: Placement? = null

    /** The video cannot be played. */
    var onFailure: () -> Unit = {}

    init {
        isOpaque = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        surfaceTextureListener = this
    }

    fun show(file: File, fromMillis: Long) {
        if (file != source) {
            release()
            source = file
            startMillis = fromMillis
            open()
        } else if (fromMillis != startMillis) {
            startMillis = fromMillis
            if (prepared) rewind()
        }
    }

    fun setPlaying(on: Boolean) {
        playing = on
        follow()
    }

    fun place(at: Placement) {
        placement = at
        applyPlacement()
    }

    /** Frees the player. The next [show] makes a new one. */
    fun release() {
        prepared = false
        player?.release()
        player = null
        surface?.release()
        surface = null
        source = null
    }

    private fun open() {
        val file = source ?: return
        val texture = surfaceTexture ?: return
        if (player != null) return
        val next = MediaPlayer()
        player = next
        try {
            val target = Surface(texture)
            surface = target
            next.setSurface(target)
            next.setDataSource(file.path)
            next.setVolume(0f, 0f)
            next.setOnPreparedListener {
                prepared = true
                rewind()
            }
            next.setOnCompletionListener { rewind() }
            next.setOnErrorListener { _, _, _ ->
                fail()
                true
            }
            next.prepareAsync()
        } catch (_: IOException) {
            fail()
        } catch (_: IllegalStateException) {
            fail()
        } catch (_: IllegalArgumentException) {
            fail()
        }
    }

    private fun fail() {
        release()
        onFailure()
    }

    private fun rewind() {
        player?.seekTo(startMillis, MediaPlayer.SEEK_CLOSEST)
        follow()
    }

    private fun follow() {
        val ready = player?.takeIf { prepared } ?: return
        if (playing && seen) {
            ready.start()
        } else if (ready.isPlaying) {
            ready.pause()
        }
    }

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
        seen = isVisible
        follow()
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        applyPlacement()
        open()
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = applyPlacement()

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        // The file is kept, so that the video starts again if the view comes back.
        val file = source
        release()
        source = file
        return true
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
}
