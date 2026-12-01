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
import dev.smartdialer.feature.calls.LiveWordsProblem
import dev.smartdialer.model.AudioRoute
import dev.smartdialer.model.AudioRouteId
import dev.smartdialer.model.AudioRouteKind
import dev.smartdialer.model.CallAudio
import dev.smartdialer.model.CallDirection
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.LineId
import dev.smartdialer.model.ModelKind
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.platform.audio.CallOutput
import dev.smartdialer.platform.audio.store.RecordingFiles
import dev.smartdialer.storage.db.MediaFiles
import dev.smartdialer.testing.data.FakeRepositories
import dev.smartdialer.testing.platform.TestTimeSource
import dev.smartdialer.testing.recording.FakeConnectedAt
import dev.smartdialer.testing.recording.grantRecording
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

private val ID = CallId("live:1")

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
                    java.time.Duration.ZERO,
                    speaker,
                    "$speaker $number",
                )
                emit(TranscriptEvent.Final(line))
            }
        }

        override suspend fun transcribe(
            audio: AudioSource,
            resumeAt: java.time.Duration,
            onProgress: (TranscriptionProgress) -> Unit,
        ): List<TranscriptLine> = emptyList()
    }

    private fun TestScope.words(ear: Ear, data: FakeRepositories) = LiveWords(
        { ear },
        data.repositories.transcripts,
        CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)),
        UnconfinedTestDispatcher(testScheduler),
        TestTimeSource(testScheduler, FakeConnectedAt.plusSeconds(30)),
    )

    private fun sound() = CallAudioChunk(ByteArray(640), 16_000, side = AudioSide.Them)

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
}
