package dev.smartdialer.aftercall

import dev.smartdialer.domain.data.NotesEdit
import dev.smartdialer.domain.data.TranscriptProof
import dev.smartdialer.domain.data.TranscriptRepository
import dev.smartdialer.domain.recording.Reading
import dev.smartdialer.domain.speech.AudioSource
import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.domain.speech.SpeechToText
import dev.smartdialer.domain.speech.Summarizer
import dev.smartdialer.domain.speech.TranscriptEvent
import dev.smartdialer.domain.speech.TranscriptionProgress
import dev.smartdialer.domain.voicemail.SavedVoicemailSummary
import dev.smartdialer.domain.voicemail.VoicemailTodo
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallSummary
import dev.smartdialer.model.ConsentRecord
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.GAP_LINE_PREFIX
import dev.smartdialer.model.LineId
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.MessageOrigin
import dev.smartdialer.model.ModelKind
import dev.smartdialer.model.NextStep
import dev.smartdialer.model.Party
import dev.smartdialer.model.Recording
import dev.smartdialer.model.RecordingId
import dev.smartdialer.model.RecordingSettings
import dev.smartdialer.model.SavedCall
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.StepId
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.model.VoiceMessage
import dev.smartdialer.models.KeepAlive
import dev.smartdialer.recording.RecordingsInHand
import dev.smartdialer.testing.SequentialIds
import dev.smartdialer.testing.data.FakeRepositories
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

private val CALL = CallId("live:3")
private val START: Instant = Instant.parse("2026-12-01T18:00:00Z")
private val RECORDING = RecordingId("recording-1")
private val SECOND = RecordingId("recording-2")

@OptIn(ExperimentalCoroutinesApi::class)
class AfterCallWorkTest {
    /** Two pieces of ten seconds. */
    private class Speech(private val log: MutableList<String>) : SpeechToText {
        val resumed = mutableListOf<Duration>()
        var problem: EngineProblem? = null

        /** Recordings whose file name ends like a key fail with its problem. */
        val failing = mutableMapOf<String, EngineProblem>()

        /** Nobody says anything in the recordings. */
        var silent = false
        var reports = 2
        var linesPerReport = 1
        var generated = 0

        /** The run stops here, after the first piece, while set. */
        var stuck: CompletableDeferred<Unit>? = null

        override fun live(audio: Flow<dev.smartdialer.domain.speech.AudioChunk>, speaker: Speaker) =
            emptyFlow<TranscriptEvent>()

        override suspend fun transcribe(
            audio: AudioSource,
            resumeAt: Duration,
            keepLines: Boolean,
            onProgress: suspend (TranscriptionProgress) -> Unit,
        ): List<TranscriptLine> {
            problem?.let { throw EngineException(it) }
            resumed += resumeAt
            log += "transcribe"
            val file = audio.sides.first().file.value
            failing.entries.firstOrNull { it.key + "#" in file }?.let { throw EngineException(it.value) }
            if (silent) return emptyList()
            val kept = mutableListOf<TranscriptLine>()
            repeat(reports) { index ->
                val at = Duration.ofSeconds(index * 10L)
                if (at < resumeAt) return@repeat
                val batch = List(linesPerReport) { part ->
                    val speaker = if (part == 0) Speaker.Them else Speaker.Me
                    val id = if (part == 0) "stt-$index-$file" else "stt-$index-$part-$file"
                    val text = if (part == 0) "piece $index" else "piece $index/$part"
                    TranscriptLine(LineId(id), at, speaker, text, length = Duration.ofSeconds(5))
                }
                generated++
                onProgress(TranscriptionProgress((index + 1f) / reports, at.plusSeconds(10), batch))
                if (keepLines) kept += batch
                if (index == 0) stuck?.await()
            }
            return kept
        }
    }

    private class Sums(private val log: MutableList<String>) : Summarizer {
        var problem: EngineProblem? = null
        var during: suspend () -> Unit = {}

        override suspend fun summarize(lines: List<TranscriptLine>): CallSummary {
            problem?.let { throw EngineException(it) }
            log += "summarize ${lines.size}"
            during()
            return CallSummary(listOf("They called"), listOf("Ring back"))
        }
    }

    private class Disk : JobFile {
        var text: String? = null

        override fun read() = text

        override fun write(text: String) {
            this.text = text
        }
    }

    private class Holds : KeepAlive {
        var held = 0
        var begun = 0

        override fun begin() {
            held++
            begun++
        }

        override fun end() {
            held--
        }
    }

