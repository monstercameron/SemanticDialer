package dev.smartdialer.voicemail

import dev.smartdialer.domain.data.MessageFilter
import dev.smartdialer.domain.speech.AudioChunk
import dev.smartdialer.domain.speech.AudioSource
import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.domain.speech.SpeechToText
import dev.smartdialer.domain.speech.TranscriptEvent
import dev.smartdialer.domain.speech.TranscriptionProgress
import dev.smartdialer.domain.voicemail.SavedVoicemailText
import dev.smartdialer.domain.voicemail.TranscribedVoicemail
import dev.smartdialer.domain.voicemail.VoicemailAudio
import dev.smartdialer.domain.voicemail.VoicemailBlock
import dev.smartdialer.domain.voicemail.VoicemailChange
import dev.smartdialer.domain.voicemail.VoicemailInbox
import dev.smartdialer.domain.voicemail.VoicemailRepository
import dev.smartdialer.domain.voicemail.VoicemailState
import dev.smartdialer.domain.voicemail.VoicemailTextProblem
import dev.smartdialer.domain.voicemail.VoicemailTextStore
import dev.smartdialer.domain.voicemail.VoicemailTranscription
import dev.smartdialer.domain.voicemail.voicemailId
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.LineId
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.MessageOrigin
import dev.smartdialer.model.ModelKind
import dev.smartdialer.model.Party
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.model.VoiceMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

private val FIRST = voicemailId(1)
private val SECOND = voicemailId(2)

private fun sound(id: MessageId) = FileRef("sound-of-${id.value}")

private fun voicemail(id: MessageId, at: Long, words: String? = null, downloaded: Boolean = true) = VoiceMessage(
    id,
    Party.Hidden,
    Instant.ofEpochSecond(at),
    Duration.ofSeconds(20),
    MessageOrigin.CarrierVoicemail,
    transcript = words,
    audio = sound(id).takeIf { downloaded },
)

/** The phone's voicemail, newest first. */
private class Phone : VoicemailRepository {
    val held = MutableStateFlow(emptyList<VoiceMessage>())
    val state = MutableStateFlow<VoicemailState>(VoicemailState.Ready())

    /** Requests that could make another app go to the carrier. */
    var fetches = 0

    /** False when the phone holds more than the list shows. */
    var whole = true
    var directReadsWork = true
    var unseen = emptyList<VoiceMessage>()
    val discoverySizes = mutableListOf<Int>()

    fun put(vararg messages: VoiceMessage) {
        held.value = messages.sortedByDescending { it.receivedAt }
    }

    override fun inbox(filter: MessageFilter, limit: Int): Flow<VoicemailInbox> = combine(state, held) { now, all ->
        VoicemailInbox(
            now,
            if (now is VoicemailState.Blocked) emptyList() else all.take(limit),
            whole = whole && all.size <= limit,
        )
    }

    override fun transcriptionPages(pageSize: Int): Flow<List<VoiceMessage>> = flow {
        val all = held.value
        for (page in all.indices step pageSize) {
            val messages = all.subList(page, (page + pageSize).coerceAtMost(all.size))
            discoverySizes += messages.size
            emit(messages)
        }
    }

    override fun messages(filter: MessageFilter, limit: Int): Flow<List<VoiceMessage>> = held

    override fun message(id: MessageId): Flow<VoiceMessage?> = held.map { all ->
        (all + unseen).firstOrNull { it.id == id }
    }

    override suspend fun confirmedMissing(id: MessageId, receivedAt: Instant): Boolean =
        directReadsWork && (held.value + unseen).none { it.id == id && it.receivedAt == receivedAt }

    override suspend fun markRead(id: MessageId) = error("Writing down never marks a message read.")

    override suspend fun delete(id: MessageId) {
        tryDelete(id)
    }

    override suspend fun tryMarkRead(id: MessageId): VoicemailChange = error("Not marked read.")

