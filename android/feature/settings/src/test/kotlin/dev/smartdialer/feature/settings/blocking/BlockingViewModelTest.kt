package dev.smartdialer.feature.settings.blocking

import dev.smartdialer.domain.data.RuleRepository
import dev.smartdialer.feature.settings.MainDispatcherRule
import dev.smartdialer.feature.settings.watch
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.CallRule
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RuleAction
import dev.smartdialer.model.RuleId
import dev.smartdialer.model.RuleMatch
import dev.smartdialer.testing.data.FakeRuleRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class BlockingViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val rules = FakeRuleRepository()
    private fun rule(id: String) = CallRule(RuleId(id), RuleMatch.NotInContacts, RuleAction.Block)
    private val three = listOf(rule("a"), rule("b"), rule("c"))

    private fun TestScope.model(repository: RuleRepository = rules) =
        BlockingViewModel(repository).also { watch(it.state) }

    private suspend fun saved() = rules.rules().first()
    private suspend fun order() = saved().rules.map { it.id.value }
    private fun BlockingViewModel.shownOrder() = state.value.config?.rules?.map { it.id.value }

    @Test
    fun theSwitchesAreSaved() = runTest {
        val model = model()
        model.setWarnSpam(false)
        model.setBlockSpam(false)
        model.setBlockHidden(true)

        assertEquals(BlockingConfig(warnSpam = false, blockSpam = false, blockHidden = true), saved())
        assertEquals(saved(), model.state.value.config)
    }

    @Test
    fun aRuleMovesOneStepAndStopsAtTheEnds() = runTest {
        rules.save(BlockingConfig(rules = three))
        val model = model()

        model.move(RuleId("c"), -1)
        assertEquals(listOf("a", "c", "b"), order())
        assertEquals(listOf("a", "c", "b"), model.shownOrder())

        model.move(RuleId("a"), -1)
        model.move(RuleId("b"), 1)
        model.move(RuleId("gone"), 1)
        assertEquals(listOf("a", "c", "b"), order())
    }

    @Test
    fun aDraggedOrderIsSaved() = runTest {
        rules.save(BlockingConfig(rules = three))
        val model = model()

        model.reorder(listOf("b", "c", "a").map(::RuleId))

        assertEquals(listOf("b", "c", "a"), order())
    }

    @Test
    fun aRuleAddedMeanwhileStaysAfterTheOrderedOnes() {
        val ordered = (three + rule("new")).inOrder(listOf(RuleId("c"), RuleId("b"), RuleId("a")))
        assertEquals(listOf("c", "b", "a", "new"), ordered.map { it.id.value })
    }

    @Test
    fun anOrderThatCannotBeSavedIsTakenBack() = runTest {
        rules.save(BlockingConfig(rules = three))
        val failing = object : RuleRepository by rules {
            override suspend fun update(change: (BlockingConfig) -> BlockingConfig) =
                throw UnsupportedOperationException()
        }
        val model = model(failing)

        model.move(RuleId("c"), -1)

        assertEquals(listOf("a", "b", "c"), model.shownOrder())
        assertTrue(model.saveFailed.value)
    }

    @Test
    fun numbersAreBlockedOnceAndUnblocked() = runTest {
        val model = model()

        model.block(" (212) 555-0199 ")
        model.block("212 555 0199")
        model.block("hello")
        assertEquals(listOf(PhoneNumber("(212) 555-0199")), saved().blockedNumbers)

        model.unblock(PhoneNumber("(212) 555-0199"))
        assertEquals(emptyList<PhoneNumber>(), saved().blockedNumbers)
        assertFalse(model.saveFailed.value)
    }

    @Test
    fun onlyNumbersNotYetBlockedCanBeBlocked() {
        val blocked = listOf(PhoneNumber("2125550199"))
        assertEquals(NumberProblem.Empty, numberProblem("  ", blocked))
        assertEquals(NumberProblem.NotANumber, numberProblem("*67", blocked))
        assertEquals(NumberProblem.NotANumber, numberProblem("5", blocked))
        assertEquals(NumberProblem.AlreadyBlocked, numberProblem("(212) 555-0199", blocked))
        assertNull(numberProblem("+44 20 7946 0000", blocked))
    }
}