    private val data = FakeRepositories()
    private val disk = Disk()
    private val voicemailDisk = Disk()
    private val voicemailSummaries = VoicemailSummaryStore(voicemailDisk)
    private val log = mutableListOf<String>()
    private val speech = Speech(log)
    private val sums = Sums(log)
    private val callActive = MutableStateFlow(false)
    private val pluggedIn = MutableStateFlow(true)
    private val inHand = RecordingsInHand()
    private val holds = Holds()
    private val told = mutableListOf<WorkEvent>()
    private var settings: Reading<RecordingSettings> = Reading.Value(RecordingSettings())

    /** A process: the work over what is on disk. Cancel the job to stop it. */
    private fun TestScope.process(transcripts: TranscriptRepository = data.transcripts): Pair<AfterCallWork, Job> {
        val work = AfterCallWork(
            JobStore(disk),
            {
                WorkData(data.recordings, data.notes, transcripts) {
                    flowOf(SavedCall(Party.Hidden, START, Duration.ZERO))
                }
            },
            { settings },
            { speech },
            { sums },
            callActive,
            inHand,
            SequentialIds(),
            holds,
            { told += it },
            pluggedIn,
            messages = { data.messages },
            voicemailSummaries = voicemailSummaries,
        )
        return work to backgroundScope.launch { work.run() }
    }

    private suspend fun recorded(id: RecordingId = RECORDING, after: Long = 5, seconds: Long = 20) {
        data.notes.create(CALL, SavedCall(Party.Hidden, START, Duration.ZERO))
        data.recordings.put(
            Recording(
                id,
                CALL,
                START.plusSeconds(after),
                Duration.ofSeconds(seconds),
                FileRef("sealed-recording-${id.value}"),
                ConsentRecord.NoNotice(Duration.ZERO),
            ),
        )
    }

    private suspend fun notes() = checkNotNull(data.notes.notes(CALL).first())

    private suspend fun lines() = data.transcripts.lines(CALL).first()

    @Test
    fun aRecordingIsWrittenDownAndThenSummedUp() = runTest {
        recorded()
        val (work, _) = process()
        work.add(RECORDING, CALL)
        runCurrent()
        assertEquals(listOf("transcribe", "summarize 2"), log)
        // Times count from the start of the call, which the recording began five seconds into.
        assertEquals(listOf(5L, 15L), lines().map { it.at.seconds })
        assertEquals(listOf("They called"), notes().summary)
        assertEquals(listOf("Ring back"), notes().nextSteps.map { it.text })
        assertEquals(listOf<WorkEvent>(WorkEvent.Ready(CALL)), told)
        assertTrue(work.jobs.value.isEmpty())
        assertEquals(0, holds.held)
    }

    @Test
    fun nothingRunsDuringACall() = runTest {
        recorded()
        callActive.value = true
        val (work, _) = process()
        work.add(RECORDING, CALL)
        runCurrent()
        assertTrue(log.isEmpty())
        // Held from the call on, while Android still lets a service start.
        assertEquals(1, holds.held)
        callActive.value = false
        runCurrent()
        assertEquals(2, log.size)
        assertEquals(0, holds.held)
    }

    @Test
    fun aRecordingStillBeingMadeIsLeftAlone() = runTest {
        recorded()
        inHand.add(RECORDING)
        val (work, _) = process()
        work.add(RECORDING, CALL)
        runCurrent()
        assertTrue(log.isEmpty())
        assertEquals(0, holds.begun)
        inHand.remove(RECORDING)
        work.kick()
        runCurrent()
        assertEquals(2, log.size)
    }

    @Test
    fun workGoesOnWhereItWasAfterTheProcessStops() = runTest {
        recorded()
        speech.stuck = CompletableDeferred()
        val (work, first) = process()
        work.add(RECORDING, CALL)
        runCurrent()
        assertEquals(1, lines().size)
        assertEquals(Duration.ofSeconds(10), JobStore(disk).find(RECORDING)?.doneUpTo)
        first.cancel()
        runCurrent()

        speech.stuck = null
        process()
        runCurrent()
        assertEquals(listOf(Duration.ZERO, Duration.ofSeconds(10)), speech.resumed)
        assertEquals(listOf("piece 0", "piece 1"), lines().map { it.text })
        assertEquals(listOf("They called"), notes().summary)
        assertTrue(JobStore(disk).jobs.value.isEmpty())
    }

