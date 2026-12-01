package dev.smartdialer.ui.a11y

import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.tween
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionTest {
    @Test
    fun onlyAScaleOfZeroMeansRemoved() {
        assertTrue(animationsRemoved(0f))
        assertFalse(animationsRemoved(0.5f))
        assertFalse(animationsRemoved(1f))
    }

    @Test
    fun jumpsToTheEndOnlyWhenRemoved() {
        val spec = tween<Float>(300)
        assertSame(spec, spec.orSnap(animationsRemoved = false))
        assertTrue(spec.orSnap(animationsRemoved = true) is SnapSpec<Float>)
    }
}
