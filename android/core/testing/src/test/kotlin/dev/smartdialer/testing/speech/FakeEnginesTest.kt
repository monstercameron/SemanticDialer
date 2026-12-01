package dev.smartdialer.testing.speech

import dev.smartdialer.domain.speech.AudioChunk
import dev.smartdialer.domain.speech.AudioSide
import dev.smartdialer.domain.speech.AudioSource
import dev.smartdialer.domain.speech.DeleteResult
import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.domain.speech.ImportRejection
import dev.smartdialer.domain.speech.ImportResult
import dev.smartdialer.domain.speech.ModelCoordinator
import dev.smartdialer.domain.speech.TranscriptEvent
import dev.smartdialer.domain.speech.TranscriptionProgress
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.LineId
import dev.smartdialer.model.ModelKind
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.Instant

private fun line(id: String, seconds: Long) = TranscriptLine(LineId(id), Duration.ofSeconds(seconds), Speaker.Them, id)

@OptIn(ExperimentalCoroutinesApi::class)
class FakeEnginesTest {
    private val side = AudioSource(listOf(AudioSide(FileRef("them"), Speaker.Them)))

    @Test
    fun liveWordsGrowAndAreFinishedWhenTheAudioEnds() = runTest {
        val engine = FakeSpeechToText(mapOf(Speaker.Them to listOf("Hello there", "It is me")))
        val audio = flow { repeat(3) { emit(AudioChunk(FloatArray(1_600), 16_000)) } }
        val events = engine.live(audio, Speaker.Them).toList()
        val texts = events.map {
            when (it) {
                is TranscriptEvent.Partial -> "~${it.line.text}"
                is TranscriptEvent.Final -> it.line.text
                is TranscriptEvent.Skipped -> "skipped"
            }
        }
        assertEquals(listOf("~Hello", "Hello there", "~It", "It"), texts)
        assertEquals(Duration.ofMillis(200), (events.last() as TranscriptEvent.Final).line.at)
    }

    @Test
    fun cancelledTranscriptionResumesWhereItStopped() = runTest {
        val lines = listOf(line("a", 0), line("b", 4), line("c", 9))
        val engine = FakeSpeechToText(recorded = lines, stepMillis = 100)
        val reports = mutableListOf<TranscriptionProgress>()
        val work = launch { engine.transcribe(side) { reports += it } }
        advanceTimeBy(250)
        work.cancelAndJoin()
        assertEquals(lines.take(2), reports.flatMap { it.lines })
        assertEquals(listOf(lines[2]), engine.transcribe(side, resumeAt = reports.last().doneUpTo))
    }

    @Test
    fun aVoiceNeverLeavesAWordOut() = runTest {
        val voice = FakeVoice(unknownWords = setOf("Zyx"))
        assertEquals(2, voice.speak("Hello there.", null).toList().size)
        val problem = try {
            voice.speak("Hello Zyx", null).first()
            null
        } catch (failed: EngineException) {
            failed.problem
        }
        assertEquals(EngineProblem.UnsupportedWords(listOf("Zyx")), problem)
    }

    @Test
    fun aModelInUseCannotBeReplacedOrDeleted() = runTest {
        val models = FakeModels()
        val coordinator = ModelCoordinator(MutableStateFlow(false))
        val store = InMemoryModelStore({ Instant.EPOCH }, inUse = { coordinator.loaded.value })
        val pick = listOf(FileRef("pick"))
        val first = store.import(pick, ModelKind.Voice) as ImportResult.Imported
        coordinator.use(models.slot(ModelKind.Voice)) {
            assertEquals(ImportResult.Rejected(ImportRejection.InUse), store.import(pick, ModelKind.Voice))
            assertEquals(DeleteResult.InUse, store.delete(first.model.id))
        }
        assertEquals(listOf("load Voice", "close Voice"), models.history)
        assertEquals(DeleteResult.Deleted, store.delete(first.model.id))
        assertEquals(DeleteResult.NotFound, store.delete(first.model.id))
    }

    @Test
    fun aCancelledImportLeavesNothing() = runTest {
        val store = InMemoryModelStore({ Instant.EPOCH }, stepMillis = 100)
        val work = launch { store.import(listOf(FileRef("pick")), ModelKind.Summary) }
        advanceTimeBy(250)
        work.cancelAndJoin()
        assertEquals(emptyList<Any>(), store.models().first())
    }
}