    @Test
    fun aSlowWriterHoldsBackLongAudioAndAnInterruptedBatchReplaysWithoutDuplicates() = runTest {
        recorded(seconds = 1_000)
        speech.reports = 100
        speech.linesPerReport = 2
        settings = Reading.Value(RecordingSettings(summarize = false))
        val blocked = CompletableDeferred<Unit>()
        val slow = object : TranscriptRepository by data.transcripts {
            override suspend fun append(id: CallId, line: TranscriptLine, proof: TranscriptProof) {
                delay(20)
                if (line.text == "piece 1/1") blocked.await()
                data.transcripts.append(id, line, proof)
            }
        }
        val (work, first) = process(slow)
        work.add(RECORDING, CALL)
        runCurrent()
        assertEquals(1, speech.generated)
        assertEquals(Duration.ZERO, JobStore(disk).find(RECORDING)?.doneUpTo)
        advanceTimeBy(100)
        runCurrent()
        assertEquals(2, speech.generated)
        assertEquals(Duration.ofSeconds(10), JobStore(disk).find(RECORDING)?.doneUpTo)
        assertEquals(listOf("piece 0", "piece 0/1", "piece 1"), lines().map { it.text })

        first.cancel()
        runCurrent()
        process()
        runCurrent()
        assertEquals(listOf(Duration.ZERO, Duration.ofSeconds(10)), speech.resumed)
        assertEquals(101, speech.generated)
        assertEquals((0 until 100).flatMap { listOf("piece $it", "piece $it/1") }, lines().map { it.text })
        assertTrue(JobStore(disk).jobs.value.isEmpty())
    }

    @Test
    fun workThatKeepsStoppingTheProcessWaitsForTheUser() = runTest {
        recorded()
        disk.write("")
        val store = JobStore(disk)
        store.add(AfterCallJob(RECORDING, CALL, attempts = MAX_ATTEMPTS))
        val (work, _) = process()
        runCurrent()
        assertTrue(log.isEmpty())
        assertEquals(WorkProblem.Failed, work.jobs.value.single().problem)
        work.retry(CALL)
        runCurrent()
        assertEquals(2, log.size)
    }

    @Test
    fun aMissingModelWaitsUntilOneIsImported() = runTest {
        recorded()
        sums.problem = EngineProblem.ModelMissing(ModelKind.Summary)
        val (work, _) = process()
        work.add(RECORDING, CALL)
        runCurrent()
        assertEquals(2, lines().size)
        assertEquals(WorkProblem.NoSummaryModel, work.jobs.value.single().problem)
        assertEquals(listOf<WorkEvent>(WorkEvent.Waiting(CALL, WorkProblem.NoSummaryModel)), told)
        assertEquals(0, holds.held)

        // Another model changes nothing.
        work.modelsChanged(setOf(ModelKind.Transcription))
        runCurrent()
        assertEquals(1, told.size)

        sums.problem = null
        work.modelsChanged(setOf(ModelKind.Summary))
        runCurrent()
        // The transcript is not made again.
        assertEquals(listOf("transcribe", "summarize 2"), log)
        assertTrue(work.jobs.value.isEmpty())
    }

    @Test
    fun interruptedWorkRunsAgain() = runTest {
        recorded()
        speech.problem = EngineProblem.Interrupted
        val (work, _) = process()
        work.add(RECORDING, CALL)
        advanceTimeBy(10_000)
        runCurrent()
        assertNull(work.jobs.value.single().problem)
        assertEquals(0, work.jobs.value.single().attempts)
        speech.problem = null
        advanceTimeBy(3_000)
        runCurrent()
        assertTrue(work.jobs.value.isEmpty())
    }

    @Test
    fun aRecordingDeletedMidwayEndsItsWork() = runTest {
        recorded()
        speech.stuck = CompletableDeferred()
        val (work, _) = process()
        work.add(RECORDING, CALL)
        runCurrent()
        data.recordings.delete(RECORDING)
        speech.stuck?.complete(Unit)
        runCurrent()
        assertEquals(1, lines().size)
        assertTrue(work.jobs.value.isEmpty())
        assertTrue(notes().summary.isEmpty())
    }

    @Test
    fun theUsersOwnSummaryAndStepsStay() = runTest {
        recorded()
        data.notes.apply(CALL, NotesEdit.AddStep(NextStep(StepId("mine"), "Send the form")))
        sums.during = { data.notes.apply(CALL, NotesEdit.AddSummaryPoint("My words")) }
        val (work, _) = process()
        work.add(RECORDING, CALL)
        runCurrent()
        assertEquals(listOf("My words"), notes().summary)
        assertEquals(listOf("Send the form"), notes().nextSteps.map { it.text })
        assertTrue(work.jobs.value.isEmpty())
    }

