package dev.smartdialer.feature.settings.rule

import dev.smartdialer.feature.settings.MainDispatcherRule
import dev.smartdialer.feature.settings.call
import dev.smartdialer.feature.settings.watch
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.CallRule
import dev.smartdialer.model.RuleAction
import dev.smartdialer.model.RuleId
import dev.smartdialer.model.RuleMatch
import dev.smartdialer.testing.SequentialIds
import dev.smartdialer.testing.data.FakeCallLogRepository
import dev.smartdialer.testing.data.FakeContactRepository
import dev.smartdialer.testing.data.FakeRuleRepository
import dev.smartdialer.testing.platform.TestTimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.Locale

class RuleViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val rules = FakeRuleRepository()
    private val contacts = FakeContactRepository()
    private val callLog = FakeCallLogRepository(contacts)
    private val readable = MutableStateFlow(true)
    private val first = CallRule(RuleId("a"), RuleMatch.NotInContacts, RuleAction.Block)
    private val second = CallRule(RuleId("b"), RuleMatch.Prefix("+44"), RuleAction.Silence)

    private fun TestScope.model(id: RuleId? = null): RuleViewModel {
        val model = RuleViewModel(
            ruleId = id,
            rules = rules,
            callLog = callLog,
            counter = MatchCounter(contacts, home = null),
            countries = Countries(Locale.US),
            ids = SequentialIds(),
            time = TestTimeSource(testScheduler),
            historyReadable = readable,
            compute = Dispatchers.Main,
        )
        watch(model.state)
        model.open()
        return model
    }

    private suspend fun saved() = rules.rules().first().rules

    @Test
    fun aNewRuleGoesToTheEnd() = runTest {
        rules.save(BlockingConfig(rules = listOf(first)))
        val model = model()
        assertEquals(RuleDraft(), model.state.value.draft)

        model.change { it.copy(prefix = "+33", action = RuleAction.Screen) }
        model.save()

        assertEquals(2, saved().size)
        assertEquals(RuleMatch.Prefix("+33"), saved().last().match)
        assertNotEquals(first.id, saved().last().id)
        assertTrue(model.state.value.finished)
    }

    @Test
    fun aChangedRuleStaysWhereItWas() = runTest {
        rules.save(BlockingConfig(rules = listOf(first, second)))
        val model = model(first.id)

        model.change { it.copy(action = RuleAction.Allow) }
        model.save()

        assertEquals(listOf(first.copy(action = RuleAction.Allow), second), saved())
    }

    @Test
    fun anInvalidRuleIsNotSaved() = runTest {
        val model = model()
        model.change { it.copy(prefix = "x") }

        model.save()

        assertEquals(RuleProblem.PrefixNotANumber, model.state.value.problem)
        assertEquals(MatchPreview.None, model.state.value.preview)
        assertEquals(emptyList<CallRule>(), saved())
    }

    @Test
    fun aRuleCanBeDeleted() = runTest {
        rules.save(BlockingConfig(rules = listOf(first, second)))
        val model = model(first.id)

        model.delete()

        assertEquals(listOf(second), saved())
        assertTrue(model.state.value.finished)
    }

    @Test
    fun aRuleThatIsGoneIsNotReplacedByAnother() = runTest {
        rules.save(BlockingConfig(rules = listOf(first)))
        val model = model(RuleId("gone"))

        assertTrue(model.state.value.missing)
        assertNull(model.state.value.draft)
    }

    @Test
    fun whatWasTypedIsForgottenOnDiscard() = runTest {
        val model = model()
        model.change { it.copy(prefix = "+33") }

        model.discard()
        assertNull(model.state.value.draft)
        model.open()

        assertEquals(RuleDraft(), model.state.value.draft)
    }

    @Test
    fun theCountComesFromTheCallHistoryAndFollowsIt() = runTest {
        val time = TestTimeSource(testScheduler)
        callLog.put(call("1", "+1 900 555 0100", time.now().minusSeconds(60)))
        val model = model()
        assertEquals(MatchPreview.Counted(1), model.state.value.preview)

        callLog.put(call("2", "+1 900 555 0101", time.now().minusSeconds(30)))
        assertEquals(MatchPreview.Counted(2), model.state.value.preview)

        model.change { it.copy(prefix = "+44") }
        assertEquals(MatchPreview.Counted(0), model.state.value.preview)
    }

    @Test
    fun withoutTheCallHistoryThereIsNoCount() = runTest {
        readable.value = false
        val model = model()

        assertEquals(MatchPreview.Unavailable, model.state.value.preview)
    }
}
