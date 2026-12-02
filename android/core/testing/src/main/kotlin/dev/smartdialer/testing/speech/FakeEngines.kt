/*
 * Pretend speech and summary engines for tests and sample previews. They load no model and make up
 * their results from a script. Waits use `delay`, so tests control them with virtual time.
 */
package dev.smartdialer.testing.speech

import dev.smartdialer.domain.speech.AudioChunk
import dev.smartdialer.domain.speech.AudioSource
import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.domain.speech.LoadedModel
import dev.smartdialer.domain.speech.ModelSlot
import dev.smartdialer.domain.speech.SpeechToText
import dev.smartdialer.domain.speech.Summarizer
import dev.smartdialer.domain.speech.TranscriptEvent
import dev.smartdialer.domain.speech.TranscriptionProgress
import dev.smartdialer.domain.speech.Voice
import dev.smartdialer.domain.speech.VoiceChoice
import dev.smartdialer.model.CallSummary
import dev.smartdialer.model.LineId
import dev.smartdialer.model.ModelKind
import dev.smartdialer.model.SAMPLE_ID_PREFIX
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.model.VoiceId
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.time.Duration

/**
 * Pretends to hear [liveScript] and to find [recorded] in any recording.
 *
 * Live: each chunk of audio reveals one more word of the next sentence of that speaker. Recorded:
 * one report for each moment in [recorded], [stepMillis] apart. Setting [problem] makes both fail.
 */
class FakeSpeechToText(
    private val liveScript: Map<Speaker, List<String>> = emptyMap(),
    private val recorded: List<TranscriptLine> = emptyList(),
    private val stepMillis: Long = 0,
) : SpeechToText {
    /** When set, the next work fails with it. */
    var problem: EngineProblem? = null

    override fun live(audio: Flow<AudioChunk>, speaker: Speaker): Flow<TranscriptEvent> = flow {
        failIfAsked()
        val sentences = liveScript[speaker].orEmpty().iterator()
        var words = emptyList<String>()
        var heard = 0
        var number = 0
        var elapsed = Duration.ZERO
        var startedAt = Duration.ZERO

        fun line() = TranscriptLine(
            LineId("${SAMPLE_ID_PREFIX}live-${speaker.name}-$number"),
            startedAt,
            speaker,
            words.take(heard).joinToString(" "),
        )

        audio.collect { chunk ->
            if (heard == words.size) {
                if (sentences.hasNext()) {
                    words = sentences.next().split(' ')
                    heard = 0
                    number++
                    startedAt = elapsed
                }
            }
            elapsed += chunk.duration
            if (heard < words.size) {
                heard++
                val event = if (heard == words.size) {
                    TranscriptEvent.Final(line())
                } else {
                    TranscriptEvent.Partial(line())
                }
                emit(event)
            }
        }
        if (heard in 1 until words.size) emit(TranscriptEvent.Final(line()))
    }

    override suspend fun transcribe(
        audio: AudioSource,
        resumeAt: Duration,
        keepLines: Boolean,
        onProgress: suspend (TranscriptionProgress) -> Unit,
    ): List<TranscriptLine> {
        failIfAsked()
        val speakers = audio.sides.map { it.speaker }.toSet()
        val all = recorded.filter { it.speaker in speakers }.sortedBy { it.at }
        val moments = all.groupBy { it.at }.entries.toList()
        moments.forEachIndexed { index, (at, lines) ->
            if (at < resumeAt) return@forEachIndexed
            delay(stepMillis)
            val next = moments.getOrNull(index + 1)?.key ?: at.plusSeconds(1)
            onProgress(TranscriptionProgress((index + 1f) / moments.size, next, lines))
        }
        return if (keepLines) all.filter { it.at >= resumeAt } else emptyList()
    }

    private fun failIfAsked() {
        problem?.let { throw EngineException(it) }
    }
}

/**
 * Pretends to speak: one tenth of a second of silence for each word, [stepMillis] apart. It cannot
 * say the words in [unknownWords].
 */
class FakeVoice(private val unknownWords: Set<String> = emptySet(), private val stepMillis: Long = 0) : Voice {
    /** When set, speaking fails with it. */
    var problem: EngineProblem? = null

    override suspend fun voices(): List<VoiceChoice> =
        listOf(VoiceChoice(VoiceId("${SAMPLE_ID_PREFIX}voice"), "Sample voice"))

    override suspend fun unsupportedWords(text: String, voice: VoiceId?): List<String> =
        words(text).filter { it in unknownWords }.distinct()

    override fun speak(text: String, voice: VoiceId?): Flow<AudioChunk> = flow {
        problem?.let { throw EngineException(it) }
        val unknown = unsupportedWords(text, voice)
        if (unknown.isNotEmpty()) throw EngineException(EngineProblem.UnsupportedWords(unknown))
        repeat(words(text).size) {
            delay(stepMillis)
            emit(AudioChunk(FloatArray(SAMPLE_RATE / 10), SAMPLE_RATE))
        }
    }

    private fun words(text: String) = text.split(Regex("[^\\p{L}\\p{N}']+")).filter { it.isNotEmpty() }

    private companion object {
        const val SAMPLE_RATE = 16_000
    }
}

/** Pretends to sum up: the other side's first lines become the points, after [workMillis]. */
class FakeSummarizer(private val workMillis: Long = 0) : Summarizer {
    /** When set, summing up fails with it. */
    var problem: EngineProblem? = null

    override suspend fun summarize(lines: List<TranscriptLine>): CallSummary {
        if (lines.isEmpty()) return CallSummary(emptyList())
        problem?.let { throw EngineException(it) }
        delay(workMillis)
        val theirs = lines.filter { it.speaker == Speaker.Them }.ifEmpty { lines }
        return CallSummary(theirs.take(3).map { it.shownText })
    }
}

/**
 * Pretend models that write down when they are loaded and closed, for checking how long each one is
 * held. Loading and closing take [loadMillis] each.
 */
class FakeModels(private val loadMillis: Long = 0) {
    private val log = mutableListOf<String>()

    /** `load Summary`, `close Summary` and so on, in the order they finished. */
    val history: List<String> get() = log

    /** A slot for a pretend model of [kind]. Ask for it once for each model. */
    fun slot(kind: ModelKind): ModelSlot<LoadedModel> = ModelSlot(kind) {
        delay(loadMillis)
        log += "load $kind"
        object : LoadedModel {
            private var closed = false

            override suspend fun close() {
                if (closed) return
                closed = true
                delay(loadMillis)
                log += "close $kind"
            }
        }
    }
}
