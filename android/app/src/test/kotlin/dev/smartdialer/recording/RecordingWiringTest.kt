package dev.smartdialer.recording

import dev.smartdialer.aftercall.parseSide
import dev.smartdialer.aftercall.sideOf
import dev.smartdialer.data.AppMedia
import dev.smartdialer.domain.data.TranscriptProof
import dev.smartdialer.domain.export.ExportMedia
import dev.smartdialer.domain.export.MediaKind
import dev.smartdialer.domain.recording.AudioSide
import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.domain.speech.AudioChunk
import dev.smartdialer.domain.speech.AudioSource
import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.domain.speech.SpeechToText
import dev.smartdialer.domain.speech.TranscriptEvent
import dev.smartdialer.domain.speech.TranscriptionProgress
import dev.smartdialer.domain.translation.Language
import dev.smartdialer.feature.calls.LiveWordsProblem
import dev.smartdialer.model.AudioRoute
import dev.smartdialer.model.AudioRouteId
import dev.smartdialer.model.AudioRouteKind
import dev.smartdialer.model.CallAudio
import dev.smartdialer.model.CallDirection
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.ConsentRecord
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.LineId
import dev.smartdialer.model.ModelKind
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.Recording
import dev.smartdialer.model.RecordingId
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.platform.audio.CallOutput
import dev.smartdialer.platform.audio.store.RecordingFiles
import dev.smartdialer.storage.db.MediaFiles
import dev.smartdialer.testing.data.FakeRepositories
import dev.smartdialer.testing.platform.TestTimeSource
import dev.smartdialer.testing.recording.FakeConnectedAt
import dev.smartdialer.testing.recording.grantRecording
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.time.Duration

private val ID = CallId("live:1")
private val CONSENT = ConsentRecord.NoNotice(Duration.ZERO)

@OptIn(ExperimentalCoroutinesApi::class)
class RecordingWiringTest {
    private class Files(private val name: String, private val log: MutableList<String>) :
        RecordingFiles,
        MediaFiles {
        override fun delete(file: FileRef): Boolean = log.add("$name delete ${file.value}")

        override fun size(file: FileRef): Long {
            log.add("$name size ${file.value}")
            return 1
        }

        override fun read(file: FileRef): InputStream? {
            log.add("$name read ${file.value}")
            return null
        }

        override fun newFile(kind: MediaKind) =
            FileRef(if (name == "sealed") "sealed-${kind.name}" else "media/${kind.name}")

        override fun write(file: FileRef): OutputStream {
            log.add("$name write ${file.value}")
            return ByteArrayOutputStream()
        }
    }

    @Test
    fun theExportFileAndDeletionsReachEncryptedRecordings() {
        val log = mutableListOf<String>()
        val sealed: RecordingFiles = Files("sealed", log)
        val media = AppMedia(Files("plain", log), sealed)
        // A restored recording or message is written as a new encrypted file.
        assertEquals(FileRef("sealed-Recording"), media.newFile(MediaKind.Recording))
        assertEquals(FileRef("sealed-Message"), media.newFile(MediaKind.Message))
        listOf(MediaKind.Portrait, MediaKind.Ringtone, MediaKind.Greeting).forEach {
            assertEquals(FileRef("media/${it.name}"), media.newFile(it))
        }
        val plain: ExportMedia = media
        plain.read(FileRef("sealed-a"))
        plain.write(FileRef("sealed-b"))
        media.delete(FileRef("sealed-c"))
        media.delete(FileRef("portrait/d"))
        assertEquals(
            listOf(
                "sealed read sealed-a",
                "sealed write sealed-b",
                "sealed delete sealed-c",
                "plain delete portrait/d",
            ),
            log,
        )
    }

    @Test
    fun aSideOfARecordingIsNamedAndReadBack() {
        val audio = FileRef("sealed-recording-a")
        assertEquals(audio to 1, parseSide(sideOf(audio, 1)))
        assertNull(parseSide(audio))
    }

