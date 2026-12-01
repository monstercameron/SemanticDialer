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
        account's activated activates address's agents amount's apartment's appointment's apps arranged
        arranges arranging arrived arrives arriving assistants babies bank's believed believes belonged
        belongs bill's birthday's birthdays borrowed borrows boss's brother's business's call's car's
        card's carries carrying centimeters child's cities city's client's companies company's courier's
        couriers customer's dad's daughter's day's declined declines degrees delayed delays delivered
        deliveries delivers delivery's dentist's depended depends deposits described describes details
        dials disconnects discussed discusses dispatched dispatches doctor's dog's dogs driver's
        eighties electricians email's emailed emailing emails emergencies employees enjoyed enjoys
        enrolls euros events expects expired expires explained explains extensions families family's
        father's fifties finishes forties friday's fridays friend's gets guest's handles hated here's
        how's hurries hurrying husbands includes insurances invoices kilometers landlord's landlords
        listened listens makes manager's mechanic's meeting's mentioned mentions message's minutes mom's
        moments monday's mondays month's morning's mother's ms name's neighbor's night's noticed notices
        number's nurse's office's offices opened opens order's package's parent's parents party's
        passwords patient's payments pharmacies pharmacy's phone's plumber's policies postponed
        postpones prefers prepares prescriptions processed processes products promised promises
        questions quoted reasons rebooked rebooking rebooks receipt's receipts receives reduced reduces
        registers remained remembered remembers reminded reminder's reminders reminds removes renews
        repaired repairs repeats replaced replaces reports representatives requested requests requires
        rescheduled reschedules resends responded responds results returned returns reviewed reviews
        robots saturday's schedules school's service's services shop's sister's sixties son's spams
        store's students suggested suggests sunday's sundays supported teacher's team's tenant's texted
        that'll that's there'll thirties thursday's thursdays tickets today's tomorrow's tonight's tries
        tuesday's tuesdays twenties unblocked unblocks verified verifies videos visits voicemails waited
        wanted wants washed washes wednesday's wednesdays week's weekend's weekends what'll what's
        when's where's who'll wife's work's worries year's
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
            without("ied", Ending.Past, then = "y")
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
