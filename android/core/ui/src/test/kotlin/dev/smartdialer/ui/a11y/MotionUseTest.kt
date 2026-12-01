package dev.smartdialer.ui.a11y

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Reads the app's sources: every animation of shape, size or position honors "remove animations". */
class MotionUseTest {
    // Unit tests run in the module's directory.
    private val sources = File("../..").walkTopDown()
        .onEnter { it.name != "build" }
        .filter { it.isFile && it.extension == "kt" && "src/main/" in it.invariantSeparatorsPath }
        .toList()

    private val spatial = Regex("""\banimate(Dp|Float|Int|Offset|IntOffset|IntSize|Size|Rect)AsState\(""")

    @Test
    fun everyShapeSizeAndPositionAnimationSnapsWhenAnimationsAreRemoved() {
        assertTrue("No sources found", sources.size > 50)
        val moving = sources.flatMap { file ->
            val lines = file.readLines()
            lines.indices
                .filter { !lines[it].trimStart().startsWith("*") && spatial.containsMatchIn(lines[it]) }
                .filter { at -> lines.subList(at, minOf(at + CALL_LINES, lines.size)).none { "orSnap(" in it } }
                .map { "${file.name}:${it + 1}" }
        }
        assertEquals(emptyList<String>(), moving)
    }

    private companion object {
        /** The most lines one such call takes. */
        const val CALL_LINES = 10
    }
}
