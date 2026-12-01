// What a video call is connected to. Plain code, so it is tested without a phone or a camera.

package dev.smartdialer.phone

/** The parts of a call's video connection that showing it needs. [S] is a surface to draw on. */
internal interface VideoLine<S : Any> {
    /** Sends the picture of the camera [id], or none when null. */
    fun camera(id: String?)

    /** Where the camera's own picture is drawn. */
    fun preview(surface: S?)

    /** Where the other person's picture is drawn. */
    fun display(surface: S?)
}

/**
 * Connects one video call to the screen, and lets go of all of it when closed. The camera is only
 * ever turned on once the user has allowed it.
 */
internal class VideoFeed<S : Any>(private val line: VideoLine<S>, private val frontCamera: () -> String?) {
    private var sending = false
    private var closed = false

    fun cameraAllowed(allowed: Boolean) {
        if (closed || allowed == sending) return
        val camera = if (allowed) frontCamera() ?: return else null
        sending = allowed
        line.camera(camera)
    }

    fun showOwn(surface: S?) {
        if (!closed) line.preview(surface)
    }

    fun showTheirs(surface: S?) {
        if (!closed) line.display(surface)
    }

    fun close() {
        if (closed) return
        closed = true
        if (sending) line.camera(null)
        line.preview(null)
        line.display(null)
    }
}

/**
 * The video state to answer the other side's request to change it with: what they ask for may be
 * taken away from the call, but nothing the call does not have now is added without the user asking.
 */
internal fun answerToVideoRequest(requested: Int, current: Int): Int = requested and current
