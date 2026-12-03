// Independent on-device summary labeler powered by Jev-Style-2B.
// Does NOT wait for charging and is NOT coupled to the AfterCallWork summary queue: as soon as any
// call recording or voicemail has a compact summary, this labels it immediately (when not in a call)
// and posts a high-priority Urgent notification if non-spam Urgent is detected.

package dev.smartdialer.aftercall

import dev.smartdialer.domain.labels.SummaryLabels
import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.domain.speech.SummaryClassifier
import dev.smartdialer.domain.voicemail.SavedVoicemailSummary
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallNotes
import dev.smartdialer.model.CustomLabel
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.SummaryLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.security.MessageDigest

private const val INTERRUPTED_RETRY_MILLIS = 2_000L

internal class SummaryLabeler(
    private val store: SummaryLabelStore,
    private val classifier: () -> SummaryClassifier,
    private val voicemailSummaries: StateFlow<Map<MessageId, SavedVoicemailSummary>>,
    private val callNotes: () -> Flow<List<CallNotes>>,
    private val callActive: StateFlow<Boolean>,
    private val notifyUrgentCall: (CallId, String) -> Unit,
    private val notifyUrgentMessage: (MessageId, String) -> Unit,
    scope: CoroutineScope,
    /** Enqueues a System-2 (Gemma) refinement job when System-1 (Jev) is uncertain. */
    private val queueRefinement: (String) -> Unit = {},
    /** Persistent user-defined custom labels (capped at MAX_CUSTOM_LABELS). */
    private val customLabelStore: CustomLabelStore = CustomLabelStore(
        object : JobFile {
            override fun read(): String? = null
            override fun write(text: String) {}
        },
    ),
) : SummaryLabels {
    private val signals = Channel<Unit>(Channel.CONFLATED)

    @Volatile
    private var latestCalls: List<CallNotes> = emptyList()

    override val customLabels: StateFlow<List<CustomLabel>>
        get() = customLabelStore.labels

    override val callLabels: StateFlow<Map<CallId, Set<SummaryLabel>>> = store.entries
        .map { all ->
            buildMap {
                for ((key, entry) in all) {
                    val id = SummaryLabelStore.callIdFromKey(key) ?: continue
                    if (entry.labels.isNotEmpty()) put(id, entry.labels)
                }
            }
        }
        .stateIn(scope, SharingStarted.Eagerly, emptyMap())

    override val messageLabels: StateFlow<Map<MessageId, Set<SummaryLabel>>> = store.entries
        .map { all ->
            buildMap {
                for ((key, entry) in all) {
                    val id = SummaryLabelStore.messageIdFromKey(key) ?: continue
                    if (entry.labels.isNotEmpty()) put(id, entry.labels)
                }
            }
        }
        .stateIn(scope, SharingStarted.Eagerly, emptyMap())

    override val callCustomLabels: StateFlow<Map<CallId, Set<String>>> = store.entries
        .map { all ->
            buildMap {
                for ((key, entry) in all) {
                    val id = SummaryLabelStore.callIdFromKey(key) ?: continue
                    if (entry.customLabelIds.isNotEmpty()) put(id, entry.customLabelIds)
                }
            }
        }
        .stateIn(scope, SharingStarted.Eagerly, emptyMap())

    override val messageCustomLabels: StateFlow<Map<MessageId, Set<String>>> = store.entries
        .map { all ->
            buildMap {
                for ((key, entry) in all) {
                    val id = SummaryLabelStore.messageIdFromKey(key) ?: continue
                    if (entry.customLabelIds.isNotEmpty()) put(id, entry.customLabelIds)
                }
            }
        }
        .stateIn(scope, SharingStarted.Eagerly, emptyMap())

    override fun setCallLabels(call: CallId, labels: Set<SummaryLabel>) {
        val existingCustom = store.findCall(call)?.customLabelIds.orEmpty()
        store.setManual(SummaryLabelStore.callKey(call), labels, existingCustom)
    }

    override fun setCallLabels(call: CallId, labels: Set<SummaryLabel>, customIds: Set<String>) {
        store.setManual(SummaryLabelStore.callKey(call), labels, customIds)
    }

    override fun setMessageLabels(message: MessageId, labels: Set<SummaryLabel>) {
        val existingCustom = store.findMessage(message)?.customLabelIds.orEmpty()
        store.setManual(SummaryLabelStore.messageKey(message), labels, existingCustom)
    }

    override fun setMessageLabels(message: MessageId, labels: Set<SummaryLabel>, customIds: Set<String>) {
        store.setManual(SummaryLabelStore.messageKey(message), labels, customIds)
    }

    override fun addCustomLabel(name: String, description: String): Boolean {
        val added = customLabelStore.add(name, description)
        if (added) kick()
        return added
    }

    override fun removeCustomLabel(id: String) {
        customLabelStore.remove(id)
        store.removeCustomLabelId(id)
        kick()
    }

    fun kick() {
        signals.trySend(Unit)
    }

    suspend fun run(): Unit = coroutineScope {
        launch {
            voicemailSummaries.collect { kick() }
        }
        launch {
            customLabelStore.labels.collect { kick() }
        }
        launch {
            callNotes()
                .catch { }
                .collect { notes ->
                    latestCalls = notes
                    kick()
                }
        }
        kick()
        for (signal in signals) {
            labelPending()
        }
    }

    private sealed interface Target {
        val key: String
        val summaryText: String
        val headline: String
        val hash: String

        data class Call(
            val id: CallId,
            override val key: String,
            override val summaryText: String,
            override val headline: String,
            override val hash: String,
        ) : Target

        data class Message(
            val id: MessageId,
            override val key: String,
            override val summaryText: String,
            override val headline: String,
            override val hash: String,
        ) : Target
    }

    private suspend fun labelPending() {
        val engine = classifier()
        if (!engine.isInstalled()) return
        val activeCustom = customLabelStore.labels.value
        val pending = collectPending(activeCustom)
        if (pending.isEmpty()) return

        for (target in pending) {
            callActive.first { !it }
            val existing = store.entries.value[target.key]
            if (existing?.manual == true || existing?.summaryHash == target.hash) continue
            try {
                val decision = engine.classifyWithConfidence(target.summaryText, activeCustom)
                if (decision.uncertain) {
                    // Save provisional labels, hold back any Urgent alert, and defer to Gemma.
                    store.saveGenerated(
                        key = target.key,
                        labels = decision.labels,
                        summaryHash = target.hash,
                        urgentNotified = false,
                        customLabelIds = decision.customLabelIds,
                    )
                    queueRefinement(target.key)
                } else {
                    val shouldNotify = SummaryLabel.Urgent in decision.labels && existing?.urgentNotified != true
                    store.saveGenerated(
                        key = target.key,
                        labels = decision.labels,
                        summaryHash = target.hash,
                        urgentNotified = shouldNotify,
                        customLabelIds = decision.customLabelIds,
                    )
                    if (shouldNotify) {
                        when (target) {
                            is Target.Call -> notifyUrgentCall(target.id, target.headline)
                            is Target.Message -> notifyUrgentMessage(target.id, target.headline)
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failed: EngineException) {
                when (failed.problem) {
                    EngineProblem.Interrupted -> {
                        delay(INTERRUPTED_RETRY_MILLIS)
                        kick()
                        return
                    }
                    else -> return
                }
            } catch (_: Exception) {
                // Skip this item for now without blocking others.
            }
        }
    }

    private fun collectPending(activeCustom: List<CustomLabel>): List<Target> {
        val stored = store.entries.value
        val out = mutableListOf<Target>()

        for ((id, vm) in voicemailSummaries.value) {
            val text = formatSummaryText(vm.points, vm.todos.map { it.text }) ?: continue
            val key = SummaryLabelStore.messageKey(id)
            val hash = summaryTextHash(text, activeCustom)
            val existing = stored[key]
            if (existing?.manual == true || existing?.summaryHash == hash) continue
            val headline = vm.points.firstOrNull() ?: vm.todos.firstOrNull()?.text.orEmpty()
            out += Target.Message(id, key, text, headline, hash)
        }

        for (note in latestCalls) {
            val text = formatSummaryText(note.summary, note.nextSteps.map { it.text }) ?: continue
            val key = SummaryLabelStore.callKey(note.id)
            val hash = summaryTextHash(text, activeCustom)
            val existing = stored[key]
            if (existing?.manual == true || existing?.summaryHash == hash) continue
            val headline = note.summary.firstOrNull() ?: note.nextSteps.firstOrNull()?.text.orEmpty()
            out += Target.Call(note.id, key, text, headline, hash)
        }

        return out
    }
}

internal fun formatSummaryText(points: List<String>, todos: List<String>): String? {
    val cleanPoints = points.map { it.trim() }.filter { it.isNotEmpty() }
    val cleanTodos = todos.map { it.trim() }.filter { it.isNotEmpty() }
    if (cleanPoints.isEmpty() && cleanTodos.isEmpty()) return null
    return buildString {
        if (cleanPoints.isNotEmpty()) {
            appendLine("Summary:")
            cleanPoints.forEach { appendLine("- $it") }
        }
        if (cleanTodos.isNotEmpty()) {
            appendLine("To-dos:")
            cleanTodos.forEach { appendLine("- $it") }
        }
    }.trim()
}

internal fun summaryTextHash(text: String, customLabels: List<CustomLabel> = emptyList()): String {
    val payload = if (customLabels.isEmpty()) {
        "v4:$text"
    } else {
        val sig = customLabels.joinToString("|") { "${it.id}=${it.name}:${it.description}" }
        "v4:$text|custom:$sig"
    }
    val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray())
    return digest.take(8).joinToString("") { "%02x".format(it.toInt() and 0xff) }
}
