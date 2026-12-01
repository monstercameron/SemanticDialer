package dev.smartdialer.feature.everyday

import dev.smartdialer.domain.data.CallLogRepository
import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.PersonPrefsRepository
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.testing.data.FakeRepositories
import dev.smartdialer.testing.platform.TestTimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description

/** Puts the main thread, where ViewModels work, on virtual time. */
@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule : TestWatcher() {
    val dispatcher = StandardTestDispatcher()

    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)

    override fun finished(description: Description) = Dispatchers.resetMain()

    fun run(test: suspend TestScope.() -> Unit) = runTest(dispatcher) { test() }

    fun time() = TestTimeSource(dispatcher.scheduler, start = NOW)
}

/**
 * Watches [state] as a page does, and gives what it holds once the work due now is done. Time is
 * only moved on by a little, because the day's clock never finishes.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun <T> TestScope.watch(state: StateFlow<T>): () -> T {
    backgroundScope.launch { state.collect {} }
    return {
        advanceTimeBy(SEARCH_PAUSE_MILLIS + 1)
        runCurrent()
        state.value
    }
}

/** The events a ViewModel has sent so far. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun TestScope.events(model: PageViewModel): () -> List<PageEvent> {
    val seen = mutableListOf<PageEvent>()
    backgroundScope.launch { model.events.collect(seen::add) }
    return {
        runCurrent()
        seen.toList()
    }
}

/** The fakes' bundle with some repositories replaced. */
fun FakeRepositories.with(
    contacts: ContactRepository = this.contacts,
    callLog: CallLogRepository = this.callLog,
    personPrefs: PersonPrefsRepository = this.personPrefs,
) = Repositories(
    origin = origin,
    contacts = contacts,
    callLog = callLog,
    notes = notes,
    transcripts = transcripts,
    recordings = recordings,
    messages = messages,
    personPrefs = personPrefs,
    rules = rules,
    places = places,
    portraits = portraits,
    sounds = sounds,
    settings = repositories.settings,
)
