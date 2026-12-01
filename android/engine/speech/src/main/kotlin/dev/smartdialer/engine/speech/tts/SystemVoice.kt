/*
 * The phone's own voice, through Android's text-to-speech. Only a voice that works on the phone
 * itself is ever used, and its sound is taken as pieces rather than played.
 */
package dev.smartdialer.engine.speech.tts

import dev.smartdialer.domain.speech.AudioChunk
import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.domain.speech.Voice
import dev.smartdialer.domain.speech.VoiceChoice
import dev.smartdialer.model.ModelKind
import dev.smartdialer.model.VoiceId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** A voice the phone's text-to-speech offers. [language] and [country] are codes such as `en` and `US`. */
internal data class SystemVoiceTraits(
    val name: String,
    val language: String,
    val country: String,
    val needsNetwork: Boolean,
    val installed: Boolean = true,
    val quality: Int = 0,
)

/**
 * The English voice to use, or null if none works without the network. One of the user's own
 * country comes first if they use English, otherwise an American one; then the engine's usual
 * voice, then the best.
 */
internal fun pickOfflineVoice(voices: List<SystemVoiceTraits>, user: Locale, usual: String?): SystemVoiceTraits? {
    val country = if (user.language == "en" && user.country.isNotEmpty()) user.country else "US"
    // Some engines give three letters.
    val countries =
        setOf(country, runCatching { Locale.Builder().setRegion(country).build().isO3Country }.getOrDefault(country))
    return voices
        .filter { !it.needsNetwork && it.installed && it.language.lowercase(Locale.ROOT) in ENGLISH }
        .sortedWith(
            compareByDescending<SystemVoiceTraits> { it.country in countries }
                .thenByDescending { it.name == usual }
                .thenByDescending { it.quality }
                .thenBy { it.name },
        )
        .firstOrNull()
}

private val ENGLISH = setOf("en", "eng")

/** What the text-to-speech engine reports while it works on one piece of text. */
internal sealed interface SystemTtsEvent {
    /** The sound to come: [encoding] is null if it is of a kind the app cannot read. */
    data class Begin(val sampleRate: Int, val encoding: PcmEncoding?, val channels: Int) : SystemTtsEvent

    class Audio(val bytes: ByteArray) : SystemTtsEvent

    data object Done : SystemTtsEvent

    /** It gave up. [noVoiceData] says that the voice still has to be installed. */
    data class Error(val noVoiceData: Boolean = false) : SystemTtsEvent
}

/** The phone's text-to-speech. */
internal fun interface SystemTts {
    /** Connects to it, or returns null if there is none or it will not start. */
    suspend fun connect(): SystemTtsSession?
}

/** One connection. Its calls block. */
internal interface SystemTtsSession {
    val voices: List<SystemVoiceTraits>

    /** The name of the engine's usual voice. */
    val usualVoice: String?

    /** The most characters one piece of text may have. */
    val longestInput: Int

    /** Speaks with the voice of this name from now on. False if it cannot. */
    fun use(voice: String): Boolean

    /** Starts on [text] and reports to [listener], on any thread. False if it will not start. */
    fun synthesize(text: String, listener: (SystemTtsEvent) -> Unit): Boolean

    /** Stops any work and disconnects. */
    fun close()
}

/**
 * Speaks with the phone's own voice, whatever voice is asked for. [patience] is how long the engine
 * may stay silent before it counts as failed.
 */
