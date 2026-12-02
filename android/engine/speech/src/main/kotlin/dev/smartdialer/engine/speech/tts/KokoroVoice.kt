/*
 * The imported Kokoro voice. Text is turned into plain words and checked against the model's
 * dictionary before the model is loaded, so that no word is ever left out without the caller
 * knowing.
 */
package dev.smartdialer.engine.speech.tts

import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.domain.speech.AudioChunk
import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.domain.speech.LoadedModel
import dev.smartdialer.domain.speech.ModelCoordinator
import dev.smartdialer.domain.speech.ModelSlot
import dev.smartdialer.domain.speech.Voice
import dev.smartdialer.domain.speech.VoiceChoice
import dev.smartdialer.domain.speech.VoiceSex
import dev.smartdialer.model.ModelKind
import dev.smartdialer.model.VoiceId
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** The dictionary file of the model, named as in the model catalog. */
internal const val KOKORO_LEXICON = "lexicon-us-en.txt"

/** A loaded Kokoro model. */
internal interface KokoroEngine : LoadedModel {
    /**
     * Says [text], which holds only words the model knows, as [speaker]. Each piece of sound goes to
     * [onAudio] as it is made, on any thread; when that returns false, the work stops. It fails with
     * an [EngineException].
     */
    suspend fun synthesize(text: String, speaker: Int, onAudio: (AudioChunk) -> Boolean)
}

/** The American voices of Kokoro v1.0, which fit the American dictionary that is imported. */
internal object KokoroSpeakers {
    private const val PREFIX = "kokoro:"

    /** In the order of the model's speaker numbers. */
    private val NAMES = listOf(
        "af_alloy", "af_aoede", "af_bella", "af_heart", "af_jessica", "af_kore", "af_nicole", "af_nova",
        "af_river", "af_sarah", "af_sky", "am_adam", "am_echo", "am_eric", "am_fenrir", "am_liam",
        "am_michael", "am_onyx", "am_puck", "am_santa",
    )

    fun id(name: String) = VoiceId(PREFIX + name)

    /** Heart, a female voice, and so on, the publisher's best voice first. */
    val choices: List<VoiceChoice> = NAMES.sortedByDescending { it == "af_heart" }.map { name ->
        val sex = if (name[1] == 'f') VoiceSex.Female else VoiceSex.Male
        VoiceChoice(id(name), name.substring(3).replaceFirstChar(Char::uppercase), sex)
    }

    fun number(voice: VoiceId): Int? = NAMES.indexOfFirst { id(it) == voice }.takeIf { it >= 0 }

    fun name(speaker: Int): String? = NAMES.getOrNull(speaker)
}

/**
 * Speaks with the Kokoro model in the folder that [modelDirectory] gives, or fails with
 * [EngineProblem.ModelMissing] while it gives null. Make one for each process: it holds the model's
 * slot.
 */
internal class KokoroVoice(
    private val coordinator: ModelCoordinator,
    private val dispatchers: AppDispatchers,
    private val modelDirectory: () -> File?,
    private val loadEngine: suspend (directory: File) -> KokoroEngine,
) : Voice {
    private val slot = ModelSlot(ModelKind.Voice) { loadEngine(withContext(dispatchers.io) { directory() }) }

    override suspend fun voices(): List<VoiceChoice> =
        withContext(dispatchers.io) { if (modelDirectory() == null) emptyList() else KokoroSpeakers.choices }

    override suspend fun unsupportedWords(text: String, voice: VoiceId?): List<String> =
        withContext(dispatchers.io) { check(SpeechScript.of(text)) }

    override fun speak(text: String, voice: VoiceId?): Flow<AudioChunk> = channelFlow {
        // A null voice means the system's own, which is not this one.
        val speaker = voice?.let(KokoroSpeakers::number) ?: throw missing()
        val script = SpeechScript.of(text)
        val unsupported = withContext(dispatchers.io) { check(script) }
        if (unsupported.isNotEmpty()) throw EngineException(EngineProblem.UnsupportedWords(unsupported))
        val segments = script.segments()
        if (segments.isEmpty()) return@channelFlow
        val speaking = currentCoroutineContext().job
        coordinator.use(slot) { engine ->
            for (segment in segments) {
                engine.synthesize(segment, speaker) { speaking.isActive && trySend(it).isSuccess }
                currentCoroutineContext().ensureActive()
            }
        }
        // The model is never held back by a listener who plays the sound slower than it is made.
    }.flowOn(dispatchers.compute).buffer(Channel.UNLIMITED)

    /** Reads the dictionary, so call it away from the main thread. */
    private fun check(script: SpeechScript): List<String> {
        val dir = directory()
        // The LiteRT-LM Kokoro bundle includes a full built-in G2P front-end for all words.
        if (File(dir, KOKORO_LITERTLM).isFile) return emptyList()
        val lexicon = KokoroLexicon(File(dir, KOKORO_LEXICON))
        val speakable = try {
            lexicon.speakable(script.words)
        } catch (failed: IOException) {
            throw EngineException(EngineProblem.LoadFailed(ModelKind.Voice), failed)
        }
        return script.unsupported(speakable)
    }

    private fun directory(): File = modelDirectory() ?: throw missing()

    private fun missing() = EngineException(EngineProblem.ModelMissing(ModelKind.Voice))
}
