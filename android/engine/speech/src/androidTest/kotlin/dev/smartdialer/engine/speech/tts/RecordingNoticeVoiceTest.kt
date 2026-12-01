package dev.smartdialer.engine.speech.tts

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.domain.recording.RECORDING_NOTICE
import dev.smartdialer.domain.speech.AudioChunk
import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.domain.speech.ModelCoordinator
import dev.smartdialer.engine.speech.models.installedModels
import dev.smartdialer.model.ModelKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNoException
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.sqrt
import kotlin.time.Duration.Companion.minutes

/**
 * Says the recording notice on a device and checks that there is sound.
 *
 * The Kokoro test needs the model's four files. It looks in the folder named by the instrumentation
 * argument `kokoroDir`, then in this test app's external files folder under `kokoro`, then among the
 * imported models, and is skipped when none of them has the files.
 */
@RunWith(AndroidJUnit4::class)
class RecordingNoticeVoiceTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dispatchers = AppDispatchers(Dispatchers.Main, Dispatchers.IO, Dispatchers.Default)

    /** Needs no model. Android's regular expressions are not the computer's. */
    @Test
    fun theTextRulesWorkOnTheDevice() {
        val script = SpeechScript.of("Dr. Peña: pay $5.50 at 3 p.m., or call (555) 123-4567 👋")
        assertEquals(
            "doctor pena: pay five dollars and fifty cents at three pm, or call " +
                "five five five, one two three, four five six seven",
            script.segments().joinToString(" "),
        )
        assertEquals(listOf("👋"), script.unsupported(script.words))
    }

    @Test
    fun kokoroSaysTheNotice() = runBlocking {
        val places = listOfNotNull(
            InstrumentationRegistry.getArguments().getString("kokoroDir")?.let(::File),
            context.getExternalFilesDir(null)?.let { File(it, "kokoro") },
            installedModels(context).directory(ModelKind.Voice),
        )
        val model = places.firstOrNull { folder -> FILES.all { File(folder, it).canRead() } }
        assumeTrue("Skipped: no Kokoro model. Put ${FILES.joinToString()} in one of $places", model != null)
        val coordinator = ModelCoordinator(MutableStateFlow(false))
        val voice = kokoroVoice(context, coordinator, dispatchers) { model }
        val heart = KokoroSpeakers.id("af_heart")

        assertEquals(emptyList<String>(), voice.unsupportedWords(RECORDING_NOTICE, heart))
        // A slow emulator needs minutes.
        val chunks = withTimeout(5.minutes) { voice.speak(RECORDING_NOTICE, heart).toList() }

        assertIsSpeech(chunks)
        assertTrue(chunks.all { it.sampleRate == KOKORO_RATE })
        assertTrue(coordinator.loaded.value.isEmpty())
    }

    @Test
    fun thePhonesOwnVoiceSaysTheNotice() = runBlocking {
        val voice = SystemVoice(AndroidSystemTts(context), Dispatchers.IO)
        val chunks = try {
            withTimeout(1.minutes) { voice.speak(RECORDING_NOTICE, null).toList() }
        } catch (failed: EngineException) {
            if (failed.problem !is EngineProblem.Failed) {
                assumeNoException(NO_SYSTEM_VOICE, failed)
            }
            throw failed
        }
        assertIsSpeech(chunks)
    }

    /** At least two seconds of sound that is not silence. */
    private fun assertIsSpeech(chunks: List<AudioChunk>) {
        val seconds = chunks.sumOf { it.duration.toMillis() } / 1000.0
        assertTrue("Only $seconds s of sound", seconds >= 2.0)
        val count = chunks.sumOf { it.samples.size }
        val energy = chunks.sumOf { chunk -> chunk.samples.sumOf { (it * it).toDouble() } }
        val level = sqrt(energy / count)
        assertTrue("The sound is silent: level $level", level > 0.01)
        assertTrue(chunks.all { chunk -> chunk.samples.all { it in -1f..1f } })
    }

    private companion object {
        const val KOKORO_RATE = 24_000
        const val NO_SYSTEM_VOICE = "Skipped: no offline English voice can be reached. Is one installed, and " +
            "does the manifest query android.intent.action.TTS_SERVICE?"
        val FILES = listOf("model.onnx", "voices.bin", "tokens.txt", KOKORO_LEXICON)
    }
}
