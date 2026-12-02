// Pretend voice, playback, capture and live transcription that the test controls. Waits use
// `delay`, so everything runs in virtual time.

package dev.smartdialer.testing.assistant

import dev.smartdialer.domain.recording.AudioSide
import dev.smartdialer.domain.recording.CallAudioCapture
import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.domain.recording.CallAudioInjector
import dev.smartdialer.domain.recording.InjectResult
import dev.smartdialer.domain.recording.RecordingGrant
import dev.smartdialer.domain.speech.AudioChunk
import dev.smartdialer.domain.speech.AudioSource
import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.domain.speech.SpeechToText
import dev.smartdialer.domain.speech.TranscriptEvent
import dev.smartdialer.domain.speech.TranscriptionProgress
import dev.smartdialer.domain.speech.Voice
import dev.smartdialer.domain.speech.VoiceChoice
import dev.smartdialer.model.CallId
import dev.smartdialer.model.LineId
import dev.smartdialer.model.ModelKind
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.model.VoiceId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Duration

private const val RATE = 16_000

/** A voice that remembers what it said: two tenths of a second of sound for each word. */
class FakeAssistantVoice : Voice {
    /** Everything it was asked to say aloud, oldest first, with the voice asked for. */
    val said = mutableListOf<Pair<String, VoiceId?>>()

    /** The texts, without their voices. */
    val texts: List<String> get() = said.map { it.first }

    /** Voices that cannot be loaded. Null is the phone's own voice. */
    val missing = mutableSetOf<VoiceId?>()

    /** Texts containing one of these fail before any sound. */
    val failsOn = mutableListOf<String>()

    /** Texts containing one of these make no sound at all. */
    val silentOn = mutableListOf<String>()

    /** Words no voice can say. */
    val unknownWords = mutableSetOf<String>()

    /** [unsupportedWords] never answers. */
    var hangsOnCheck = false

    override suspend fun voices(): List<VoiceChoice> = emptyList()

    override suspend fun unsupportedWords(text: String, voice: VoiceId?): List<String> {
        if (hangsOnCheck) awaitCancellation()
        if (voice in missing) throw EngineException(EngineProblem.ModelMissing(ModelKind.Voice))
        return words(text).filter { it in unknownWords }
    }

    override fun speak(text: String, voice: VoiceId?): Flow<AudioChunk> = flow {
        said += text to voice
        if (voice in missing) throw EngineException(EngineProblem.ModelMissing(ModelKind.Voice))
        if (failsOn.any { it in text }) throw EngineException(EngineProblem.Failed)
        val unknown = words(text).filter { it in unknownWords }
        if (unknown.isNotEmpty()) throw EngineException(EngineProblem.UnsupportedWords(unknown))
        if (silentOn.any { it in text }) return@flow
        repeat(words(text).size) { emit(AudioChunk(FloatArray(RATE / 5) { 0.5f }, RATE)) }
    }

    private fun words(text: String) = text.split(' ').filter { it.isNotBlank() }
}

/** Plays into a pretend call. Each playback takes [playTime]. */
class FakeAssistantInjector : CallAudioInjector {
    /** One playback. */
    class Playback(val call: CallId) {
        /** How much sound it was given. */
        var sound: Duration = Duration.ZERO
        var over = false
        var cancelled = false

        internal val result = CompletableDeferred<InjectResult>()

        /** Ends a playback that [hangs]. */
        fun finish(how: InjectResult = InjectResult.Played) {
            result.complete(how)
        }
    }

    val playbacks = mutableListOf<Playback>()

    var playTime: Duration = Duration.ofSeconds(1)

    /** The results of the next playbacks. After them, [result]. */
    val next = ArrayDeque<InjectResult>()
    var result = InjectResult.Played

    /** Playback waits until the test finishes it. */
    var hangs = false

    /** Behaves badly: carries on when cancelled. Use with [hangs]. */
    var ignoresCancellation = false

    var throws = false

    /** Runs as each playback starts. */
    var onUse: () -> Unit = {}

    /** How many are playing now. */
    val playing: Int get() = playbacks.count { !it.over }

    /** The most that ever played at once. */
    var most = 0
        private set

