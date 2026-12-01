package dev.smartdialer.ui.data

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.mutableStateMapOf

enum class TypeLayout(val label: String) {
    Initials(
        "Initials",
    ),
    Stack("Stack"),
    Poster("Poster"),
    Vertical("Vertical"),
    Flow("Flow"),
}

/** Built-in backgrounds; [colors] is a top-to-bottom gradient. */
enum class PresetArt(val label: String, val colors: List<Long>, val moving: Boolean = false) {
    Dusk("Dusk", listOf(0xFF1E4F8F, 0xFF6C2E7D, 0xFFD0705A)),
    Lagoon("Lagoon", listOf(0xFF12343B, 0xFF2D6A62, 0xFF0D1D21)),
    Plum("Plum", listOf(0xFF7B1E3A, 0xFF2B1055)),
    Slate("Slate", listOf(0xFF25303B, 0xFF4A5D70)),
    Aurora("Aurora", listOf(0xFF06213A, 0xFF1FA88A, 0xFF6B3FA0, 0xFF0D6F8F), true),
}

/** Photo, GIF and video files arrive with feature B5; the UI stage uses typography and presets. */
enum class PortraitType { Typography, Preset }

@Immutable
data class PortraitCard(
    val name: String,
    val type: PortraitType = PortraitType.Typography,
    val layout: TypeLayout = TypeLayout.Initials,
    val seed: Long = 0xFF4285F4,
    val preset: PresetArt = PresetArt.Dusk,
    /** 0 wide, 1 bold, 2 light. */
    val letterStyle: Int = 0,
    val nameAtBottom: Boolean = false,
    val matchColors: Boolean = true,
    val keepDuringCall: Boolean = true,
    val fullScreen: Boolean = true,
    val useAsContactPicture: Boolean = false,
)

class PortraitStore {
    private val saved = mutableStateMapOf<String, PortraitCard>()
    private val seeds = listOf(0xFF4285F4, 0xFF34A853, 0xFF8E5BD9, 0xFFE8710A, 0xFFD93A6A)

    private fun hash(text: String) = text.fold(7) { sum, c -> sum * 31 + c.code } and 0x7FFFFFFF

    /** Without a saved portrait each name gets its own typography layout and color. */
    fun defaultFor(name: String) = PortraitCard(
        name = name,
        layout = TypeLayout.entries[hash(name) % TypeLayout.entries.size],
        seed = seeds[hash("$name color") % seeds.size],
    )

    fun cardFor(name: String): PortraitCard = saved[name] ?: defaultFor(name)
    fun isCustom(name: String): Boolean = name in saved

    /** The portraits the user chose. */
    val custom: List<PortraitCard> get() = saved.values.sortedBy { it.name }
    fun save(card: PortraitCard) {
        saved[card.name] = card
    }
    fun restore(cards: List<PortraitCard>) {
        saved.clear()
        cards.forEach(::save)
    }
    fun reset(name: String) {
        saved.remove(name)
    }
}
