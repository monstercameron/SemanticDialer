/*
 * Fakes for call audio and the facts of a call. A RecordingGrant cannot be faked: get one by
 * running the real controller with these.
 */
package dev.smartdialer.testing.recording

import dev.smartdialer.domain.recording.AudioSide
import dev.smartdialer.domain.recording.CallAudioCapture
import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.domain.recording.CallAudioInjector
import dev.smartdialer.domain.recording.CallConditions
import dev.smartdialer.domain.recording.CallPhase
import dev.smartdialer.domain.recording.ConsentInput
import dev.smartdialer.domain.recording.InjectResult
import dev.smartdialer.domain.recording.NoticeAudio
import dev.smartdialer.domain.recording.Reading
import dev.smartdialer.domain.recording.RecordingGrant
import dev.smartdialer.domain.recording.RemoteParty
import dev.smartdialer.domain.recording.Whereabouts
import dev.smartdialer.model.CallId
import dev.smartdialer.model.NoticeOccasion
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.RecordingRuleSettings
import dev.smartdialer.model.RegionCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant

/** Silence of the given length: 16 kHz mono. */
fun silence(length: Duration, side: AudioSide = AudioSide.Both): CallAudioChunk =
    CallAudioChunk(ByteArray((length.toMillis() * 32).toInt()), 16_000, side = side)

/** Stands in for the spoken notice and remembers what it was asked to say. */
class FakeNoticeAudio(var length: Duration = Duration.ofSeconds(4)) : NoticeAudio {
    data class Request(val call: CallId, val occasion: NoticeOccasion, val notice: String)

    val requests = mutableListOf<Request>()

    override fun audio(call: CallId, occasion: NoticeOccasion, notice: String): Flow<CallAudioChunk> {
        requests += Request(call, occasion, notice)
        return flowOf(silence(length))
    }
}

/**
 * An injector that takes the audio and then waits until the test says how playback went, unless
 * [immediate] is set.
 */
class FakeCallAudioInjector(var immediate: InjectResult? = null) : CallAudioInjector {
    /** One playback that was started. */
    class Playback(val call: CallId) {
        internal val result = CompletableDeferred<InjectResult>()

        var cancelled = false
            internal set

        /** Ends playback with [how]. */
        fun finish(how: InjectResult = InjectResult.Played) {
            result.complete(how)
        }

        /** Makes playback throw. */
        fun fail(cause: Throwable) {
            result.completeExceptionally(cause)
        }
    }

    val playbacks = mutableListOf<Playback>()

    /** Behaves badly: carries on to the end even when cancelled. */
    var ignoresCancellation = false

    /** Behaves badly: reports a result without taking any of the audio. */
    var skipsAudio = false

    override suspend fun play(call: CallId, audio: Flow<CallAudioChunk>): InjectResult {
        val playback = Playback(call)
        playbacks += playback
        if (!skipsAudio) audio.collect()
        immediate?.let { return it }
        return try {
            if (ignoresCancellation) {
                withContext(NonCancellable) { playback.result.await() }
            } else {
                playback.result.await()
            }
        } finally {
            if (!playback.result.isCompleted) playback.cancelled = true
        }
    }
}

/** A capture fed by the test. It refuses a grant for another call or one already withdrawn. */
class FakeCallAudioCapture : CallAudioCapture {
    private val sound = MutableSharedFlow<CallAudioChunk>(extraBufferCapacity = 64)

    val captured = mutableListOf<CallId>()

    /** How many captures are listening now. */
    val listeners: Int get() = sound.subscriptionCount.value

    /** Sends [chunk] to whoever is listening. */
    fun hear(chunk: CallAudioChunk) {
        check(sound.tryEmit(chunk)) { "Too much unread audio." }
    }

    override fun capture(call: CallId, grant: RecordingGrant): Flow<CallAudioChunk> {
        require(grant.call == call) { "This grant is for another call." }
        check(grant.isActive) { "This grant was withdrawn." }
        captured += call
        return sound.asSharedFlow()
    }
}

/** When fake calls connect. */
val FakeConnectedAt: Instant = Instant.parse("2026-12-01T18:00:00Z")

/** A number the rules table lists as one-party. */
const val ONE_PARTY_NUMBER = "(503) 555-0107"

/** A number the rules table lists as needing everyone's consent. */
const val EVERYONE_NUMBER = "(415) 555-0112"

/**
 * A connected call from Texas on a phone proven able to speak. With [EVERYONE_NUMBER] it needs the
 * notice; with [ONE_PARTY_NUMBER] and default settings it does not.
 */
fun callConditions(
    number: String = EVERYONE_NUMBER,
    phase: CallPhase = CallPhase.Connected,
    connectedAt: Instant? = FakeConnectedAt,
    settings: RecordingRuleSettings = RecordingRuleSettings(),
    canSpeakNotice: Boolean = true,
): CallConditions = CallConditions(
    phase,
    connectedAt,
    ConsentInput(
        others = listOf(RemoteParty(Party.Known(PhoneNumber(number)), Reading.Value(null))),
        whereabouts = Reading.Value(
            Whereabouts(listOf(Place(PlaceId("home"), "Home", region = RegionCode("US-TX")))),
        ),
        settings = Reading.Value(settings),
        emergency = false,
        canSpeakNotice = canSpeakNotice,
    ),
)
