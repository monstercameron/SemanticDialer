/*
 * Contract tests: what every implementation of a repository must do. Each contract takes a
 * factory that makes a new, empty harness for each case. A JUnit test runs it with one call:
 *
 *     @Test fun notes() = NotesContract { NotesHarness(myNotes, myTranscripts) }.verify()
 *
 * A harness that is AutoCloseable is closed after its case. Harness functions that add data
 * return it as stored, because a real implementation may give it its own ids.
 */
package dev.smartdialer.testing.data

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

/** One behavior a contract checks. */
class ContractCase(val name: String, private val body: suspend TestScope.() -> Unit) {
    /** Runs the case with virtual time and throws when it fails. */
    fun run() {
        runTest { body() }
    }
}

/** The cases shared by every implementation of one contract. */
abstract class Contract<H : Any>(private val newHarness: suspend TestScope.() -> H) {
    private val registered = mutableListOf<ContractCase>()

    /** Every case, for a runner that reports them one by one. */
    val cases: List<ContractCase> get() = registered

    /** Adds a case that gets a new harness. */
    protected fun case(name: String, body: suspend TestScope.(H) -> Unit) {
        registered += ContractCase(name) {
            val harness = newHarness()
            try {
                body(harness)
            } finally {
                (harness as? AutoCloseable)?.close()
            }
        }
    }

    /** Runs every case, then throws one [AssertionError] that names all that failed. */
    fun verify() {
        val failures = registered.mapNotNull { case ->
            runCatching { case.run() }.exceptionOrNull()?.let { case.name to it }
        }
        if (failures.isEmpty()) return
        val list = failures.joinToString("\n") { (name, error) -> "- $name: $error" }
        throw AssertionError("${failures.size} of ${registered.size} contract cases failed:\n$list", failures[0].second)
    }
}

internal fun <T> expectEquals(expected: T, actual: T) {
    if (expected != actual) throw AssertionError("Expected <$expected> but was <$actual>")
}

internal fun expect(condition: Boolean, what: String) {
    if (!condition) throw AssertionError(what)
}

internal suspend inline fun <reified E : Throwable> expectThrows(action: suspend () -> Unit) {
    val thrown = try {
        action()
        null
    } catch (error: Throwable) {
        error
    }
    if (thrown !is E) throw AssertionError("Expected ${E::class.simpleName} but got $thrown")
}

/** Checks that something already collecting [flow] is told what [change] does. */
internal suspend fun <T> TestScope.expectUpdate(flow: Flow<T>, wanted: (T) -> Boolean, change: suspend () -> Unit) {
    expect(!wanted(flow.first()), "The value was already as wanted before the change")
    val seen = async(start = CoroutineStart.UNDISPATCHED) { flow.first { wanted(it) } }
    change()
    seen.await()
}