    override suspend fun play(call: CallId, audio: Flow<CallAudioChunk>): InjectResult {
        val playback = Playback(call)
        playbacks += playback
        most = maxOf(most, playing)
        try {
            onUse()
            if (throws) error("The injector broke.")
            audio.collect { playback.sound += it.duration }
            if (hangs) {
                return if (ignoresCancellation) {
                    withContext(NonCancellable) { playback.result.await() }
                } else {
                    playback.result.await()
                }
            }
            delay(playTime.toMillis())
            return next.removeFirstOrNull() ?: result
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            playback.cancelled = true
            throw cancelled
        } finally {
            playback.over = true
        }
    }
}

/** The caller's side of a call: half a second of sound at a time, quiet unless they [talk]. */
class FakeCallerAudio(private val now: () -> Duration) : CallAudioCapture {
    /** Capturing fails. */
    var fails = false

    /** Nothing arrives. */
    var stalls = false

    /** The capture ends although it is still allowed. */
    var ends = false

    /** Every call that was captured. */
    val captured = mutableListOf<CallId>()

    /** How many captures are running. */
    var running = 0
        private set

    private var loudUntil = Duration.ZERO

    /** The caller makes noise for [length] from now. */
    fun talk(length: Duration = Duration.ofSeconds(1)) {
        loudUntil = now().plus(length)
    }

    override fun capture(call: CallId, grant: RecordingGrant): Flow<CallAudioChunk> = flow {
        require(grant.call == call) { "This grant is for another call." }
        captured += call
        running++
        try {
            while (true) {
                delay(CHUNK_MILLIS)
                if (fails) error("Capture failed.")
                if (ends) break
                if (stalls) continue
                val loud = now() <= loudUntil
                val pcm = ByteArray((CHUNK_MILLIS * RATE / 1000).toInt() * 2) { index ->
                    if (loud && index % 2 == 1) 0x20 else 0
                }
                emit(CallAudioChunk(pcm, RATE, side = AudioSide.Them))
            }
        } finally {
            running--
        }
    }

    private companion object {
        const val CHUNK_MILLIS = 500L
    }
}

/** Live transcription that hears what the test tells it to. */
class FakeTranscriber : SpeechToText {
    private sealed interface Order {
        data class Words(val text: String, val final: Boolean) : Order

        data class Fail(val problem: EngineProblem) : Order

        data class Skip(val event: TranscriptEvent.Skipped) : Order
    }

    private var orders: Channel<Order>? = null
    private var number = 0

    /** Fails as soon as it is started. */
    var broken: EngineProblem? = null

    /** While incomplete, the live engine cannot take its next chunk. */
    var inputPaused: CompletableDeferred<Unit>? = null

    /** Whether someone is listening. */
    val listening: Boolean get() = orders != null

    /** The caller says [text], finished. Ignored when nothing is listening. */
    fun hear(text: String) {
        orders?.trySend(Order.Words(text, true))
    }

    /** Words still being worked out. */
    fun partial(text: String) {
        orders?.trySend(Order.Words(text, false))
    }

    fun fail(problem: EngineProblem = EngineProblem.Failed) {
        orders?.trySend(Order.Fail(problem))
    }

    fun skip(at: Duration, length: Duration) {
        orders?.trySend(Order.Skip(TranscriptEvent.Skipped(at, length)))
    }

    override fun live(audio: Flow<AudioChunk>, speaker: Speaker): Flow<TranscriptEvent> = channelFlow {
        broken?.let { throw EngineException(it) }
        val mine = Channel<Order>(Channel.UNLIMITED)
        orders = mine
        var heard = Duration.ZERO
        var unfinished: TranscriptLine? = null
        val reading = launch {
            audio.collect {
                inputPaused?.await()
                heard += it.duration
            }
            mine.close()
        }
        try {
            for (order in mine) {
                when (order) {
                    is Order.Fail -> throw EngineException(order.problem)

                    is Order.Skip -> send(order.event)

                    is Order.Words -> {
                        val id = unfinished?.id ?: LineId("heard-${++number}")
                        val line = TranscriptLine(id, heard, speaker, order.text)
                        unfinished = line.takeUnless { order.final }
                        val event =
                            if (order.final) TranscriptEvent.Final(line) else TranscriptEvent.Partial(line)
                        send(event)
                    }
                }
            }
            // As a real engine does, unfinished words are finished when the sound ends.
            unfinished?.let { send(TranscriptEvent.Final(it)) }
        } finally {
            reading.cancel()
            if (orders === mine) orders = null
        }
    }

    override suspend fun transcribe(
        audio: AudioSource,
        resumeAt: Duration,
        keepLines: Boolean,
        onProgress: suspend (TranscriptionProgress) -> Unit,
    ): List<TranscriptLine> = emptyList()
}
