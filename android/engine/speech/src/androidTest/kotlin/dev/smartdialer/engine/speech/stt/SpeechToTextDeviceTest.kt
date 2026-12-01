package dev.smartdialer.engine.speech.stt

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.domain.speech.AudioChunk
import dev.smartdialer.domain.speech.AudioSide
import dev.smartdialer.domain.speech.AudioSource
import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.domain.speech.ModelCoordinator
import dev.smartdialer.domain.speech.SpeechToText
import dev.smartdialer.domain.speech.TranscriptEvent
import dev.smartdialer.domain.speech.TranscriptionProgress
import dev.smartdialer.domain.translation.Language
import dev.smartdialer.engine.speech.models.IMPORT_MARKER
import dev.smartdialer.engine.speech.models.InstalledModels
import dev.smartdialer.engine.speech.models.ModelCatalog
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.ModelKind
import dev.smartdialer.model.Speaker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Duration

private const val TAG = "SttDeviceTest"
private const val SOUND = "test_wavs/en.wav"
private const val SPANISH_SOUND = "test_wavs/es.wav"
private const val TIMEOUT_MILLIS = 180_000L

/** Words that almost any Spanish sentence has. */
private val SPANISH_WORDS = Regex("""\b(de|la|el|que|en|y|un|una|los|las|es|se|no|por|con|para|del|al|lo|su)\b""")

/**
 * The real runtimes with the real models, on a phone or emulator. The tests that need a model are
 * skipped when it is not there. Models are not part of the test app: put them in its storage, in one
 * folder for each, named by its catalog id, beside the Parakeet package's `test_wavs` folder (its
 * recordings state no license, so they are not copied into this project):
 *
 *     models/moonshine-v2-small-streaming-en-26.11.02/   the eight Moonshine files
 *     models/parakeet-tdt-0.6b-v3-int8/                  the four Parakeet files and silero_vad.onnx
 *     models/test_wavs/en.wav, es.wav
 *
 * `models` is looked for in the app's `files` folder, then in its folder on shared storage; the
 * instrumentation argument `modelsDir` names another. Install the test app with `adb install`:
 * Gradle's connected test task removes it, and the models with it, when it is done.
 */
