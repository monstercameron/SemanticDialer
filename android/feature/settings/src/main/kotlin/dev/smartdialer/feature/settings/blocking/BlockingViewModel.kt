package dev.smartdialer.feature.settings.blocking

import dev.smartdialer.domain.data.RuleRepository
import dev.smartdialer.domain.data.samePhone
import dev.smartdialer.feature.settings.common.SettingsViewModel
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.CallRule
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RuleId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onEach

/** Whether typed text can be added to the blocked numbers. */
internal enum class NumberProblem { Empty, NotANumber, AlreadyBlocked }

private val blockable = Regex("\\+?[0-9]{2,}")

/** Why [text] cannot be blocked beside the numbers in [blocked], or null when it can. */
internal fun numberProblem(text: String, blocked: List<PhoneNumber>): NumberProblem? {
    val number = PhoneNumber(text.trim())
    return when {
        number.raw.isEmpty() -> NumberProblem.Empty
        !blockable.matches(number.normalized().raw) -> NumberProblem.NotANumber
        blocked.any { samePhone(it, number) } -> NumberProblem.AlreadyBlocked
        else -> null
    }
}

/**
 * These rules in the order of [order]. A rule [order] does not name, such as one added meanwhile,
 * stays after the named ones; a name without a rule is ignored.
 */
internal fun List<CallRule>.inOrder(order: List<RuleId>): List<CallRule> {
    val places = order.withIndex().associate { (index, id) -> id to index }
    return sortedBy { places[it.id] ?: order.size }
}

/** The blocking choices, or null until they are read. */
internal data class BlockingState(val config: BlockingConfig? = null, val unreadable: Boolean = false)

internal class BlockingViewModel(private val rules: RuleRepository) : SettingsViewModel() {
    /** An order that was asked for and has not come back from the repository yet. */
    private val pending = MutableStateFlow<List<RuleId>?>(null)

    private val saved = rules.rules().onEach { config ->
        val order = pending.value ?: return@onEach
        val ids = config.rules.map { it.id }
        if (ids == config.rules.inOrder(order).map { it.id }) pending.compareAndSet(order, null)
    }

    val state: StateFlow<BlockingState> = combine(saved, pending) { config, order ->
        val shown = if (order == null) config else config.copy(rules = config.rules.inOrder(order))
        BlockingState(shown)
    }.catch { emit(BlockingState(unreadable = true)) }.asState(BlockingState())

    fun setWarnSpam(on: Boolean) = change { it.copy(warnSpam = on) }

    fun setBlockSpam(on: Boolean) = change { it.copy(blockSpam = on) }

    fun setBlockHidden(on: Boolean) = change { it.copy(blockHidden = on) }

    /** Checks the rules in this order from now on. */
    fun reorder(order: List<RuleId>) {
        pending.value = order
        save(onFailure = { pending.compareAndSet(order, null) }) {
            rules.update { it.copy(rules = it.rules.inOrder(order)) }
        }
    }

    /** Moves one rule [by] places, up when negative. Does nothing past either end. */
    fun move(id: RuleId, by: Int) {
        val shown = state.value.config?.rules?.map { it.id } ?: return
        val order = pending.value ?: shown
        val from = order.indexOf(id)
        val to = from + by
        if (from < 0 || to !in order.indices) return
        reorder(order.toMutableList().apply { add(to, removeAt(from)) })
    }

    fun unblock(number: PhoneNumber) = change { it.copy(blockedNumbers = it.blockedNumbers - number) }

    /** Blocks the number written in [text], unless [numberProblem] says why not. */
    fun block(text: String) {
        val number = PhoneNumber(text.trim())
        change {
            if (numberProblem(number.raw, it.blockedNumbers) != null) {
                it
            } else {
                it.copy(blockedNumbers = it.blockedNumbers + number)
            }
        }
    }

    private fun change(change: (BlockingConfig) -> BlockingConfig) = save { rules.update(change) }
}
