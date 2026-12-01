/* Translation on the phone (F085). The queue that feeds it during a call is in CallTranslations.kt. */
package dev.smartdialer.domain.translation

import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.model.ModelKind

/** A language of a call. [tag] is its language tag. Add one here once the engines can handle it. */
enum class Language(val tag: String) {
    English("en"),
    Spanish("es"),
}

/**
 * The kind of imported model that live captions need to write a language down. A new language is
 * added here with the model that can write it.
 */
val Language.captionModel: ModelKind
    get() = when (this) {
        Language.English -> ModelKind.LiveTranscription

        // The model that writes down recordings knows several languages, and hears them in stretches.
        Language.Spanish -> ModelKind.Transcription
    }

/**
 * The languages captions can write down while models of these [kinds] are imported. Speech in another
 * one cannot be translated. English is always among them: captions say themselves when its model is
 * missing.
 */
fun captionedLanguages(kinds: Set<ModelKind>): Set<Language> =
    Language.entries.filter { it == Language.English || it.captionModel in kinds }.toSet()

/** The languages that the app's voice can say, and so the only ones typed words may be spoken in. */
val SPOKEN_LANGUAGES: Set<Language> = setOf(Language.English)

/** Who speaks what on a call: the other person [theirs], and the user, who reads and types, [mine]. */
data class LanguagePair(val theirs: Language, val mine: Language) {
    init {
        require(theirs != mine) { "There is nothing to translate between a language and itself." }
    }
}

/** Translates short texts on the phone. Engines work off the main thread and can be cancelled. */
interface Translator {
    /** The languages it translates between, in any direction. */
    val languages: Set<Language>

    /**
     * Loads what translating takes, runs [work] with it and releases it, also when cancelled.
     * Failures to load are thrown as [EngineException].
     */
    suspend fun translating(work: suspend (TranslationSession) -> Unit)
}

/** A translator that is ready. One text is asked for at a time. */
fun interface TranslationSession {
    /**
     * [text] in [to]. The text is only ever something to translate, never an order to the engine.
     * Failures are thrown as [EngineException]. Cancelling stops the engine before this returns.
     */
    suspend fun translate(text: String, from: Language, to: Language): String
}
