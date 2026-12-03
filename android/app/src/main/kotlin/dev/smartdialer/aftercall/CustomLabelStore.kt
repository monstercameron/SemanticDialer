// Persists user-defined custom triage labels on disk, strictly bounded by MAX_CUSTOM_LABELS
// so on-device Jev-Style-2B and Gemma 4 E2B stay within latency and context capacity.

package dev.smartdialer.aftercall

import dev.smartdialer.model.CustomLabel
import dev.smartdialer.model.MAX_CUSTOM_LABELS
import dev.smartdialer.model.MAX_CUSTOM_LABEL_DESCRIPTION_CHARS
import dev.smartdialer.model.MAX_CUSTOM_LABEL_NAME_CHARS
import dev.smartdialer.model.SummaryLabel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException

private const val CUSTOM_LABELS_HEADER = "smartdialer-custom-labels 1"
private const val CUSTOM_SEP = "\t"

internal class CustomLabelStore(private val file: JobFile) {
    private val current = MutableStateFlow(load())

    val labels: StateFlow<List<CustomLabel>> = current.asStateFlow()

    @Synchronized
    fun add(name: String, description: String = ""): Boolean {
        if (current.value.size >= MAX_CUSTOM_LABELS) return false
        val cleanName = sanitizeSingleLine(name, MAX_CUSTOM_LABEL_NAME_CHARS)
        if (cleanName.isEmpty()) return false
        val key = normalizedKey(cleanName)
        if (key in BUILT_IN_KEYS) return false
        if (current.value.any { normalizedKey(it.name) == key }) return false
        val cleanDesc = sanitizeSingleLine(description, MAX_CUSTOM_LABEL_DESCRIPTION_CHARS)
        val id = uniqueId(key, current.value.map { it.id }.toSet())
        saveList(current.value + CustomLabel(id = id, name = cleanName, description = cleanDesc))
        return true
    }

    @Synchronized
    fun remove(id: String) {
        val next = current.value.filterNot { it.id == id }
        if (next.size != current.value.size) saveList(next)
    }

    private fun saveList(next: List<CustomLabel>) {
        if (next == current.value) return
        try {
            file.write(serialize(next))
        } catch (_: IOException) {
            // Keep working in memory; custom labels can be re-saved later.
        }
        current.value = next
    }

    private fun load(): List<CustomLabel> {
        val lines = try {
            file.read()?.lines()?.filter { it.isNotEmpty() }.orEmpty()
        } catch (_: IOException) {
            emptyList()
        }
        if (lines.firstOrNull() != CUSTOM_LABELS_HEADER) return emptyList()
        val out = mutableListOf<CustomLabel>()
        val seenIds = hashSetOf<String>()
        for (line in lines.drop(1)) {
            if (out.size >= MAX_CUSTOM_LABELS) break
            val parts = line.split(CUSTOM_SEP)
            if (parts.size < 2) continue
            val id = parts[0].trim()
            val name = sanitizeSingleLine(parts[1], MAX_CUSTOM_LABEL_NAME_CHARS)
            val desc = sanitizeSingleLine(parts.getOrNull(2).orEmpty(), MAX_CUSTOM_LABEL_DESCRIPTION_CHARS)
            if (id.isEmpty() || name.isEmpty() || !seenIds.add(id)) continue
            out += CustomLabel(id = id, name = name, description = desc)
        }
        return out
    }

    private fun serialize(list: List<CustomLabel>): String = buildString {
        appendLine(CUSTOM_LABELS_HEADER)
        for (label in list) {
            appendLine(listOf(label.id, label.name, label.description).joinToString(CUSTOM_SEP))
        }
    }

    private fun sanitizeSingleLine(raw: String, maxChars: Int): String = raw
        .replace('\t', ' ')
        .replace('\r', ' ')
        .replace('\n', ' ')
        .replace(Regex("\\s+"), " ")
        .trim()
        .take(maxChars)

    private fun normalizedKey(name: String): String = name
        .lowercase()
        .replace(" ", "")
        .replace("-", "")
        .replace("_", "")

    private fun uniqueId(baseKey: String, existing: Set<String>): String {
        val clean = baseKey.filter { it.isLetterOrDigit() }.ifEmpty { "custom" }.take(16)
        if (clean !in existing) return clean
        var suffix = 2
        while ("$clean$suffix" in existing) suffix++
        return "$clean$suffix"
    }

    companion object {
        private val BUILT_IN_KEYS = buildSet {
            SummaryLabel.entries.forEach { add(it.name.lowercase()) }
            add("followup")
        }
    }
}
