/*
 * Which words Kokoro can say: those in its dictionary, plus a short list of everyday forms the
 * dictionary lacks ("minutes", "that's"), whose sounds follow from a word it has. They are handed
 * to the runtime as a second dictionary, made on this phone from the imported one.
 */
package dev.smartdialer.engine.speech.tts

import java.io.File

/** The dictionary in [file]: on each line a word, then its sounds, all separated by spaces. */
internal class KokoroLexicon(private val file: File) {
    /**
     * The sounds of those of [words] that the dictionary has. The file is read through each time,
     * which takes less memory than keeping its 178,000 words.
     */
    fun sounds(words: Set<String>): Map<String, String> {
        if (words.isEmpty()) return emptyMap()
        val found = HashMap<String, String>()
        file.useLines { lines ->
            for (line in lines) {
                val space = line.indexOf(' ')
                if (space <= 0) continue
                val word = line.substring(0, space)
                // The runtime keeps the first of two entries.
                if (word in words && word !in found) found[word] = line.substring(space + 1).trim()
            }
        }
        return found
    }

    /** Those of [words] that can be said, with the second dictionary of [supplement] loaded. */
    fun speakable(words: Set<String>): Set<String> {
        val derivable = words.filter { it in DerivedWords.forms }
        val found = sounds(words + derivable.flatMap(DerivedWords::bases))
        return words.filterTo(HashSet()) { it in found || (it in derivable && DerivedWords.sounds(it, found) != null) }
    }

    /** The lines of the second dictionary: each listed form that this one lacks and can be derived. */
    fun supplement(): List<String> {
        val forms = DerivedWords.forms
        val found = sounds(forms + forms.flatMap(DerivedWords::bases))
        return forms.filter { it !in found }.sorted().mapNotNull { form ->
            DerivedWords.sounds(form, found)?.let { "$form $it" }
        }
    }
}

/** The sounds of a word form, made from the word it comes from by the rules of English. */
internal object DerivedWords {
    /** Forms worth deriving. Any of them that a dictionary already has is taken from it. */
    val forms: Set<String> = """
        agents apps arrived arrives arriving assistants babies birthdays car's centimeters companies
        dad's degrees deliveries dials doctor's dogs eighties emailed emailing emails euros events
        extensions fifties finishes forties gets here's how's husbands invoices kilometers minutes
        mom's moments ms name's number's offices opened opens parents passwords payments pharmacies
        phone's policies prescriptions questions quoted reasons receives reminders removes repaired
        repairs representatives results robots schedules services sixties spams students texted
        that'll that's thirties tickets today's tomorrow's tonight's tries twenties videos visits
        voicemails waited wanted wants weekends what's where's
    """.trim().split(Regex("\\s+")).toSet()

    /** Words written in another way in the dictionary. */
    private val ALIASES = mapOf("ms" to "ms.")

    private enum class Ending { S, Past, Ing, Will }

    /** The words [form] may come from, likeliest first. */
    fun bases(form: String): List<String> = ALIASES[form]?.let(::listOf) ?: splits(form).map { it.first }

    private fun splits(form: String): List<Pair<String, Ending>> = buildList {
        fun without(ending: String, kind: Ending, then: String = "") {
            if (form.endsWith(ending)) add(form.dropLast(ending.length) + then to kind)
        }
        without("'s", Ending.S)
        without("'ll", Ending.Will)
        without("ies", Ending.S, then = "y")
        if (!form.endsWith("'s")) without("s", Ending.S)
        without("es", Ending.S)
        // "arrived" comes from "arrive", "waited" from "wait".
        if (form.endsWith("ed")) {
            without("d", Ending.Past)
            without("ed", Ending.Past)
        }
        without("ing", Ending.Ing, then = "e")
        without("ing", Ending.Ing)
    }

    /** The sounds of [form], given those of the words in [known]; null if none of its bases is there. */
    fun sounds(form: String, known: Map<String, String>): String? {
        ALIASES[form]?.let { return known[it] }
        for ((base, ending) in splits(form)) {
            val stem = known[base] ?: continue
            val last = stem.substringAfterLast(' ')
            val added = when (ending) {
                Ending.S -> when (last) {
                    in HISSING -> "ᵻ z"
                    in VOICELESS -> "s"
                    else -> "z"
                }

                Ending.Past -> when (last) {
                    "t", "d" -> "ᵻ d"
                    in VOICELESS, "s", "ʃ", "ʧ" -> "t"
                    else -> "d"
                }

                Ending.Ing -> "ɪ ŋ"

                Ending.Will -> "ᵊ l"
            }
            return "$stem $added"
        }
        return null
    }

    // The dictionary's sounds: s z sh zh ch j, and p t k f th.
    private val HISSING = setOf("s", "z", "ʃ", "ʒ", "ʧ", "ʤ")
    private val VOICELESS = setOf("p", "t", "k", "f", "θ")
}