    override suspend fun tryDelete(id: MessageId): VoicemailChange {
        held.value = held.value.filterNot { it.id == id }
        return VoicemailChange.Done
    }

    override suspend fun audio(id: MessageId): VoicemailAudio {
        fetches++
        return VoicemailAudio.NotDownloaded
    }

    override suspend fun requestSync(): Boolean {
        fetches++
        return false
    }

    override fun refresh() = Unit
}

private class Texts : VoicemailTextStore {
    val held = MutableStateFlow(emptyMap<MessageId, SavedVoicemailText>())
    var failing = false

    override fun texts(): Flow<Map<MessageId, SavedVoicemailText>> = held

    override suspend fun save(text: SavedVoicemailText) {
        check(!failing)
        held.value += text.id to text
    }

    override suspend fun delete(id: MessageId) {
        held.value -= id
    }
}

/** Says two lines about whatever it is given. */
private class Engine : SpeechToText {
    val heard = mutableListOf<AudioSource>()
    var problem: EngineProblem? = null
    var crash = false
    var silent = false

    /** A run waits here, half done, while set. */
    var stuck: CompletableDeferred<Unit>? = null
    var cancelled = 0

    override fun live(audio: Flow<AudioChunk>, speaker: Speaker): Flow<TranscriptEvent> = emptyFlow()

