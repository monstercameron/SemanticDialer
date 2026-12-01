package dev.smartdialer.engine.speech.tts

/** A normalized text, ready to check and to hand to the voice. */
internal class SpeechScript(private val parts: List<SpeechPart>) {
    private val spoken = parts.filterIsInstance<SpeechPart.Spoken>()

    /** Every word to be said. */
    val words: Set<String> = spoken.flatMapTo(LinkedHashSet()) { it.words }

    /**
     * What would be left out, as it was written and in order, if the voice can say only the words
     * in [speakable].
     */
    fun unsupported(speakable: Set<String>): List<String> = parts.mapNotNull { part ->
        when (part) {
            is SpeechPart.Unreadable -> part.source
            is SpeechPart.Spoken -> part.source.takeUnless { speakable.containsAll(part.words) }
            is SpeechPart.Pause -> null
        }
    }.distinct()

    /**
     * The words and punctuation in pieces of at most [longest] characters, so that sound starts
     * early, cancelling takes effect soon and no piece is too long for the model. A piece ends with
     * a sentence, or else at a comma, or else between two words.
     */
    fun segments(longest: Int = LONGEST_SEGMENT): List<String> {
        val segments = mutableListOf<String>()
        val current = StringBuilder()
        // The length of current up to its last comma.
        var comma = 0

        fun cut(length: Int) {
            segments += current.substring(0, length)
            current.delete(0, length)
            if (current.startsWith(' ')) current.deleteCharAt(0)
            comma = 0
        }

        for (part in parts) {
            when (part) {
                is SpeechPart.Unreadable -> Unit

                is SpeechPart.Pause -> if (current.isNotEmpty() && current.last() !in MARKS) {
                    current.append(part.mark)
                    if (part.mark in SENTENCE_ENDS) cut(current.length) else comma = current.length
                }

                is SpeechPart.Spoken -> for (word in part.words) {
                    // One character is kept for the punctuation after the word.
                    while (current.isNotEmpty() && current.length + 1 + word.length >= longest) {
                        cut(if (comma > 0) comma else current.length)
                    }
                    if (current.isNotEmpty()) current.append(' ')
                    current.append(word)
                }
            }
        }
        if (current.isNotEmpty()) cut(current.length)
        return segments
    }

    companion object {
        const val LONGEST_SEGMENT = 200
        private const val SENTENCE_ENDS = ".!?"
        private const val MARKS = ".!?,;:"

        fun of(text: String) = SpeechScript(TextNormalizer.normalize(text))
    }
}