internal class SystemVoice(
    private val tts: SystemTts,
    private val dispatcher: CoroutineDispatcher,
    private val userLocale: () -> Locale = Locale::getDefault,
    private val patience: Duration = 15.seconds,
) : Voice {
    /** The system voice is not listed. */
    override suspend fun voices(): List<VoiceChoice> = emptyList()

    /** The engine does not say what it cannot pronounce, so nothing is reported. */
    override suspend fun unsupportedWords(text: String, voice: VoiceId?): List<String> = emptyList()

    override fun speak(text: String, voice: VoiceId?): Flow<AudioChunk> = flow {
        if (text.isBlank()) return@flow
        val session = guarded { tts.connect() } ?: throw problem(EngineProblem.LoadFailed(ModelKind.Voice))
        try {
            guarded { choose(session) }
            val pieces = guarded { splitText(text, session.longestInput) }
            var sounded = false
            for (piece in pieces) {
                if (speakPiece(session, piece)) sounded = true
            }
            // An engine may report success and say nothing.
            if (!sounded && text.any(Char::isLetterOrDigit)) throw problem(EngineProblem.Failed)
        } finally {
            session.close()
        }
    }.flowOn(dispatcher).buffer(Channel.UNLIMITED)

    private fun choose(session: SystemTtsSession) {
        val chosen = pickOfflineVoice(session.voices, userLocale(), session.usualVoice)
        // Never carry on with whatever voice the engine had, which may be a network one.
        if (chosen == null || !session.use(chosen.name)) {
            throw problem(EngineProblem.ModelMissing(ModelKind.Voice))
        }
    }

    /** Emits the sound of one piece of text, and says whether there was any. */
    private suspend fun FlowCollector<AudioChunk>.speakPiece(session: SystemTtsSession, text: String): Boolean {
        val events = Channel<SystemTtsEvent>(Channel.UNLIMITED)
        if (!guarded { session.synthesize(text) { events.trySend(it) } }) throw problem(EngineProblem.Failed)
        var decoder: PcmDecoder? = null
        var sampleRate = 0
        var sounded = false
        while (true) {
            when (val event = withTimeoutOrNull(patience) { events.receive() }) {
                null -> throw problem(EngineProblem.Failed)

                is SystemTtsEvent.Begin -> {
                    val encoding = event.encoding
                    if (encoding == null || event.sampleRate <= 0 || event.channels <= 0) {
                        throw problem(EngineProblem.Failed)
                    }
                    sampleRate = event.sampleRate
                    decoder = PcmDecoder(encoding, event.channels)
                }

                is SystemTtsEvent.Audio -> {
                    val samples = (decoder ?: throw problem(EngineProblem.Failed)).decode(event.bytes)
                    if (samples.isNotEmpty()) {
                        sounded = true
                        emit(AudioChunk(samples, sampleRate))
                    }
                }

                SystemTtsEvent.Done -> return sounded

                is SystemTtsEvent.Error -> throw problem(
                    if (event.noVoiceData) EngineProblem.ModelMissing(ModelKind.Voice) else EngineProblem.Failed,
                )
            }
        }
    }

    /** Text-to-speech engines are other apps, which may fail in any way. */
    private inline fun <T> guarded(call: () -> T): T = try {
        call()
    } catch (failed: CancellationException) {
        throw failed
    } catch (failed: EngineException) {
        throw failed
    } catch (failed: Exception) {
        throw EngineException(EngineProblem.Failed, failed)
    }

    private fun problem(problem: EngineProblem) = EngineException(problem)
}

/**
 * [text] in pieces of at most [longest] characters, cut after a sentence where there is one, else
 * at a space.
 */
internal fun splitText(text: String, longest: Int): List<String> {
    require(longest > 0) { "A piece must hold something." }
    val pieces = mutableListOf<String>()
    var rest = text.trim()
    while (rest.length > longest) {
        val head = rest.substring(0, longest + 1)
        val sentence = SENTENCE_END.findAll(head).lastOrNull()?.range?.first
        val space = head.indexOfLast { it.isWhitespace() }
        var cut = when {
            sentence != null && sentence < longest -> sentence + 1
            space > 0 -> space
            else -> longest
        }
        // Never between the two halves of one character.
        if (cut > 1 && rest[cut - 1].isHighSurrogate()) cut--
        pieces += rest.substring(0, cut).trim()
        rest = rest.substring(cut).trim()
    }
    if (rest.isNotEmpty()) pieces += rest
    return pieces
}

private val SENTENCE_END = Regex("[.!?](?=\\s)")
