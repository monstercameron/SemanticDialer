package dev.smartdialer.testing.platform

import dev.smartdialer.domain.platform.AppDispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler

/**
 * Three separate dispatchers that share the virtual time of [scheduler]. In `runTest`, pass
 * `testScheduler`. Work waits in a queue until the test runs the scheduler.
 */
fun testAppDispatchers(scheduler: TestCoroutineScheduler = TestCoroutineScheduler()): AppDispatchers = AppDispatchers(
    main = StandardTestDispatcher(scheduler, "main"),
    io = StandardTestDispatcher(scheduler, "io"),
    compute = StandardTestDispatcher(scheduler, "compute"),
)