    @Test
    fun twoRecordingsOfACallAreBothWrittenDownBeforeOneSummary() = runTest {
        recorded()
        recorded(RecordingId("recording-2"), after = 40)
        callActive.value = true
        val (work, _) = process()
        work.add(RECORDING, CALL)
        work.add(RecordingId("recording-2"), CALL)
        callActive.value = false
        runCurrent()
        assertEquals(listOf("transcribe", "transcribe", "summarize 4"), log)
    }

    @Test
    fun deletingARecordingThatWaitsFreesTheSummaryOfTheOthers() = runTest {
        recorded()
        recorded(SECOND, after = 40)
        speech.failing[SECOND.value] = EngineProblem.Failed
        val (work, _) = process()
        work.add(RECORDING, CALL)
        work.add(SECOND, CALL)
        runCurrent()
        // The second was tried and failed, and the summary waits for it.
        assertEquals(listOf("transcribe", "transcribe"), log)

        data.recordings.delete(SECOND)
        runCurrent()

        assertEquals(listOf("transcribe", "transcribe", "summarize 2"), log)
        assertTrue(work.jobs.value.isEmpty())
    }

    @Test
    fun discardingACallEndsItsWaitingWorkWithoutAWordMore() = runTest {
        recorded()
        sums.problem = EngineProblem.ModelMissing(ModelKind.Summary)
        val (work, _) = process()
        work.add(RECORDING, CALL)
        runCurrent()

        data.recordings.delete(RECORDING)
        data.transcripts.delete(CALL)
        data.notes.delete(CALL)
        runCurrent()

        assertTrue(work.jobs.value.isEmpty())
        assertEquals(listOf<WorkEvent>(WorkEvent.Waiting(CALL, WorkProblem.NoSummaryModel)), told)
    }

    @Test
    fun liveWordsOfARecordingStayUntilItsOwnAreMade() = runTest {
        recorded()
        recorded(SECOND, after = 40)
        listOf("live-first" to 6L, "live-second" to 42L).forEach { (id, at) ->
            val heard = TranscriptLine(
                LineId(id),
                Duration.ofSeconds(at),
                Speaker.Them,
                id,
                length = Duration.ofSeconds(1),
            )
            data.transcripts.append(CALL, heard, TranscriptProof.StoredRecording(RECORDING))
        }
        speech.failing[SECOND.value] = EngineProblem.UnreadableAudio
        val (work, _) = process()
        work.add(RECORDING, CALL)
        work.add(SECOND, CALL)
        runCurrent()

        assertEquals(listOf("piece 0", "piece 1", "live-second"), lines().map { it.text })
        // The summary uses only the offline transcript lines, not live captions.
        assertEquals(listOf("transcribe", "transcribe", "summarize 2"), log)
    }

    @Test
    fun aLiveLineTheUserCorrectedIsNotReplacedByTheWrittenOnes() = runTest {
        recorded()
        val heard = TranscriptLine(LineId("live-first"), Duration.ofSeconds(6), Speaker.Them, "heard", "meant")
        data.transcripts.append(CALL, heard, TranscriptProof.StoredRecording(RECORDING))
        val (work, _) = process()
        work.add(RECORDING, CALL)
        runCurrent()

        // The written lines come, and the user's correction stays beside them.
        assertTrue(lines().any { it.id == LineId("live-first") && it.correction == "meant" })
        assertTrue(lines().any { it.text == "piece 0" })
    }

    @Test
    fun reconciliationKeepsAnEditAndHighlightMadeAfterItsRead() = runTest {
        recorded()
        heardLive("live-corrected", 6)
        heardLive("live-marked", 7)
        heardLive("live-obsolete", 8)
        val corrected = LineId("live-corrected")
        val marked = LineId("live-marked")
        var scans = 0
        val duringRead = object : TranscriptRepository by data.transcripts {
            override fun lineBatches(id: CallId): Flow<List<TranscriptLine>> {
                val isCandidateScan = ++scans == 1
                return data.transcripts.lineBatches(id).map { snapshot ->
                    if (isCandidateScan) {
                        assertTrue(data.transcripts.correct(CALL, corrected, "my correction"))
                        assertTrue(data.notes.apply(CALL, NotesEdit.SetHighlight(marked, true)))
                        heardLive("live-concurrent", 9)
                    }
                    snapshot
                }
            }
        }
        val (work, _) = process(duringRead)
        work.add(RECORDING, CALL)
        runCurrent()

        assertEquals(
            listOf("piece 0", "my correction", "live-marked", "live-concurrent", "piece 1"),
            lines().map { it.shownText },
        )
        assertEquals(setOf(marked), notes().highlights)
    }

