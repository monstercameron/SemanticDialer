// Persists Jev-Style-2B triage labels, summary hashes, manual overrides, and urgent-notification
// flags on disk so labels survive restarts and urgent alerts never double-fire.

package dev.smartdialer.aftercall

import dev.smartdialer.domain.speech.normalizeWithCustomLabels
import dev.smartdialer.model.CallId
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.SummaryLabel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException

private const val LABELS_HEADER = "smartdialer-summary-labels 1"
private const val SEP = "\t"
private const val CALL_PREFIX = "C:"
private const val MSG_PREFIX = "M:"

internal data class StoredLabelEntry(
    val labels: Set<SummaryLabel>,
    /** Hash of the summary text that produced [labels]; empty for manual-only entries. */
    val summaryHash: String = "",
    /** True when the user manually edited the labels (auto-labeling leaves it alone). */
    val manual: Boolean = false,
    /** True once an Urgent notification has been posted for this item. */
    val urgentNotified: Boolean = false,
    /** User-defined custom label ids assigned to this item. */
    val customLabelIds: Set<String> = emptySet(),
)

internal class SummaryLabelStore(private val file: JobFile) {
    private val current = MutableStateFlow(load())

    val entries: StateFlow<Map<String, StoredLabelEntry>> = current.asStateFlow()

    fun findCall(id: CallId): StoredLabelEntry? = current.value[callKey(id)]

    fun findMessage(id: MessageId): StoredLabelEntry? = current.value[messageKey(id)]

    @Synchronized
    fun saveGenerated(
        key: String,
        labels: Set<SummaryLabel>,
        summaryHash: String,
        urgentNotified: Boolean,
        customLabelIds: Set<String> = emptySet(),
    ) {
        val existing = current.value[key]
        if (existing?.manual == true) return
        val (normalizedBuiltIn, normalizedCustom) = normalizeWithCustomLabels(labels, customLabelIds)
        val next = StoredLabelEntry(
            labels = normalizedBuiltIn,
            summaryHash = summaryHash,
            manual = false,
            urgentNotified = existing?.urgentNotified == true || urgentNotified,
            customLabelIds = normalizedCustom,
        )
        saveMap(current.value + (key to next))
    }

    @Synchronized
    fun setManual(
        key: String,
        labels: Set<SummaryLabel>,
        customLabelIds: Set<String> = emptySet(),
    ) {
        val existing = current.value[key]
        val (normalizedBuiltIn, normalizedCustom) = normalizeWithCustomLabels(labels, customLabelIds)
        val next = StoredLabelEntry(
            labels = normalizedBuiltIn,
            summaryHash = existing?.summaryHash.orEmpty(),
            manual = true,
            urgentNotified = existing?.urgentNotified == true || SummaryLabel.Urgent in normalizedBuiltIn,
            customLabelIds = normalizedCustom,
        )
        saveMap(current.value + (key to next))
    }

    @Synchronized
    fun removeCustomLabelId(id: String) {
        var changed = false
        val updated = current.value.mapValues { (_, entry) ->
            if (id !in entry.customLabelIds) {
                entry
            } else {
                changed = true
                val remainingCustom = entry.customLabelIds - id
                val remainingBuiltIn = if (entry.labels.isEmpty() && remainingCustom.isEmpty()) {
                    setOf(SummaryLabel.Fyi)
                } else {
                    entry.labels
                }
                entry.copy(labels = remainingBuiltIn, customLabelIds = remainingCustom)
            }
        }
        if (changed) saveMap(updated)
    }

    @Synchronized
    fun markUrgentNotified(key: String) {
        val existing = current.value[key] ?: return
        if (existing.urgentNotified) return
        saveMap(current.value + (key to existing.copy(urgentNotified = true)))
    }

    private fun saveMap(next: Map<String, StoredLabelEntry>) {
        if (next == current.value) return
        try {
            file.write(serialize(next))
        } catch (_: IOException) {
            // Keep working in memory; labels can be recomputed after restart.
        }
        current.value = next
    }

    private fun load(): Map<String, StoredLabelEntry> {
        val lines = try {
            file.read()?.lines()?.filter { it.isNotEmpty() }.orEmpty()
        } catch (_: IOException) {
            emptyList()
        }
        if (lines.firstOrNull() != LABELS_HEADER) return emptyMap()
        val out = linkedMapOf<String, StoredLabelEntry>()
        for (line in lines.drop(1)) {
            val parts = line.split(SEP)
            if (parts.size < 5) continue
            val key = parts[0]
            val labels = parts[1].split(",")
                .filter { it.isNotEmpty() }
                .mapNotNull { runCatching { SummaryLabel.valueOf(it) }.getOrNull() }
                .toSet()
            val hash = parts[2]
            val manual = parts[3] == "1"
            val notified = parts[4] == "1"
            val customIds = parts.getOrNull(5)
                ?.split(",")
                ?.filter { it.isNotEmpty() }
                ?.toSet()
                .orEmpty()
            val (normBuiltIn, normCustom) = normalizeWithCustomLabels(labels, customIds)
            out[key] = StoredLabelEntry(normBuiltIn, hash, manual, notified, normCustom)
        }
        return out
    }

    private fun serialize(map: Map<String, StoredLabelEntry>): String = buildString {
        appendLine(LABELS_HEADER)
        for ((key, entry) in map) {
            val labelsText = entry.labels.joinToString(",") { it.name }
            val manual = if (entry.manual) "1" else "0"
            val notified = if (entry.urgentNotified) "1" else "0"
            val customText = entry.customLabelIds.joinToString(",")
            appendLine(listOf(key, labelsText, entry.summaryHash, manual, notified, customText).joinToString(SEP))
        }
    }

    companion object {
        fun callKey(id: CallId): String = "$CALL_PREFIX${id.value}"
        fun messageKey(id: MessageId): String = "$MSG_PREFIX${id.value}"
        fun callIdFromKey(key: String): CallId? =
            if (key.startsWith(CALL_PREFIX)) CallId(key.removePrefix(CALL_PREFIX)) else null
        fun messageIdFromKey(key: String): MessageId? =
            if (key.startsWith(MSG_PREFIX)) MessageId(key.removePrefix(MSG_PREFIX)) else null
    }
}