@RunWith(AndroidJUnit4::class)
class SpeechToTextDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val dispatchers = AppDispatchers(Dispatchers.Main, Dispatchers.IO, Dispatchers.Default)
    private val coordinator = ModelCoordinator(MutableStateFlow(false))
    private val catalog = ModelCatalog.builtIn

    private val roots: List<File> = listOfNotNull(
        InstrumentationRegistry.getArguments().getString("modelsDir")?.let(::File),
        File(context.filesDir, "models"),
        context.getExternalFilesDir(null)?.let { File(it, "models") },
    )

    private fun engine(root: File): SpeechToText = androidSpeechToText(
        context,
        coordinator,
        dispatchers,
        wavRecordings { File(root, it.value) },
        modelsRoot = root,
    )

    /** The folder holding the model of [kind] and the test sound [sound], or skips the test. */
    private fun rootWith(kind: ModelKind, sound: String = SOUND): File {
        val model = checkNotNull(catalog.forKind(kind))
        val root = roots.firstOrNull { root ->
            val folder = File(root, model.id.value)
            model.files.all { File(folder, it.name).length() == it.sizeBytes } && File(root, sound).isFile
        }
        assumeTrue(
            "SKIPPED: no ${model.name} and $sound. Put the files in <root>/${model.id.value}/ and " +
                "<root>/$sound, where <root> is one of $roots.",
            root != null,
        )
        checkNotNull(root)
        // Files put there by hand lack the mark of an import.
        val marker = File(File(root, model.id.value), IMPORT_MARKER)
        if (!marker.exists()) marker.writeText(System.currentTimeMillis().toString())
        assertTrue(InstalledModels(root, catalog).directory(kind) != null)
        return root
    }

    @Test
    fun writesDownARecordingWithParakeet() = runBlocking {
        val root = rootWith(ModelKind.Transcription)
        val audio = AudioSource(listOf(AudioSide(FileRef(SOUND), Speaker.Them)))
        val reports = mutableListOf<TranscriptionProgress>()
        val engine = engine(root)

        val lines = withTimeout(TIMEOUT_MILLIS) { engine.transcribe(audio, onProgress = reports::add) }

        Log.i(TAG, "Parakeet: ${lines.joinToString(" | ") { it.text }}")
        assertTrue("Heard: $lines", lines.joinToString(" ") { it.text }.split(' ').size >= 3)
        assertTrue(lines.all { it.speaker == Speaker.Them })
        assertEquals(1f, reports.last().fraction)
        assertEquals(emptyList<Any>(), engine.transcribe(audio, resumeAt = reports.last().doneUpTo))
        assertEquals(emptySet<ModelKind>(), coordinator.loaded.value)
    }

    @Test
    fun writesDownLiveSoundWithMoonshine() = runBlocking {
        val root = rootWith(ModelKind.LiveTranscription)
        val recording = WavRecording(File(root, SOUND))
        val samples = recording.use {
            FloatArray(it.frameCount.toInt()).also { into -> recording.read(0, into, into.size) }
        }
        val rate = recording.sampleRate
        val step = rate / 10
        // At the pace of a call, with a second of silence to end the last sentence.
        val audio = flow {
            for (from in 0 until samples.size + rate step step) {
                val piece = FloatArray(step) { samples.getOrElse(from + it) { 0f } }
                emit(AudioChunk(piece, rate))
                delay(100)
            }
        }

        val events = withTimeout(TIMEOUT_MILLIS) { engine(root).live(audio, Speaker.Me).toList() }

        val finals = events.filterIsInstance<TranscriptEvent.Final>().map { it.line }
        Log.i(TAG, "Moonshine: ${finals.joinToString(" | ") { it.text }}; events: ${events.size}")
        assertTrue("Heard: $finals", finals.joinToString(" ") { it.text }.split(' ').size >= 3)
        assertTrue(finals.all { it.speaker == Speaker.Me && it.at < Duration.ofSeconds(60) })
        assertEquals(finals.size, finals.map { it.id }.toSet().size)
        assertEquals(emptySet<ModelKind>(), coordinator.loaded.value)
    }

    @Test
    fun writesDownSpanishSpeechAStretchAtATimeWithParakeet() = runBlocking {
        val root = rootWith(ModelKind.Transcription, SPANISH_SOUND)
        val recording = WavRecording(File(root, SPANISH_SOUND))
        val samples = recording.use {
            FloatArray(it.frameCount.toInt()).also { into -> recording.read(0, into, into.size) }
        }
        val rate = recording.sampleRate
        val step = rate / 10
        val pause = 3 * rate
        // The clip twice with a pause between, at the pace of a call, and a second of silence at the end.
        val sound = samples + FloatArray(pause) + samples + FloatArray(rate)
        val audio = flow {
            for (from in sound.indices step step) {
                emit(AudioChunk(FloatArray(step) { sound.getOrElse(from + it) { 0f } }, rate))
                delay(100)
            }
        }

        val events = withTimeout(TIMEOUT_MILLIS) { engine(root).live(audio, Speaker.Them, Language.Spanish).toList() }

        // Whole lines only, in the order they were said, each placed where its sound began.
        val lines = events.map { (it as TranscriptEvent.Final).line }
        Log.i(TAG, "Parakeet, Spanish: ${lines.joinToString(" | ") { "${it.at.toMillis()} ms ${it.text}" }}")
        assertTrue("Heard: $lines", lines.size >= 2)
        assertEquals(lines.map { it.at }.sorted(), lines.map { it.at })
        assertEquals(lines.size, lines.map { it.id }.toSet().size)
        assertTrue(lines.all { it.speaker == Speaker.Them && it.text.isNotBlank() })
        val clip = Duration.ofMillis(samples.size * 1_000L / rate)
        val secondClip = clip + Duration.ofSeconds(3)
        assertTrue("Heard: $lines", lines.first().at < clip)
        assertTrue("Heard: $lines", lines.last().at >= secondClip - Duration.ofSeconds(1))
        val words = lines.joinToString(" ") { it.text.lowercase() }
        assertTrue("Heard: $lines", SPANISH_WORDS.containsMatchIn(words))
        assertEquals(emptySet<ModelKind>(), coordinator.loaded.value)
    }

    @Test
    fun aMissingModelIsReported() = runBlocking {
        val empty = File(context.cacheDir, "no-models")
        try {
            engine(empty).live(flow<AudioChunk> {}, Speaker.Me).collect()
            fail("There is no model.")
        } catch (failed: EngineException) {
            assertEquals(EngineProblem.ModelMissing(ModelKind.LiveTranscription), failed.problem)
        }
    }

    @Test
    fun aDamagedModelIsReportedBeforeItReachesTheRuntime() = runBlocking {
        val root = File(context.cacheDir, "damaged-models")
        val model = checkNotNull(catalog.forKind(ModelKind.LiveTranscription))
        File(root, model.id.value).mkdirs()
        try {
            engine(root).live(flow<AudioChunk> {}, Speaker.Me).collect()
            fail("The model is damaged.")
        } catch (failed: EngineException) {
            assertEquals(EngineProblem.LoadFailed(ModelKind.LiveTranscription), failed.problem)
            assertTrue(failed.cause is SttFailure.CorruptModel)
        } finally {
            root.deleteRecursively()
        }
    }
}