    private suspend fun heardLive(id: String, at: Long, speaker: Speaker = Speaker.Them, seconds: Long? = 1) {
        val line = TranscriptLine(
            LineId(id),
            Duration.ofSeconds(at),
            speaker,
            id,
            length = seconds?.let(Duration::ofSeconds),
        )
        data.transcripts.append(CALL, line, TranscriptProof.StoredRecording(RECORDING))
    }

    @Test
    fun offlinePassReplacesAllLiveAndGapLinesInRecordingBeforeSummary() = runTest {
        recorded()
        heardLive("live-covered", 6)
        heardLive("live-overhang", 9, seconds = 2)
        heardLive("live-other-side", 6, Speaker.Me)
        heardLive("live-between", 10)
        heardLive("live-after", 26)
        heardLive("live-before", 4)
        heardLive("${GAP_LINE_PREFIX}covered", 6, seconds = 2)
        heardLive("${GAP_LINE_PREFIX}long", 6, seconds = 10)
        heardLive("${GAP_LINE_PREFIX}other-side", 6, Speaker.Me, seconds = 1)
        heardLive("${GAP_LINE_PREFIX}old-without-length", 6, seconds = null)
        heardLive("live-old-without-length", 6, seconds = null)
        val (work, _) = process()
        work.add(RECORDING, CALL)
        runCurrent()

        assertEquals(
            listOf(
                "live-before",
                "piece 0",
                "piece 1",
                "live-after",
            ),
            lines().map { it.text },
        )
        // Summary only sees the offline after-call transcript lines, never live lines.
        assertEquals(listOf("transcribe", "summarize 2"), log)
    }

    @Test
    fun anEmptyRecognitionDropsLiveWordsAndGapsAndSkipsSummary() = runTest {
        recorded()
        heardLive("live-words", 6)
        heardLive("${GAP_LINE_PREFIX}first", 8, seconds = 2)
        speech.silent = true
        val (work, _) = process()
        work.add(RECORDING, CALL)
        runCurrent()

        assertTrue(lines().isEmpty())
        assertEquals(listOf("transcribe"), log)
    }

    @Test
    fun aRecordingWithoutWordsCanBeAskedForBesideOneThatHasThem() = runTest {
        recorded()
        recorded(SECOND, after = 40)
        val recordings = data.recordings.forCall(CALL).first()
        val said = listOf(TranscriptLine(LineId("one"), Duration.ofSeconds(6), Speaker.Them, "Hello"))

        assertEquals(listOf(SECOND), unwritten(recordings, said, START))
        assertEquals(listOf(RECORDING, SECOND), unwritten(recordings, emptyList(), START))
        // One still being made is not offered.
        val making = recordings.map { it.copy(duration = Duration.ZERO, complete = false) }
        assertTrue(unwritten(making, said, START).isEmpty())
    }

    @Test
    fun turnedOffMeansNotMade() = runTest {
        recorded()
        settings = Reading.Value(RecordingSettings(summarize = false))
        val (work, _) = process()
        work.add(RECORDING, CALL)
        runCurrent()
        assertEquals(listOf("transcribe"), log)
        settings = Reading.Value(RecordingSettings(transcribe = false, summarize = false))
        recorded(RecordingId("recording-2"))
        work.add(RecordingId("recording-2"), CALL)
        runCurrent()
        assertEquals(listOf("transcribe"), log)
        assertTrue(work.jobs.value.isEmpty())
        // Asked for by hand, it is made.
        work.ask(RecordingId("recording-2"), CALL)
        runCurrent()
        assertEquals(listOf("transcribe", "transcribe"), log)
    }

    @Test
    fun theJobFileKeepsEveryFieldAndDropsWhatItCannotRead() {
        val job = AfterCallJob(
            RECORDING,
            CALL,
            WorkStage.Summarize,
            Duration.ofMillis(1234),
            2,
            WorkProblem.NotEnoughMemory,
            asked = true,
        )
        JobStore(disk).add(job)
        assertEquals(listOf(job), JobStore(disk).jobs.value)
        disk.text = disk.text + "nonsense\n"
        assertEquals(listOf(job), JobStore(disk).jobs.value)
        disk.text = "another file"
        assertTrue(JobStore(disk).jobs.value.isEmpty())
    }

