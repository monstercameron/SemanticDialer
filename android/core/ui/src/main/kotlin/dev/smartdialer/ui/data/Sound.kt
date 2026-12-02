package dev.smartdialer.ui.data

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.smartdialer.ui.format.listText

enum class RingMode(val label: String) {
    Both(
        "Ring and vibrate",
    ),
    Ring("Ring only"),
    Vibrate("Vibrate only"),
    Silent("Silent"),
}

@Immutable
data class Tone(val id: String, val name: String)

/** Steps are strengths from 0 (still) to 3 (strong), each lasting [stepMillis]. */
@Immutable
data class VibrationPattern(
    val id: String,
    val name: String,
    val stepMillis: Int,
    val steps: List<Int>,
    val builtIn: Boolean = false,
)

/** Per-person choices; null means "same as everyone". */
@Immutable
data class PersonSound(val mode: RingMode? = null, val toneId: String? = null, val patternId: String? = null)

class SoundStore {
    val tones =
        listOf(
            Tone("chime", "Chime"),
            Tone("marimba", "Marimba"),
            Tone("bell", "Classic bell"),
            Tone("lullaby", "Lullaby"),
            Tone("beacon", "Beacon"),
        )

    private fun builtIn(id: String, name: String, millis: Int, text: String) =
        VibrationPattern(id, name, millis, text.map { it.digitToInt() }, true)

    val builtInPatterns = listOf(
        builtIn("pulse", "Pulse", 125, "3333000033330000"),
        builtIn("heartbeat", "Heartbeat", 110, "3020000030200000"),
        builtIn("knock", "Double knock", 100, "3030000000303000"),
        builtIn("waltz", "Waltz", 140, "333010103330101000000000"),
        builtIn("sos", "SOS", 90, "10101003330333033301010100000000"),
        builtIn("rise", "Rising", 130, "1111222233330000"),
    )
    val customPatterns = mutableStateListOf<VibrationPattern>()
    val patterns: List<VibrationPattern> get() = builtInPatterns + customPatterns

    var mode by mutableStateOf(RingMode.Both)
    var toneId by mutableStateOf("chime")
    var patternId by mutableStateOf("pulse")
    var startQuiet by mutableStateOf(true)
    val people = mutableStateMapOf<String, PersonSound>()

    fun modeFor(name: String) = people[name]?.mode ?: mode
    fun toneFor(name: String) = tones.firstOrNull { it.id == (people[name]?.toneId ?: toneId) } ?: tones.first()
    fun patternFor(name: String) =
        patterns.firstOrNull { it.id == (people[name]?.patternId ?: patternId) } ?: builtInPatterns.first()

    fun summaryFor(name: String): String {
        val mode = modeFor(name)
        if (mode == RingMode.Silent) return "Silent"
        return listText(
            listOfNotNull(
                toneFor(name).name.takeIf { mode != RingMode.Vibrate },
                "${patternFor(name).name} vibration".takeIf { mode != RingMode.Ring },
            ),
        )
    }

    fun savePattern(pattern: VibrationPattern) {
        val index = customPatterns.indexOfFirst { it.id == pattern.id }
        if (index >= 0) customPatterns[index] = pattern else customPatterns.add(pattern)
    }

    fun removePattern(id: String) {
        customPatterns.removeAll { it.id == id }
        if (patternId == id) patternId = "pulse"
        people.keys.toList().forEach { name ->
            people[name]?.let {
                if (it.patternId ==
                    id
                ) {
                    people[name] = it.copy(patternId = null)
                }
            }
        }
    }
}
