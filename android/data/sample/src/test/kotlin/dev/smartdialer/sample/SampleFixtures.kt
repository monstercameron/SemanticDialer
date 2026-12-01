package dev.smartdialer.sample

import dev.smartdialer.testing.platform.TestTimeSource
import dev.smartdialer.ui.data.AppState
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope

/** An AppState without sample content. Its call records cannot be removed. */
internal fun emptyApp() = AppState().apply {
    places.places.clear()
    places.hereId = null
    settings.rules.clear()
    settings.blocked.clear()
    settings.recordSelected.clear()
}

/** Repositories over [app], with the sample seed unless another is given, on virtual time. */
internal fun TestScope.sample(app: AppState = AppState(), seed: SampleSeed? = null): SampleRepositories {
    val time = TestTimeSource(testScheduler)
    return SampleRepositories(app, time, StandardTestDispatcher(testScheduler), seed ?: sampleSeed(time))
}
