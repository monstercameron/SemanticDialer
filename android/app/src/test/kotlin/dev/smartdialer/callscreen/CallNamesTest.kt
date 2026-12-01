package dev.smartdialer.callscreen

import dev.smartdialer.domain.lists.ImportedListId
import dev.smartdialer.domain.lists.ListMatch
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.ReplySettings
import dev.smartdialer.platform.telecom.screening.CallSignals
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

/** The names that call notifications show. */
@OptIn(ExperimentalCoroutinesApi::class)
class CallNamesTest {
    private var found = 0
    private val asked = mutableListOf<String>()
    private var answer: (String) -> String? = { "Alice Testman".takeIf { _ -> it == "5550101" } }

    private fun TestScope.names() = CallNames(
        lookup = { number: PhoneNumber ->
            asked += number.raw
            delay(100)
            answer(number.raw)
        },
        scope = backgroundScope,
        found = { found++ },
    )

    @Test
    fun theNumberStandsInUntilTheNameArrives() = runTest {
        val names = names()

        assertNull(names.nameOf("5550101"))
        assertNull(names.nameOf("5550101"))
        advanceUntilIdle()
        testScheduler.advanceTimeBy(200)

        assertEquals("Alice Testman", names.nameOf("5550101"))
        assertEquals(1, found)
        assertEquals(listOf("5550101"), asked)
    }

    @Test
    fun nobodyAndNoPermissionLeaveTheNumber() = runTest {
        val names = names()
        names.nameOf("5550102")
        testScheduler.advanceTimeBy(200)
        answer = { throw SecurityException("no access") }
        names.nameOf("5550103")
        testScheduler.advanceTimeBy(200)

        assertNull(names.nameOf("5550102"))
        assertNull(names.nameOf("5550103"))
        assertEquals(0, found)
    }

    @Test
    fun theNextCallsReadTheContactsAgain() = runTest {
        val names = names()
        names.nameOf("5550101")
        testScheduler.advanceTimeBy(200)
        names.clear()
        answer = { null }

        assertNull(names.nameOf("5550101"))
        testScheduler.advanceTimeBy(200)

        assertNull(names.nameOf("5550101"))
        assertEquals(2, asked.size)
    }

    @Test
    fun aRegisteredNumberIsToldToTheCallScreenAndIsNoSpam() {
        val match = ListMatch(ImportedListId(2), "registry.csv", Instant.EPOCH, label = null, byPrefix = false)

        val shown = callerSignals(CallSignals(doNotCall = match))

        assertEquals("registry.csv", shown.registrySource)
        assertEquals(false, shown.likelySpam)
        assertNull(shown.spamSource)
        assertNull(callerSignals(CallSignals()).registrySource)
    }

    @Test
    fun emptyRepliesAreNotOffered() {
        assertEquals(listOf("Soon"), replyTexts(ReplySettings(listOf("", "Soon", "  "))))
        assertEquals(emptyList<String>(), replyTexts(ReplySettings()))
    }
}
