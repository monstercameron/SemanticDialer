package dev.smartdialer.phone

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoFeedTest {
    private val log = mutableListOf<String>()

    private val line = object : VideoLine<String> {
        override fun camera(id: String?) {
            log += "camera $id"
        }

        override fun preview(surface: String?) {
            log += "own $surface"
        }

        override fun display(surface: String?) {
            log += "theirs $surface"
        }
    }

    @Test
    fun theCameraIsOnOnlyOnceAllowedAndEverythingIsLetGo() {
        val feed = VideoFeed(line) { "front" }
        feed.showTheirs("a")
        feed.cameraAllowed(false)
        feed.showOwn("b")
        feed.cameraAllowed(true)
        feed.cameraAllowed(true)
        feed.close()
        feed.close()
        feed.showOwn("late")
        feed.cameraAllowed(true)

        assertEquals(
            listOf("theirs a", "own b", "camera front", "camera null", "own null", "theirs null"),
            log,
        )
    }

    @Test
    fun aPhoneWithoutACameraSendsNone() {
        val feed = VideoFeed(line) { null }
        feed.cameraAllowed(true)
        feed.close()

        assertEquals(listOf("own null", "theirs null"), log)
    }

    @Test
    fun theOtherSideMayTakeVideoAwayButNeverAddIt() {
        // 0 is voice only; 3 is video both ways.
        assertEquals(0, answerToVideoRequest(requested = 0, current = 3))
        assertEquals(0, answerToVideoRequest(requested = 3, current = 0))
        assertEquals(2, answerToVideoRequest(requested = 3, current = 2))
    }
}
