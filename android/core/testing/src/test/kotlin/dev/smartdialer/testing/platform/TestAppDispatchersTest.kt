package dev.smartdialer.testing.platform

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test
import kotlin.coroutines.ContinuationInterceptor

@OptIn(ExperimentalCoroutinesApi::class)
class TestAppDispatchersTest {
    @Test
    fun theThreeDispatchersAreSeparate() {
        val dispatchers = testAppDispatchers()

        assertNotSame(dispatchers.main, dispatchers.io)
        assertNotSame(dispatchers.io, dispatchers.compute)
        assertNotSame(dispatchers.main, dispatchers.compute)
    }

    @Test
    fun workRunsOnTheAskedDispatcherInVirtualTime() = runTest {
        val dispatchers = testAppDispatchers(testScheduler)

        for (dispatcher in listOf(dispatchers.main, dispatchers.io, dispatchers.compute)) {
            withContext(dispatcher) {
                assertSame(dispatcher, currentCoroutineContext()[ContinuationInterceptor])
                delay(1_000)
            }
        }

        assertEquals(3_000, currentTime)
    }

    @Test
    fun workWaitsUntilTheTestRunsTheScheduler() = runTest {
        val dispatchers = testAppDispatchers(testScheduler)
        var done = false

        launch(dispatchers.io) { done = true }
        assertEquals(false, done)
        runCurrent()

        assertEquals(true, done)
    }
}