    private fun phoneCall(
        id: String,
        state: CallState,
        parent: String? = null,
        children: List<String> = emptyList(),
        callback: Boolean = false,
    ) = PhoneCall(
        CallId(id),
        Party.Hidden,
        state,
        CallDirection.Incoming,
        isConference = children.isNotEmpty(),
        parent = parent?.let(::CallId),
        children = children.map(::CallId),
        emergencyCallback = callback,
    )

    @Test
    fun audioSeesAConferenceOnceAndItsEmergencies() {
        val audio = CallAudio(route = AudioRoute(AudioRouteId("b"), AudioRouteKind.Bluetooth))
        val calls = listOf(
            phoneCall("all", CallState.Active, children = listOf("a", "b")),
            phoneCall("a", CallState.Active, parent = "all"),
            phoneCall("b", CallState.Active, parent = "all", callback = true),
            phoneCall("held", CallState.Holding),
            phoneCall("gone", CallState.Disconnected),
        )
        val seen = audioCalls(calls, audio) { it.emergencyCallback }
        assertEquals(listOf("all", "held"), seen.map { it.id.value })
        assertTrue(seen[0].connected && seen[0].emergency)
        assertTrue(seen[1].held && !seen[1].connected && !seen[1].emergency)
        assertEquals(CallOutput.Bluetooth, seen[0].output)
        assertEquals(CallOutput.Other, callOutput(CallAudio()))
    }