    @Test
    fun theNotesSayWhatIsLeft() {
        val recording = Recording(
            RECORDING,
            CALL,
            START,
            Duration.ofSeconds(3),
            FileRef("sealed-recording-1"),
            ConsentRecord.NoNotice(Duration.ZERO),
            complete = false,
        )
        assertEquals(
            listOf(CallWorkLine.CutShort, CallWorkLine.NotWritten(listOf(RECORDING))),
            callWorkLines(CALL, emptyList(), null, listOf(recording), unwritten = listOf(RECORDING)),
        )
        val waiting = AfterCallJob(RECORDING, CALL, problem = WorkProblem.NoTranscriptionModel)
        assertEquals(
            listOf<CallWorkLine>(CallWorkLine.Waiting(WorkProblem.NoTranscriptionModel)),
            callWorkLines(CALL, listOf(waiting), null, listOf(recording.copy(complete = true)), listOf(RECORDING)),
        )
        assertEquals(
            listOf<CallWorkLine>(CallWorkLine.Working(WorkStage.Transcribe, 40)),
            callWorkLines(
                CALL,
                listOf(waiting),
                WorkProgress(CALL, WorkStage.Transcribe, 0.4f),
                listOf(recording.copy(complete = true)),
                unwritten = emptyList(),
            ),
        )
        val queuedSummary = AfterCallJob(RECORDING, CALL, stage = WorkStage.Summarize)
        assertEquals(
            listOf<CallWorkLine>(CallWorkLine.WaitingForPower),
            callWorkLines(
                CALL,
                listOf(queuedSummary),
                null,
                listOf(recording.copy(complete = true)),
                unwritten = emptyList(),
                pluggedIn = false,
            ),
        )
        assertEquals(
            listOf<CallWorkLine>(CallWorkLine.Queued),
            callWorkLines(
                CALL,
                listOf(queuedSummary.copy(summarizeNow = true)),
                null,
                listOf(recording.copy(complete = true)),
                unwritten = emptyList(),
                pluggedIn = false,
            ),
        )
    }

    @Test
    fun summaryWaitsInQueueUntilPluggedIn() = runTest {
        pluggedIn.value = false
        recorded()
        val (work, _) = process()
        work.add(RECORDING, CALL)
        runCurrent()

        // Transcription ran immediately; summary stays queued without holding the foreground service.
        assertEquals(listOf("transcribe"), log)
        assertEquals(WorkStage.Summarize, work.jobs.value.single().stage)
        assertEquals(0, holds.held)

        // Plugging in kicks the queue and runs the summary automatically.
        pluggedIn.value = true
        runCurrent()

        assertEquals(listOf("transcribe", "summarize 2"), log)
        assertTrue(work.jobs.value.isEmpty())
        assertEquals(0, holds.held)
    }

    @Test
    fun summarizeNowOverridesUnpluggedDeferralPerCall() = runTest {
        pluggedIn.value = false
        recorded()
        val (work, _) = process()
        work.add(RECORDING, CALL)
        runCurrent()

        assertEquals(listOf("transcribe"), log)
        assertEquals(WorkStage.Summarize, work.jobs.value.single().stage)

        work.summarizeNow(CALL)
        runCurrent()

        assertEquals(listOf("transcribe", "summarize 2"), log)
        assertTrue(work.jobs.value.isEmpty())
        assertEquals(listOf("They called"), notes().summary)
    }

    @Test
    fun voicemailSummaryWaitsUntilPluggedInAndPersists() = runTest {
        pluggedIn.value = false
        val vmId = MessageId("vm:42")
        data.messages.put(
            VoiceMessage(
                id = vmId,
                party = Party.Hidden,
                receivedAt = START,
                duration = Duration.ofSeconds(15),
                origin = MessageOrigin.CarrierVoicemail,
                transcript = "Hi, please call the clinic back tomorrow morning.",
            ),
        )
        val (work, _) = process()
        work.queueVoicemail(vmId)
        runCurrent()

        assertTrue(log.isEmpty())
        assertEquals(WorkStage.SummarizeVoicemail, work.jobs.value.single().stage)
        assertNull(voicemailSummaries.find(vmId))
        assertEquals(0, holds.held)

        pluggedIn.value = true
        runCurrent()

        assertEquals(listOf("summarize 1"), log)
        assertTrue(work.jobs.value.isEmpty())
        val saved = voicemailSummaries.find(vmId)
        assertEquals(listOf("They called"), saved?.points)
        assertEquals(listOf(VoicemailTodo("Ring back")), saved?.todos)
        assertEquals(0, holds.held)
    }

