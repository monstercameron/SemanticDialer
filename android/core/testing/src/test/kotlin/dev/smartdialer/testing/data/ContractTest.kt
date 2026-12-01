package dev.smartdialer.testing.data

import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ContractTest {
    private class Closing : AutoCloseable {
        var closed = false
        override fun close() {
            closed = true
        }
    }

    @Test
    fun namesEveryFailedCaseAndClosesEachHarness() {
        val made = mutableListOf<Closing>()
        val newHarness: suspend TestScope.() -> Closing = { Closing().also(made::add) }
        val contract = object : Contract<Closing>(newHarness) {
            init {
                case("first") { expect(false, "broken") }
                case("second") { }
                case("third") { expectEquals(1, 2) }
            }
        }

        val error = assertThrows(AssertionError::class.java) { contract.verify() }

        val message = error.message.orEmpty()
        assertTrue(message, message.startsWith("2 of 3"))
        assertTrue(message, "first" in message && "third" in message && "second" !in message)
        assertTrue(made.size == 3 && made.all { it.closed })
    }
}