    @Test
    fun theAppsAudioCallsFollowThePhoneAtOnce() = runTest {
        val calls = MutableStateFlow(emptyList<PhoneCall>())
        val live = AppAudioCalls(
            calls,
            MutableStateFlow(CallAudio()),
            { false },
            CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)),
        )
        calls.value = listOf(phoneCall("a", CallState.Active))
        assertEquals(1, live.calls.value.size)
        calls.value = emptyList()
        assertTrue(live.calls.value.isEmpty())
    }

    /** One finished line for each piece of sound it hears. */
    private class Ear(var problem: EngineProblem? = null) : SpeechToText {
        override fun live(audio: Flow<AudioChunk>, speaker: Speaker): Flow<TranscriptEvent> = flow {
            problem?.let { throw EngineException(it) }
            var number = 0
            audio.map { }.collect {
                number++
                val line = TranscriptLine(
                    LineId("live-${speaker.name}-$number"),
                    Duration.ZERO,
                    speaker,
                    "$speaker $number",
                )
                emit(TranscriptEvent.Final(line))
            }
        }

        override suspend fun transcribe(
            audio: AudioSource,
            resumeAt: Duration,
            keepLines: Boolean,
            onProgress: suspend (TranscriptionProgress) -> Unit,
        ): List<TranscriptLine> = emptyList()
    }

    private fun TestScope.words(engine: SpeechToText, data: FakeRepositories) = LiveWords(
        { engine },
        data.repositories.transcripts,
        CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)),
        UnconfinedTestDispatcher(testScheduler),
        TestTimeSource(testScheduler, FakeConnectedAt.plusSeconds(30)),
        { "missed ${it.toMillis()}" },
    )

    private fun sound() = CallAudioChunk(ByteArray(640), 16_000, side = AudioSide.Them)

    /** A tenth of a second of the other person. */
    private fun tenth() = CallAudioChunk(ByteArray(3_200), 16_000, side = AudioSide.Them)

    /**
     * An engine that takes no sound until it is [ready]. It then writes a line for each piece, timed
     * as engines do: by the sound it was given. It can report sound it skipped, or fail.
     */
    private class SlowEar(
        val ready: CompletableDeferred<Unit> = CompletableDeferred(Unit),
        val skipsAfter: Int = -1,
        val failsAfter: Int = -1,
    ) : SpeechToText {
        override fun live(audio: Flow<AudioChunk>, speaker: Speaker): Flow<TranscriptEvent> = flow {
            ready.await()
            var given = Duration.ZERO
            var number = 0
            audio.collect { chunk ->
                val id = LineId("live-${speaker.name}-${given.toMillis()}")
                emit(TranscriptEvent.Final(TranscriptLine(id, given, speaker, "said")))
                given += chunk.duration
                number++
                if (number == skipsAfter) {
                    emit(TranscriptEvent.Skipped(Duration.ofMillis(200), Duration.ofSeconds(1)))
                }
                if (number == failsAfter) throw EngineException(EngineProblem.Failed)
            }
        }

        override suspend fun transcribe(
            audio: AudioSource,
            resumeAt: Duration,
            keepLines: Boolean,
            onProgress: suspend (TranscriptionProgress) -> Unit,
        ): List<TranscriptLine> = emptyList()
    }

    private fun List<TranscriptLine>.gaps() = filter { it.isGap }.map { it.at.toMillis() to it.text }

    @Test
    fun whatASlowEngineMissesIsShownSavedAndKeepsItsPlace() = runTest {
        val data = FakeRepositories()
        val ready = CompletableDeferred<Unit>()
        val words = words(SlowEar(ready), data)
        words.open(ID)
        val tap = words.begin(grantRecording(ID).grant, FakeConnectedAt, save = true)
        // Thirty seconds, and room for twenty to wait.
        repeat(300) { tap(tenth()) }
        runCurrent()
        // Eleven seconds were let go of, which is said at once, in one line.
        val expected = listOf(30_000L to "missed 11000")
        assertEquals(expected, words.words.value.getValue(ID).lines.gaps())
        assertEquals(expected, data.transcripts.lines(ID).first().gaps())

        ready.complete(Unit)
        runCurrent()
        val shown = words.words.value.getValue(ID).lines
        val said = shown.filterNot { it.isGap }
        assertEquals(190, said.size)
        // The words stand where they were said, not where the engine counts them.
        assertEquals(41_000L, said.first().at.toMillis())
        assertEquals(59_900L, said.last().at.toMillis())
        assertEquals(shown, data.transcripts.lines(ID).first())
    }

    @Test
    fun aTranscriptOpenedLateSaysWhatWentBefore() = runTest {
        val data = FakeRepositories()
        val words = words(SlowEar(), data)
        val tap = words.begin(grantRecording(ID).grant, FakeConnectedAt, save = true)
        repeat(50) { tap(tenth()) }
        words.open(ID)
        tap(tenth())
        runCurrent()
        val lines = data.transcripts.lines(ID).first()
        assertEquals(listOf(30_000L to "missed 5000"), lines.gaps())
        assertEquals(35_000L, lines.single { !it.isGap }.at.toMillis())
    }

    @Test
    fun soundTheEngineSkipsIsMarkedWhereItWas() = runTest {
        val data = FakeRepositories()
        val words = words(SlowEar(skipsAfter = 3), data)
        val tap = words.begin(grantRecording(ID).grant, FakeConnectedAt, save = true)
        repeat(50) { tap(tenth()) }
        words.open(ID)
        repeat(3) { tap(tenth()) }
        runCurrent()
        // The engine counts from the sound it was given, which began five seconds in.
        val expected = listOf(30_000L to "missed 5000", 35_200L to "missed 1000")
        assertEquals(expected, words.words.value.getValue(ID).lines.gaps())
        assertEquals(expected, data.transcripts.lines(ID).first().gaps())
    }

    @Test
    fun afterTheEngineFailsEverythingIsMarkedAsMissed() = runTest {
        val data = FakeRepositories()
        val words = words(SlowEar(failsAfter = 2), data)
        words.open(ID)
        val tap = words.begin(grantRecording(ID).grant, FakeConnectedAt, save = true)
        repeat(32) { tap(tenth()) }
        runCurrent()
        assertEquals(LiveWordsProblem.Failed, words.words.value.getValue(ID).problem)
        // From the last line that was finished, and growing with the call.
        assertEquals(listOf(30_100L to "missed 3100"), data.transcripts.lines(ID).first().gaps())
    }

    @Test
    fun soundStillWaitingWhenTheRecordingIsSavedIsMarkedInItsTranscript() = runTest {
        val data = FakeRepositories()
        val words = words(SlowEar(CompletableDeferred()), data)
        val allowed = grantRecording(ID)
        words.open(ID)
        val tap = words.begin(allowed.grant, FakeConnectedAt, save = true)
        repeat(50) { tap(tenth()) }
        runCurrent()
        assertTrue(data.transcripts.lines(ID).first().isEmpty())

        // The recording is over, so the grant is gone; the saved sound is what allows the mark.
        allowed.controller.stop(ID)
        val saved = RecordingId("one")
        data.recordings.put(
            Recording(saved, ID, FakeConnectedAt.plusSeconds(30), Duration.ofSeconds(5), FileRef("a"), CONSENT),
        )
        words.saved(ID, saved)
        words.end(allowed.grant)
        runCurrent()
        assertEquals(listOf(30_000L to "missed 5000"), data.transcripts.lines(ID).first().gaps())
        // On screen the words may still come.
        assertTrue(words.words.value[ID]?.lines.orEmpty().isEmpty())
    }

    @Test
    fun captionsHearOnlyTheOtherPersonAndKeepNothing() = runTest {
        val data = FakeRepositories()
        val words = words(SlowEar(), data)
        var lost = false
        val tap = words.caption(grantRecording(ID, keeping = false).grant, FakeConnectedAt) { lost = true }
        repeat(2) { tap(tenth()) }
        tap(CallAudioChunk(ByteArray(3_200), 16_000, side = AudioSide.Me))
        runCurrent()
        val lines = words.words.value.getValue(ID).lines
        assertEquals(listOf(Speaker.Them, Speaker.Them), lines.map { it.speaker })
        assertTrue(data.transcripts.lines(ID).first().isEmpty())

        words.closeCaptions(ID)
        tap(tenth())
        runCurrent()
        assertTrue(words.words.value.getValue(ID).lines.isEmpty())
        assertTrue(data.transcripts.lines(ID).first().isEmpty())
        assertTrue(!lost)
    }

    @Test
    fun captionsThatCannotBeWrittenSaySoAndGiveUp() = runTest {
        val data = FakeRepositories()
        val words = words(SlowEar(failsAfter = 1), data)
        var lost = false
        val tap = words.caption(grantRecording(ID, keeping = false).grant, FakeConnectedAt) { lost = true }
        repeat(20) { tap(tenth()) }
        runCurrent()
        assertTrue(lost)
        val shown = words.words.value.getValue(ID)
        assertEquals(LiveWordsProblem.Failed, shown.problem)
        assertTrue(shown.lines.any { it.isGap })
        assertTrue(data.transcripts.lines(ID).first().isEmpty())
    }

    @Test
    fun liveWordsComeOnlyWhenAskedForAndAreSavedOnlyUnderTheGrant() = runTest {
        val data = FakeRepositories()
        val words = words(Ear(), data)
        val allowed = grantRecording(ID)
        val tap = words.begin(allowed.grant, FakeConnectedAt, save = true)
        tap(sound())
        runCurrent()
        assertTrue(words.words.value[ID]?.lines.orEmpty().isEmpty())

        words.open(ID)
        tap(sound())
        runCurrent()
        assertEquals(listOf("Them 1"), words.words.value.getValue(ID).lines.map { it.text })
        assertEquals(30, words.words.value.getValue(ID).lines.single().at.seconds)
        assertEquals(1, data.transcripts.lines(ID).first().size)

        // Withdrawn while words are on their way: they are shown nowhere new and not saved.
        allowed.controller.stop(ID)
        tap(sound())
        runCurrent()
        assertEquals(1, data.transcripts.lines(ID).first().size)
        words.end(allowed.grant)
        words.forget(ID)
        assertTrue(words.words.value.isEmpty())
        // The proof that saved the first line cannot be used again.
        assertTrue(!TranscriptProof.LiveCall(allowed.grant).grant.isActive)
    }

    @Test
    fun aMissingLiveModelIsSaid() = runTest {
        val words = words(Ear(EngineProblem.ModelMissing(ModelKind.LiveTranscription)), FakeRepositories())
        words.open(ID)
        words.begin(grantRecording(ID).grant, FakeConnectedAt, save = false)
        runCurrent()
        assertEquals(LiveWordsProblem.ModelMissing, words.words.value.getValue(ID).problem)
    }

    /** Writes a line for each piece of sound, in whatever [language] it was asked for, and says which. */
    private class LanguageEar(val problems: Map<Language, EngineProblem> = emptyMap()) : SpeechToText {
        val runs = mutableListOf<Language>()
        var open = 0
        var most = 0

        override fun live(audio: Flow<AudioChunk>, speaker: Speaker): Flow<TranscriptEvent> =
            live(audio, speaker, Language.English)

        override fun live(audio: Flow<AudioChunk>, speaker: Speaker, language: Language): Flow<TranscriptEvent> = flow {
            runs += language
            open++
            most = maxOf(most, open)
            try {
                problems[language]?.let { throw EngineException(it) }
                var given = Duration.ZERO
                audio.collect { chunk ->
                    val id = LineId("${language.tag}-${runs.size}-${speaker.name}-${given.toMillis()}")
                    emit(TranscriptEvent.Final(TranscriptLine(id, given, speaker, language.tag)))
                    given += chunk.duration
                }
            } finally {
                open--
            }
        }

        override suspend fun transcribe(
            audio: AudioSource,
            resumeAt: Duration,
            keepLines: Boolean,
            onProgress: suspend (TranscriptionProgress) -> Unit,
        ): List<TranscriptLine> = emptyList()
    }

    @Test
    fun theOtherPersonIsWrittenDownInTheirLanguageAndNoSoundIsLostAtAChange() = runTest {
        val ear = LanguageEar()
        val words = words(ear, FakeRepositories())
        val tap = words.caption(grantRecording(ID, keeping = false).grant, FakeConnectedAt) {}
        repeat(3) { tap(tenth()) }
        runCurrent()
        words.theySpeak(ID, Language.Spanish)
        runCurrent()
        repeat(3) { tap(tenth()) }
        runCurrent()
        words.theySpeak(ID, Language.English)
        repeat(2) { tap(tenth()) }
        runCurrent()

        val shown = words.words.value.getValue(ID)
        assertEquals(listOf("en", "en", "en", "es", "es", "es", "en", "en"), shown.lines.map { it.text })
        // The words stand where they were said, though each engine counts from the sound it was given.
        assertEquals((0L..7L).map { 30_000 + it * 100 }, shown.lines.map { it.at.toMillis() })
        assertEquals(listOf(Language.English, Language.Spanish, Language.English), ear.runs)
        // One engine at a time, so that two models are never held for the same sound.
        assertEquals(1, ear.most)
        assertEquals(shown.lines.filter { it.text == "es" }.map { it.id }.toSet(), shown.languages.keys)
        assertTrue(shown.languages.values.all { it == Language.Spanish })
        assertNull(shown.problem)
    }

    @Test
    fun aLanguageSaidBeforeTheSoundBeginsIsUsedAtOnceAndForgottenWithTheCall() = runTest {
        val ear = LanguageEar()
        val words = words(ear, FakeRepositories())
        words.theySpeak(ID, Language.Spanish)
        val tap = words.caption(grantRecording(ID, keeping = false).grant, FakeConnectedAt) {}
        tap(tenth())
        runCurrent()
        assertEquals(listOf(Language.Spanish), ear.runs)

        words.forget(ID)
        runCurrent()
        assertEquals(0, ear.open)
        words.caption(grantRecording(ID, keeping = false).grant, FakeConnectedAt) {}
        runCurrent()
        assertEquals(listOf(Language.Spanish, Language.English), ear.runs)
    }

    @Test
    fun aRecordingChangesOnlyTheOtherPersonAndSavesWhatWasWrittenUnderItsGrant() = runTest {
        val data = FakeRepositories()
        val ear = LanguageEar()
        val words = words(ear, data)
        val allowed = grantRecording(ID)
        words.open(ID)
        val tap = words.begin(allowed.grant, FakeConnectedAt, save = true)
        repeat(2) { tap(tenth()) }
        words.theySpeak(ID, Language.Spanish)
        repeat(2) { tap(tenth()) }
        tap(CallAudioChunk(ByteArray(3_200), 16_000, side = AudioSide.Me))
        runCurrent()

        val theirs = words.words.value.getValue(ID).lines.filter { it.speaker == Speaker.Them }
        assertEquals(listOf("en", "en", "es", "es"), theirs.map { it.text })
        // Their side went to the other engine; the user's own stayed with the English one.
        assertEquals(listOf(Language.English, Language.English, Language.Spanish), ear.runs)
        val saved = data.transcripts.lines(ID).first()
        assertEquals(listOf("en", "en", "es", "es", "en"), saved.sortedBy { it.speaker == Speaker.Me }.map { it.text })
        assertEquals(1, saved.count { it.speaker == Speaker.Me })

        // Withdrawn: what the other language writes is not saved either.
        allowed.controller.stop(ID)
        tap(tenth())
        runCurrent()
        assertEquals(5, data.transcripts.lines(ID).first().size)
    }

    @Test
    fun anEngineThatCannotWriteTheirLanguageSaysSoWithoutBlamingEnglishCaptions() = runTest {
        for ((problem, expected) in listOf(
            EngineProblem.ModelMissing(ModelKind.Transcription) to LiveWordsProblem.LanguageModelMissing,
            EngineProblem.Failed to LiveWordsProblem.LanguageFailed,
        )) {
            val words = words(LanguageEar(mapOf(Language.Spanish to problem)), FakeRepositories())
            var lost = false
            words.theySpeak(ID, Language.Spanish)
            val tap = words.caption(grantRecording(ID, keeping = false).grant, FakeConnectedAt) { lost = true }
            repeat(12) { tap(tenth()) }
            runCurrent()
            assertTrue(lost)
            val shown = words.words.value.getValue(ID)
            assertEquals(expected, shown.problem)
            // What could not be written is said, in the place of the words.
            assertTrue(shown.lines.any { it.isGap })
            words.forget(ID)
        }
    }

    @Test
    fun closingCaptionsStopsTheEngineAtOnceSoThatItsModelIsFreed() = runTest {
        val ear = LanguageEar()
        val words = words(ear, FakeRepositories())
        words.theySpeak(ID, Language.Spanish)
        val tap = words.caption(grantRecording(ID, keeping = false).grant, FakeConnectedAt) {}
        tap(tenth())
        runCurrent()
        assertEquals(1, ear.open)

        words.closeCaptions(ID)
        runCurrent()

        assertEquals(0, ear.open)
        assertTrue(words.words.value.getValue(ID).lines.isEmpty())
        assertTrue(words.words.value.getValue(ID).languages.isEmpty())
    }

    @Test
    fun aChangeAfterTheSoundHasEndedStartsNoEngine() = runTest {
        val ear = LanguageEar()
        val words = words(ear, FakeRepositories())
        val grant = grantRecording(ID, keeping = false).grant
        val tap = words.caption(grant, FakeConnectedAt) {}
        tap(tenth())
        words.end(grant)
        runCurrent()
        assertEquals(0, ear.open)

        words.theySpeak(ID, Language.Spanish)
        runCurrent()

        assertEquals(listOf(Language.English), ear.runs)
    }
}