    override suspend fun transcribe(
        audio: AudioSource,
        resumeAt: Duration,
        keepLines: Boolean,
        onProgress: suspend (TranscriptionProgress) -> Unit,
    ): List<TranscriptLine> {
        heard += audio
        check(!crash)
        problem?.let { throw EngineException(it) }
        onProgress(TranscriptionProgress(0.5f, Duration.ofSeconds(10), emptyList()))
        try {
            stuck?.await()
        } finally {
            if (stuck?.isCompleted == false) cancelled++
        }
        if (silent || !keepLines) return emptyList()
        return listOf(10L to "call me back.", 0L to "It is Ana,").map { (at, text) ->
            TranscriptLine(LineId("line-$at"), Duration.ofSeconds(at), Speaker.Them, text)
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class VoicemailTranscriberTest {
    private val phone = Phone()
    private val texts = Texts()
    private val engine = Engine()
    private val automatic = MutableStateFlow(true)
    private val models = MutableStateFlow(setOf(ModelKind.Transcription))
    private val callActive = MutableStateFlow(false)

    private fun TestScope.transcriber(store: VoicemailTextStore? = texts) = VoicemailTranscriber(
        voicemail = phone,
        store = { store },
        speech = { engine },
        automatic = automatic,
        models = models,
        callActive = callActive,
        scope = backgroundScope,
    )

    private fun TestScope.started(): VoicemailTranscriber = transcriber().also {
        it.start()
        runCurrent()
    }

    private fun words(id: MessageId) = texts.held.value[id]?.text

    @Test
    fun audioWithoutTheProvidersTextGetsATranscript() = runTest {
        phone.put(voicemail(FIRST, 100))
        val shown = TranscribedVoicemail(phone) { texts }

        val transcriber = started()

        val message = shown.message(FIRST).first { it?.transcript != null }
        assertEquals("It is Ana, call me back.", message?.transcript)
        assertEquals(VoicemailTranscription.Written, transcriber.states.value[FIRST])
        val source = engine.heard.single().sides.single()
        assertEquals(sound(FIRST), source.file)
        assertEquals(Speaker.Them, source.speaker)
        // Nothing asked a voicemail app to fetch anything.
        assertEquals(0, phone.fetches)
        // Another start or change does it no second time.
        transcriber.start()
        phone.put(voicemail(FIRST, 100).copy(unread = true))
        runCurrent()
        assertEquals(1, engine.heard.size)
    }

    @Test
    fun theProvidersOwnTextIsLeftAlone() = runTest {
        phone.put(voicemail(FIRST, 100, words = "From the carrier"))

        val transcriber = started()

        assertTrue(engine.heard.isEmpty())
        assertTrue(texts.held.value.isEmpty())
        assertTrue(transcriber.states.value.isEmpty())
    }

    @Test
    fun automaticDiscoveryReachesPastTheFirstThousandOnlyWhenIdleAndNeverFetches() = runTest {
        val recent = (3L..1_002L).map { voicemail(voicemailId(it), it, words = "From the carrier") }
        phone.put(*recent.toTypedArray(), voicemail(SECOND, 2, downloaded = false), voicemail(FIRST, 1))
        callActive.value = true
        val transcriber = started()
        assertTrue(engine.heard.isEmpty())

        callActive.value = false
        runCurrent()

        assertEquals(listOf(sound(FIRST)), engine.heard.map { it.sides.single().file })
        assertEquals("It is Ana, call me back.", words(FIRST))
        assertEquals(VoicemailTranscription.Written, transcriber.stateFor(FIRST).first())
        assertTrue(phone.discoverySizes.size > 1)
        assertTrue(phone.discoverySizes.all { it <= 100 })
        assertEquals(0, phone.fetches)
    }

    @Test
    fun aCallStartingDuringAnOlderMessagePausesItUntilIdle() = runTest {
        val recent = (2L..1_001L).map { voicemail(voicemailId(it), it, words = "From the carrier") }
        phone.put(*recent.toTypedArray(), voicemail(FIRST, 1))
        val waiting = CompletableDeferred<Unit>()
        engine.stuck = waiting
        started()
        assertEquals(1, engine.heard.size)

        callActive.value = true
        runCurrent()
        advanceTimeBy(2_001)
        runCurrent()
        assertEquals(1, engine.cancelled)
        assertEquals(1, engine.heard.size)
        assertEquals(null, words(FIRST))

        waiting.complete(Unit)
        callActive.value = false
        runCurrent()
        assertEquals("It is Ana, call me back.", words(FIRST))
    }

    @Test
    fun theyAreDoneOneAtATimeNewestFirstWithProgress() = runTest {
        engine.stuck = CompletableDeferred()
        phone.put(voicemail(FIRST, 100), voicemail(SECOND, 200))

        val transcriber = started()

        assertEquals(VoicemailTranscription.Working(0.5f), transcriber.states.value[SECOND])
        assertEquals(VoicemailTranscription.Queued, transcriber.states.value[FIRST])
        engine.stuck?.complete(Unit)
        runCurrent()
        assertEquals(listOf(sound(SECOND), sound(FIRST)), engine.heard.map { it.sides.single().file })
        assertEquals(VoicemailTranscription.Written, transcriber.states.value[FIRST])
    }

    @Test
    fun nothingIsWrittenDownDuringACall() = runTest {
        callActive.value = true
        phone.put(voicemail(FIRST, 100))

        val transcriber = started()

        assertTrue(engine.heard.isEmpty())
        assertEquals(VoicemailTranscription.Queued, transcriber.states.value[FIRST])
        callActive.value = false
        runCurrent()
        assertEquals("It is Ana, call me back.", words(FIRST))
    }

    @Test
    fun aRunThatACallInterruptsIsTriedAgainAndNotCounted() = runTest {
        engine.problem = EngineProblem.Interrupted
        phone.put(voicemail(FIRST, 100))
        val transcriber = started()
        repeat(5) {
            advanceTimeBy(2_001)
            runCurrent()
        }
        assertTrue(engine.heard.size > 3)
        assertEquals(VoicemailTranscription.Queued, transcriber.states.value[FIRST])

        engine.problem = null
        advanceTimeBy(2_001)
        runCurrent()
        assertEquals(VoicemailTranscription.Written, transcriber.states.value[FIRST])
    }

    @Test
    fun aMissingModelIsSaidAndTheWorkGoesOnOnceItIsImported() = runTest {
        models.value = emptySet()
        engine.problem = EngineProblem.ModelMissing(ModelKind.Transcription)
        phone.put(voicemail(FIRST, 100))
        val transcriber = started()
        assertEquals(
            VoicemailTranscription.Failed(VoicemailTextProblem.NoModel),
            transcriber.states.value[FIRST],
        )
        assertEquals(1, engine.heard.size)

        engine.problem = null
        models.value = setOf(ModelKind.Transcription)
        runCurrent()
        assertEquals(VoicemailTranscription.Written, transcriber.states.value[FIRST])
    }

    @Test
    fun eachFailureIsShownAndCanBeTriedAgain() = runTest {
        val cases = listOf(
            EngineProblem.UnreadableAudio to VoicemailTextProblem.UnreadableAudio,
            EngineProblem.LoadFailed(ModelKind.Transcription) to VoicemailTextProblem.NotEnoughMemory,
            EngineProblem.Failed to VoicemailTextProblem.Failed,
        )
        models.value = emptySet()
        engine.problem = cases.first().first
        phone.put(voicemail(FIRST, 100))
        val transcriber = started()
        for ((problem, shown) in cases) {
            engine.problem = problem
            transcriber.writeDown(FIRST)
            runCurrent()
            assertEquals(VoicemailTranscription.Failed(shown), transcriber.states.value[FIRST])
        }
        // A failure waits for the user: nothing repeats by itself.
        val runs = engine.heard.size
        phone.put(voicemail(FIRST, 100).copy(unread = true))
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(runs, engine.heard.size)

        engine.problem = null
        transcriber.writeDown(FIRST)
        runCurrent()
        assertEquals("It is Ana, call me back.", words(FIRST))
    }

    @Test
    fun anUnexpectedFailureIsShownToo() = runTest {
        engine.crash = true
        phone.put(voicemail(FIRST, 100))

        val transcriber = started()

        assertEquals(
            VoicemailTranscription.Failed(VoicemailTextProblem.Failed),
            transcriber.states.value[FIRST],
        )
        assertEquals(1, engine.heard.size)
    }

    @Test
    fun wordsThatCannotBeSavedAreSaidToHaveFailed() = runTest {
        texts.failing = true
        phone.put(voicemail(FIRST, 100))

        val transcriber = started()
        advanceTimeBy(60_000)
        runCurrent()

        assertEquals(
            VoicemailTranscription.Failed(VoicemailTextProblem.Failed),
            transcriber.states.value[FIRST],
        )
        assertTrue(engine.heard.isEmpty())
        texts.failing = false
        transcriber.writeDown(FIRST)
        runCurrent()
        assertEquals(VoicemailTranscription.Written, transcriber.states.value[FIRST])
    }

    @Test
    fun aRunThatKeepsStoppingTheProcessIsGivenUp() = runTest {
        texts.save(SavedVoicemailText(FIRST, Instant.ofEpochSecond(100), attempts = 3))
        phone.put(voicemail(FIRST, 100))

        val transcriber = started()

        assertTrue(engine.heard.isEmpty())
        assertEquals(
            VoicemailTranscription.Failed(VoicemailTextProblem.Failed),
            transcriber.states.value[FIRST],
        )
    }

    @Test
    fun silenceIsSaidOnceAndNotRepeated() = runTest {
        engine.silent = true
        phone.put(voicemail(FIRST, 100))

        val transcriber = started()

        assertEquals(VoicemailTranscription.NoSpeech, transcriber.states.value[FIRST])
        assertEquals(1, engine.heard.size)
    }

    @Test
    fun withWritingDownOffItIsDoneOnlyWhenAsked() = runTest {
        automatic.value = false
        phone.put(voicemail(FIRST, 100), voicemail(SECOND, 200))
        val transcriber = started()
        assertEquals(VoicemailTranscription.Offered, transcriber.states.value[FIRST])
        assertTrue(engine.heard.isEmpty())

        transcriber.writeDown(FIRST)
        runCurrent()

        assertEquals(listOf(sound(FIRST)), engine.heard.map { it.sides.single().file })
        assertEquals(VoicemailTranscription.Offered, transcriber.states.value[SECOND])
    }

    @Test
    fun soundThatIsNotOnThePhoneIsNeverFetchedForThis() = runTest {
        phone.put(voicemail(FIRST, 100, downloaded = false))
        val transcriber = started()
        assertEquals(VoicemailTranscription.NoSound, transcriber.states.value[FIRST])
        assertTrue(engine.heard.isEmpty())
        assertEquals(0, phone.fetches)

        // The user played it, so its source fetched it.
        phone.put(voicemail(FIRST, 100))
        runCurrent()
        assertEquals(VoicemailTranscription.Written, transcriber.states.value[FIRST])
    }

    @Test
    fun deletingAVoicemailWhileItIsWrittenDownStopsAndKeepsNothing() = runTest {
        engine.stuck = CompletableDeferred()
        phone.put(voicemail(FIRST, 100))
        started()
        assertEquals(1, engine.heard.size)

        TranscribedVoicemail(phone) { texts }.delete(FIRST)
        runCurrent()

        assertEquals(1, engine.cancelled)
        assertTrue(texts.held.value.isEmpty())
    }

    @Test
    fun wordsGoWhenTheSourceDeletesTheirVoicemail() = runTest {
        phone.put(voicemail(FIRST, 100), voicemail(SECOND, 200))
        started()
        assertEquals(setOf(FIRST, SECOND), texts.held.value.keys)

        phone.put(voicemail(SECOND, 200))
        runCurrent()

        assertEquals(setOf(SECOND), texts.held.value.keys)
    }

    @Test
    fun wordsStayWhenTheListIsNotTheWholeOfWhatThePhoneHolds() = runTest {
        phone.put(voicemail(FIRST, 100), voicemail(SECOND, 200))
        started()
        assertEquals(setOf(FIRST, SECOND), texts.held.value.keys)

        // An old voicemail past the newest page is missing from the list, not gone from the phone.
        phone.whole = false
        phone.unseen = listOf(voicemail(FIRST, 100))
        phone.put(voicemail(SECOND, 200))
        runCurrent()

        assertEquals(setOf(FIRST, SECOND), texts.held.value.keys)
    }

    @Test
    fun anExplicitRequestCanWriteDownAnOlderVoicemail() = runTest {
        phone.whole = false
        phone.unseen = listOf(voicemail(FIRST, 100))
        phone.put(voicemail(SECOND, 200, words = "From the carrier"))
        val transcriber = started()
        assertTrue(engine.heard.isEmpty())

        transcriber.writeDown(FIRST)
        runCurrent()

        assertEquals(listOf(sound(FIRST)), engine.heard.map { it.sides.single().file })
        assertEquals("It is Ana, call me back.", words(FIRST))
    }

    @Test
    fun aConfirmedDeletionRemovesWordsEvenWhenTheInboxIsFull() = runTest {
        phone.put(voicemail(FIRST, 100))
        started()

        phone.whole = false
        phone.directReadsWork = false
        phone.put(voicemail(SECOND, 200))
        runCurrent()
        assertTrue(FIRST in texts.held.value)

        phone.directReadsWork = true
        phone.put(voicemail(SECOND, 300))
        runCurrent()
        assertFalse(FIRST in texts.held.value)
    }

    @Test
    fun wordsStayWhileTheVoicemailCannotBeRead() = runTest {
        phone.put(voicemail(FIRST, 100))
        started()

        phone.state.value = VoicemailState.Blocked(VoicemailBlock.NotDefaultPhoneApp)
        runCurrent()

        assertEquals(setOf(FIRST), texts.held.value.keys)
    }

    @Test
    fun withoutSavedDataNothingIsDone() = runTest {
        phone.put(voicemail(FIRST, 100))
        val transcriber = transcriber(store = null)

        transcriber.start()
        runCurrent()

        assertTrue(engine.heard.isEmpty())
        assertTrue(transcriber.states.value.isEmpty())
    }
}
