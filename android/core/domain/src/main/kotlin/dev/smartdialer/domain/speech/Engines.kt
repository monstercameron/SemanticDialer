/*
 * On-device speech and summary engines (ARCHITECTURE.md section 3, inference.md).
 *
 * Every engine works off the main thread and can be cancelled by cancelling the calling or
 * collecting coroutine. A model is loaded only when needed, through [ModelCoordinator], and then
 * released. Capturing call audio and speaking into calls are not here.
 */
package dev.smartdialer.domain.speech

import dev.smartdialer.domain.translation.Language
import dev.smartdialer.domain.translation.captionModel
import dev.smartdialer.model.CallSummary
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.ModelKind
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.model.VoiceId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.time.Duration

/**
 * A short piece of mono sound: [samples] from -1 to 1, [sampleRate] of them each second. Nobody may
 * change the samples after handing the chunk over.
 */
class AudioChunk(val samples: FloatArray, val sampleRate: Int) {
    init {
        require(sampleRate > 0) { "A sample rate must be positive." }
    }

    /** How long this sound lasts. */
    val duration: Duration get() = Duration.ofNanos(samples.size * 1_000_000_000L / sampleRate)
}

/** What live transcription heard. Times in the lines count from the start of the audio given. */
sealed interface TranscriptEvent {
    /** Words still being worked out. A later event with the same line id replaces them. */
    data class Partial(val line: TranscriptLine) : TranscriptEvent

    /** The finished wording of a line. */
    data class Final(val line: TranscriptLine) : TranscriptEvent

    /** The engine fell behind and skipped this much sound, starting [at] this time. */
    data class Skipped(val at: Duration, val length: Duration) : TranscriptEvent
}

/** One side of a recorded call: the sound in [file], all of it said by [speaker]. */
data class AudioSide(val file: FileRef, val speaker: Speaker)

/** Recorded sound to write down. All sides start at the same moment. */
data class AudioSource(val sides: List<AudioSide>)

/** How far after-call transcription has got. Saving it lets the work resume later. */
data class TranscriptionProgress(
    /** From 0 to 1, of the whole audio. */
    val fraction: Float,
    /** Everything said before this time has been reported. Pass it as `resumeAt` to continue. */
    val doneUpTo: Duration,
    /** The lines finished since the last report, oldest first. */
    val lines: List<TranscriptLine>,
)

/** Writes down speech. Failures are thrown as [EngineException]. */
interface SpeechToText {
    /**
     * Writes down one side of a live call as [audio] arrives; use one stream for each side. The
     * audio is never held back while the engine works. When [audio] ends, unfinished words are
     * finished and the flow completes.
     */
    fun live(audio: Flow<AudioChunk>, speaker: Speaker): Flow<TranscriptEvent>

    /**
     * [live] for speech in [language]. A language other than English may come a whole stretch of
     * speech at a time, as finished lines only, from another model. An engine that writes more than
     * English overrides this; otherwise another language fails with [EngineProblem.ModelMissing].
     */
    fun live(audio: Flow<AudioChunk>, speaker: Speaker, language: Language): Flow<TranscriptEvent> =
        if (language == Language.English) {
            live(audio, speaker)
        } else {
            flow { throw EngineException(EngineProblem.ModelMissing(language.captionModel)) }
        }

    /**
     * Writes down a recording and returns its lines from [resumeAt] on, oldest first. Line ids stay
     * unique across resumed runs. Set [keepLines] to false to receive only progress reports and
     * return an empty list. Each [onProgress] completes before the engine proceeds.
     */
    suspend fun transcribe(
        audio: AudioSource,
        resumeAt: Duration = Duration.ZERO,
        keepLines: Boolean = true,
        onProgress: suspend (TranscriptionProgress) -> Unit = {},
    ): List<TranscriptLine>
}

/** A voice that can be picked. A null [id] elsewhere means the phone's own system voice. */
data class VoiceChoice(
    val id: VoiceId,
    /** The voice's own name, which is not translated. */
    val name: String,
    /** How the publisher describes the voice, for screens to word. Null when it does not say. */
    val sex: VoiceSex? = null,
)

enum class VoiceSex { Female, Male }

/** Speaks text. It only makes sound; playing it is someone else's job. */
interface Voice {
    /** The voices of the imported voice models. The system voice is not listed. */
    suspend fun voices(): List<VoiceChoice>

    /** The words of [text] that [voice] cannot say and would silently leave out. */
    suspend fun unsupportedWords(text: String, voice: VoiceId?): List<String>

    /**
     * The sound of [text], in pieces as it is made. It fails with [EngineProblem.UnsupportedWords]
     * before any sound rather than leave a word out.
     */
    fun speak(text: String, voice: VoiceId?): Flow<AudioChunk>
}

/** Sums up a transcript. */
interface Summarizer {
    /**
     * The summary of [lines], using their corrected wording. No lines give an empty summary without
     * loading a model. Failures are thrown as [EngineException].
     */
    suspend fun summarize(lines: List<TranscriptLine>): CallSummary
}

/** Why an engine could not do its work. */
sealed interface EngineProblem {
    /** No model of this [kind] has been imported. */
    data class ModelMissing(val kind: ModelKind) : EngineProblem

    /** The model is there but could not be loaded, for example for lack of memory. */
    data class LoadFailed(val kind: ModelKind) : EngineProblem

    /** A call or other live work needed the memory. Queue the work and run it again. */
    data object Interrupted : EngineProblem

    /** The voice cannot say [words]. */
    data class UnsupportedWords(val words: List<String>) : EngineProblem

    /** The recorded audio could not be read. */
    data object UnreadableAudio : EngineProblem

    /** The engine failed while working. */
    data object Failed : EngineProblem
}

/** An engine's failure. Cancelling is never reported this way. */
class EngineException(val problem: EngineProblem, cause: Throwable? = null) : Exception(problem.toString(), cause)
