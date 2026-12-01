package dev.smartdialer.feature.settings.rule

import androidx.lifecycle.viewModelScope
import dev.smartdialer.domain.data.CallFilter
import dev.smartdialer.domain.data.CallLogRepository
import dev.smartdialer.domain.data.RuleRepository
import dev.smartdialer.domain.platform.IdSource
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.feature.settings.common.SettingsViewModel
import dev.smartdialer.model.CallRule
import dev.smartdialer.model.RuleId
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The most calls read for the count. Thirty days of calls stay well under it. */
private const val HISTORY_LIMIT = 5_000

/** The id a rule is counted under before it has one of its own. */
private val draftId = RuleId("draft")

/** How many past calls the rule being written would have matched. */
internal sealed interface MatchPreview {
    /** There is no complete rule to count with. */
    data object None : MatchPreview

    data object Counting : MatchPreview

    data class Counted(val calls: Int) : MatchPreview

    /** The call history cannot be read. */
    data object Unavailable : MatchPreview
}

internal data class RuleEditorState(
    /** Null until the rule has been read, and when it is [missing]. */
    val draft: RuleDraft? = null,
    /** Whether a saved rule is being changed. */
    val existing: Boolean = false,
    /** The rule asked for is no longer there. */
    val missing: Boolean = false,
    val problem: RuleProblem? = null,
    val preview: MatchPreview = MatchPreview.None,
    /** The rule was saved or deleted, and the page can be left. */
    val finished: Boolean = false,
    /** Changes when the editor starts afresh, so that fields forget what they held. */
    val generation: Int = 0,
)

private data class Editing(
    val draft: RuleDraft? = null,
    val missing: Boolean = false,
    val finished: Boolean = false,
    val generation: Int = 0,
)

/**
 * Writes one rule: [ruleId], or a new one when null. [open] reads it, and [discard] forgets what
 * was typed, so that the next visit starts from what is saved.
 */
internal class RuleViewModel(
    private val ruleId: RuleId?,
    private val rules: RuleRepository,
    private val callLog: CallLogRepository,
    private val counter: MatchCounter,
    private val countries: Countries,
    private val ids: IdSource,
    private val time: TimeSource,
    /** Whether the call history may be read now. */
    private val historyReadable: Flow<Boolean>,
    private val compute: CoroutineDispatcher = Dispatchers.Default,
) : SettingsViewModel() {
    private val editing = MutableStateFlow(Editing())
    private var loading: Job? = null
    private var saving = false

    private val checked = editing.map { now -> now.draft?.check(ruleId ?: draftId, countries) }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val preview: Flow<MatchPreview> = combine(
        checked.map { (it as? RuleCheck.Valid)?.rule }.distinctUntilChanged(),
        historyReadable.distinctUntilChanged(),
        ::Pair,
    ).transformLatest { (rule, readable) ->
        when {
            rule == null -> emit(MatchPreview.None)

            !readable -> emit(MatchPreview.Unavailable)

            else -> {
                emit(MatchPreview.Counting)
                counts(rule).collect { emit(it) }
            }
        }
    }.onStart { emit(MatchPreview.None) }

    private fun counts(rule: CallRule): Flow<MatchPreview> = callLog.calls(CallFilter(), HISTORY_LIMIT)
        .map<_, MatchPreview> { MatchPreview.Counted(counter.count(rule, it, time.now(), time.zone())) }
        .flowOn(compute)
        .catch { emit(MatchPreview.Unavailable) }

    val state: StateFlow<RuleEditorState> = combine(editing, checked, preview) { now, check, preview ->
        RuleEditorState(
            draft = now.draft,
            existing = ruleId != null,
            missing = now.missing,
            problem = (check as? RuleCheck.Invalid)?.problem,
            preview = preview,
            finished = now.finished,
            generation = now.generation,
        )
    }.asState(RuleEditorState(existing = ruleId != null))

    /** Reads the rule into the editor, unless something is there already. */
    fun open() {
        val now = editing.value
        if (now.draft != null || now.missing || loading?.isActive == true) return
        if (ruleId == null) {
            editing.update { it.copy(draft = RuleDraft()) }
            return
        }
        loading = viewModelScope.launch {
            val rule = rules.rules().map { config -> config.rules.firstOrNull { it.id == ruleId } }
                .catch { emit(null) }
                .first()
            editing.update {
                if (rule == null) it.copy(missing = true) else it.copy(draft = draftOf(rule, countries))
            }
        }
    }

    fun change(change: (RuleDraft) -> RuleDraft) = editing.update { it.copy(draft = it.draft?.let(change)) }

    /** Saves the rule where it is in the list, or at the end when it is new. */
    fun save() {
        val draft = editing.value.draft ?: return
        if (draft.check(ruleId ?: draftId, countries) !is RuleCheck.Valid || saving) return
        val id = ruleId ?: RuleId(ids.newId())
        val rule = (draft.check(id, countries) as RuleCheck.Valid).rule
        finish {
            rules.update { config ->
                val known = config.rules.any { it.id == id }
                val next = if (known) config.rules.map { if (it.id == id) rule else it } else config.rules + rule
                config.copy(rules = next)
            }
        }
    }

    fun delete() {
        val id = ruleId ?: return
        if (saving) return
        finish { rules.update { config -> config.copy(rules = config.rules.filterNot { it.id == id }) } }
    }

    fun discard() {
        loading?.cancel()
        editing.update { Editing(generation = it.generation + 1) }
    }

    private fun finish(write: suspend () -> Unit) {
        saving = true
        save(
            onFailure = { saving = false },
            onSuccess = {
                saving = false
                editing.update { it.copy(finished = true) }
            },
            write = write,
        )
    }
}