    @Test
    fun callAndVoicemailSummariesRunInStrictFifoOrderWhenPluggedIn() = runTest {
        pluggedIn.value = false
        val callA = CallId("live:a")
        val recA = RecordingId("rec-a")
        val callC = CallId("live:c")
        val recC = RecordingId("rec-c")
        val vmB = MessageId("vm:b")

        data.notes.create(callA, SavedCall(Party.Hidden, START, Duration.ZERO))
        data.recordings.put(
            Recording(recA, callA, START, Duration.ofSeconds(10), FileRef("f-a"), ConsentRecord.NoNotice(Duration.ZERO)),
        )
        data.transcripts.append(
            callA,
            TranscriptLine(LineId("stt-a"), Duration.ZERO, Speaker.Them, "Call A transcript"),
            TranscriptProof.StoredRecording(recA),
        )

        data.messages.put(
            VoiceMessage(
                id = vmB,
                party = Party.Hidden,
                receivedAt = START.plusSeconds(10),
                duration = Duration.ofSeconds(10),
                origin = MessageOrigin.CarrierVoicemail,
                transcript = "Voicemail B transcript",
            ),
        )

        data.notes.create(callC, SavedCall(Party.Hidden, START.plusSeconds(20), Duration.ZERO))
        data.recordings.put(
            Recording(recC, callC, START.plusSeconds(20), Duration.ofSeconds(10), FileRef("f-c"), ConsentRecord.NoNotice(Duration.ZERO)),
        )
        data.transcripts.append(
            callC,
            TranscriptLine(LineId("stt-c"), Duration.ZERO, Speaker.Them, "Call C transcript"),
            TranscriptProof.StoredRecording(recC),
        )

        val order = mutableListOf<String>()
        val fifoSums = object : Summarizer {
            override suspend fun summarize(lines: List<TranscriptLine>): CallSummary {
                order += lines.first().text
                return CallSummary(listOf("Summary of ${lines.first().text}"), emptyList())
            }
        }
        val store = JobStore(disk)
        store.add(AfterCallJob(recA, callA, stage = WorkStage.Summarize))
        store.add(AfterCallJob(voicemailJobKey(vmB), voicemailCallKey(vmB), stage = WorkStage.SummarizeVoicemail))
        store.add(AfterCallJob(recC, callC, stage = WorkStage.Summarize))

        val work = AfterCallWork(
            store = store,
            data = { WorkData(data.recordings, data.notes, data.transcripts) { flowOf(SavedCall(Party.Hidden, START, Duration.ZERO)) } },
            settings = { settings },
            speech = { speech },
            summarizer = { fifoSums },
            callActive = callActive,
            inHand = inHand,
            ids = SequentialIds(),
            keep = holds,
            tell = { told += it },
            pluggedIn = pluggedIn,
            messages = { data.messages },
            voicemailSummaries = voicemailSummaries,
        )
        backgroundScope.launch { work.run() }
        runCurrent()

        assertTrue(order.isEmpty())

        pluggedIn.value = true
        runCurrent()

        assertEquals(
            listOf("Call A transcript", "Voicemail B transcript", "Call C transcript"),
            order,
        )
        assertTrue(work.jobs.value.isEmpty())
    }

    @Test
    fun summarizeVoicemailNowOverridesUnpluggedDeferral() = runTest {
        pluggedIn.value = false
        val vm1 = MessageId("vm:1")
        val vm2 = MessageId("vm:2")
        data.messages.put(
            VoiceMessage(vm1, Party.Hidden, START, Duration.ofSeconds(10), MessageOrigin.CarrierVoicemail, transcript = "First voicemail"),
        )
        data.messages.put(
            VoiceMessage(vm2, Party.Hidden, START.plusSeconds(5), Duration.ofSeconds(10), MessageOrigin.CarrierVoicemail, transcript = "Second voicemail"),
        )
        val (work, _) = process()
        work.queueVoicemail(vm1)
        work.queueVoicemail(vm2)
        runCurrent()

        assertTrue(log.isEmpty())

        work.summarizeVoicemailNow(vm2)
        runCurrent()

        assertEquals(listOf("summarize 1"), log)
        assertNull(voicemailSummaries.find(vm1))
        assertEquals(listOf("They called"), voicemailSummaries.find(vm2)?.points)
        assertEquals(listOf(voicemailJobKey(vm1)), work.jobs.value.map { it.recording })
    }

