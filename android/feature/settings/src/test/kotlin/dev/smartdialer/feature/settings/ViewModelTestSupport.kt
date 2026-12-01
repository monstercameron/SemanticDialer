package dev.smartdialer.feature.settings

import dev.smartdialer.domain.data.SettingsStore
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.Contact
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonNumber
import dev.smartdialer.model.PhoneNumber
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import java.time.Instant

/** Runs `viewModelScope` on a test dispatcher, whose virtual time `runTest` shares. */
@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(private val dispatcher: TestDispatcher = UnconfinedTestDispatcher()) : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)

    override fun finished(description: Description) = Dispatchers.resetMain()
}

/** Watches page state from now to the end of the test, as a page on screen does. */
@OptIn(ExperimentalCoroutinesApi::class)
fun TestScope.watch(vararg states: StateFlow<*>) {
    val now = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))
    states.forEach { it.launchIn(now) }
}

/** A store that cannot keep anything, like the real one before there is storage. */
class FailingStore<T : Any>(initial: T) : SettingsStore<T> {
    override val value: StateFlow<T> = MutableStateFlow(initial)

    override suspend fun update(change: (T) -> T) = throw UnsupportedOperationException("Not kept.")
}

fun call(id: String, number: String?, at: Instant, kind: CallKind = CallKind.Incoming) = CallEntry(
    CallId(id),
    number?.let { Party.Known(PhoneNumber(it)) } ?: Party.Hidden,
    kind,
    at,
)

fun contact(name: String, number: String) = Contact(PersonId(name), name, listOf(PersonNumber(PhoneNumber(number))))