    @Test
    fun voicemailSummaryStoreRoundTripsAndTogglesTodos() {
        val file = Disk()
        val id = MessageId("vm:99")
        val store = VoicemailSummaryStore(file)
        store.save(
            SavedVoicemailSummary(
                id = id,
                points = listOf("Dentist appointment confirmed\tfor Friday"),
                todos = listOf(VoicemailTodo("Bring insurance card", done = false)),
            ),
        )
        store.toggleTodo(id, 0)

        val reloaded = VoicemailSummaryStore(file)
        assertEquals(
            SavedVoicemailSummary(
                id = id,
                points = listOf("Dentist appointment confirmed\tfor Friday"),
                todos = listOf(VoicemailTodo("Bring insurance card", done = true)),
            ),
            reloaded.find(id),
        )
    }

    @Test
    fun labelRefinementWaitsUntilPluggedInAndReplacesProvisionalLabels() = runTest {
        pluggedIn.value = false
        val labelStore = SummaryLabelStore(Disk())
        val scamMsg = MessageId("vm:scam")
        val urgentMsg = MessageId("vm:real-urgent")
        voicemailSummaries.save(
            SavedVoicemailSummary(
                id = scamMsg,
                points = listOf("Tax relief program final attempt before expiring"),
                todos = emptyList(),
            ),
        )
        voicemailSummaries.save(
            SavedVoicemailSummary(
                id = urgentMsg,
                points = listOf("Power outage at home, electrician needs callback today"),
                todos = listOf(VoicemailTodo("Call electrician immediately")),
            ),
        )
        val scamKey = SummaryLabelStore.messageKey(scamMsg)
        val urgentKey = SummaryLabelStore.messageKey(urgentMsg)
        labelStore.saveGenerated(scamKey, setOf(dev.smartdialer.model.SummaryLabel.Urgent), "h1", urgentNotified = false)
        labelStore.saveGenerated(urgentKey, setOf(dev.smartdialer.model.SummaryLabel.Urgent), "h2", urgentNotified = false)

        val urgentNotified = mutableListOf<MessageId>()
        val fakeRefiner = object : dev.smartdialer.domain.speech.LabelRefiner {
            override fun isInstalled() = true
            override suspend fun refineLabels(
                summaryText: String,
                customLabels: List<dev.smartdialer.model.CustomLabel>,
            ): dev.smartdialer.domain.speech.RefinedLabels =
                if ("tax relief" in summaryText.lowercase()) {
                    dev.smartdialer.domain.speech.RefinedLabels(setOf(dev.smartdialer.model.SummaryLabel.Spam))
                } else {
                    dev.smartdialer.domain.speech.RefinedLabels(
                        setOf(dev.smartdialer.model.SummaryLabel.Urgent, dev.smartdialer.model.SummaryLabel.FollowUp),
                    )
                }
        }

        val work = AfterCallWork(
            store = JobStore(disk),
            data = { WorkData(data.recordings, data.notes, data.transcripts) { flowOf(SavedCall(Party.Hidden, START, Duration.ZERO)) } },
            settings = { settings },
            speech = { speech },
            summarizer = { sums },
            callActive = callActive,
            inHand = inHand,
            ids = SequentialIds(),
            keep = holds,
            tell = { told += it },
            pluggedIn = pluggedIn,
            messages = { data.messages },
            voicemailSummaries = voicemailSummaries,
            labelRefiner = { fakeRefiner },
            summaryLabelStore = labelStore,
            notifyUrgentMessage = { id, _ -> urgentNotified += id },
        )
        backgroundScope.launch { work.run() }
        runCurrent()

        work.queueLabelRefinement(scamKey)
        work.queueLabelRefinement(urgentKey)
        runCurrent()

        // Deferred while unplugged; provisional labels stay untouched and no urgent alert fires yet.
        assertEquals(2, work.jobs.value.size)
        assertTrue(work.jobs.value.all { it.stage == WorkStage.RefineLabels })
        assertTrue(urgentNotified.isEmpty())

        // Plugging in runs Gemma refinement in FIFO order.
        pluggedIn.value = true
        runCurrent()

        assertTrue(work.jobs.value.isEmpty())
        assertEquals(setOf(dev.smartdialer.model.SummaryLabel.Spam), labelStore.findMessage(scamMsg)?.labels)
        assertEquals(
            setOf(dev.smartdialer.model.SummaryLabel.Urgent, dev.smartdialer.model.SummaryLabel.FollowUp),
            labelStore.findMessage(urgentMsg)?.labels,
        )
        // Only the confirmed non-spam Urgent item fires a notification.
        assertEquals(listOf(urgentMsg), urgentNotified)
    }
}
