package dev.smartdialer.engine.speech.stt

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.domain.speech.AudioChunk
import dev.smartdialer.domain.speech.AudioSide
import dev.smartdialer.domain.speech.AudioSource
import dev.smartdialer.domain.speech.ModelCoordinator
import dev.smartdialer.domain.speech.SpeechToText
import dev.smartdialer.domain.speech.TranscriptEvent
import dev.smartdialer.engine.speech.models.IMPORT_MARKER
import dev.smartdialer.engine.speech.models.ModelCatalog
import dev.smartdialer.engine.speech.tts.KokoroSpeakers
import dev.smartdialer.engine.speech.tts.kokoroVoice
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.ModelKind
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Duration
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.minutes

private const val TAG = "TwoSidedFixture"
private const val KOKORO_HZ = 24_000

/** What a recognizer is held to, on speech made by Kokoro, which is far cleaner than a phone call. */
private const val PARAKEET_SIDE_ERRORS = 0.15
private const val PARAKEET_SENTENCE_ERRORS = 0.25
private const val MOONSHINE_SIDE_ERRORS = 0.30
private const val MOONSHINE_SENTENCE_ERRORS = 0.40

/**
 * C-020: known two-sided audio, written down by the real recognizers with the real models.
 *
 * The fixture is a short call whose words and moments are known: four sentences said in turn, two
 * by each side, on two tracks that are silent while the other side speaks. It is made on the device
 * with Kokoro (voices `af_heart` for Them and `am_michael` for Me), so nothing is stored in the
 * project. The tests then assert, for each recognizer:
 *
 *  - the words, compared normalized (case, punctuation) as a word error rate: for each side, and for
 *    each sentence at the place it was said;
 *  - the timestamps: each sentence's line begins within a bound of where it began on the track;
 *  - the side: the lines of a side hold none of the other side's own words, and carry its speaker;
 *  - the order: the lines come in the order the sentences were said.
 *
 * The tests need the same files as `SpeechToTextDeviceTest` and `RecordingNoticeVoiceTest` (see
 * those) and are skipped, with the missing path, when a model is not there. The packaged recording
 * `test_wavs/en.wav` stands in for real, human speech in the last test.
 */
@RunWith(AndroidJUnit4::class)
class TwoSidedFixtureTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val dispatchers = AppDispatchers(Dispatchers.Main, Dispatchers.IO, Dispatchers.Default)
    private val coordinator = ModelCoordinator(MutableStateFlow(false))
    private val catalog = ModelCatalog.builtIn
    private val fixtures = File(context.filesDir, "two-sided-fixture").apply { mkdirs() }

    private val modelRoots: List<File> = listOfNotNull(
        InstrumentationRegistry.getArguments().getString("modelsDir")?.let(::File),
        File(context.filesDir, "models"),
        context.getExternalFilesDir(null)?.let { File(it, "models") },
    )

    private class Said(val speaker: Speaker, val text: String, val distinct: List<String>)

    /** Who says what. The distinct words occur on only one side of the call. */
    private val script = listOf(
        Said(
            Speaker.Them,
            "Hi, this is Sarah from the furniture shop about your blue sofa.",
            listOf("furniture", "sofa", "blue"),
        ),
        Said(Speaker.Me, "Hi Sarah. Is it still coming this week?", listOf("coming", "week")),
        Said(
            Speaker.Them,
            "I am sorry, the delivery is delayed. We can bring it next Tuesday afternoon.",
            listOf("delivery", "delayed", "bring"),
        ),
        Said(Speaker.Me, "Next Tuesday afternoon is fine. Please email me a new invoice.", listOf("email", "invoice")),
    )

    /** Where a sentence is on its track, in milliseconds. */
    private class Placed(val said: Said, val startMs: Long, val lengthMs: Long)

    private class Fixture(val placed: List<Placed>, val them: File, val me: File)

    // ---- The models ---------------------------------------------------------------------------

    private fun modelRoot(kind: ModelKind): File {
        val model = checkNotNull(catalog.forKind(kind))
        val root = modelRoots.firstOrNull { root ->
            val folder = File(root, model.id.value)
            model.files.all { File(folder, it.name).length() == it.sizeBytes }
        }
        assumeTrue("SKIPPED: no ${model.name} in any of $modelRoots", root != null)
        checkNotNull(root)
        File(File(root, model.id.value), IMPORT_MARKER).takeUnless { it.exists() }?.writeText("1")
        return root
    }

    private fun kokoroFolder(): File {
        val places = listOfNotNull(
            InstrumentationRegistry.getArguments().getString("kokoroDir")?.let(::File),
            context.getExternalFilesDir(null)?.let { File(it, "kokoro") },
            File(context.filesDir, "kokoro"),
        )
        val found = places.firstOrNull { File(it, "model.onnx").canRead() }
        assumeTrue("SKIPPED: no Kokoro model in any of $places", found != null)
        return checkNotNull(found)
    }

    private fun engine(root: File): SpeechToText = androidSpeechToText(
        context,
        coordinator,
        dispatchers,
        wavRecordings { File(fixtures, it.value) },
        modelsRoot = root,
    )

    // ---- The fixture --------------------------------------------------------------------------

    /** Said by Kokoro, in turn, with 1 s before the first and 1.5 s between sentences. */
    private suspend fun makeFixture(): Fixture {
        val folder = kokoroFolder()
        val voice = kokoroVoice(context, coordinator, dispatchers) { folder }
        val voices = mapOf(
            Speaker.Them to KokoroSpeakers.id("af_heart"),
            Speaker.Me to KokoroSpeakers.id("am_michael"),
        )
        val sounds = script.map { said ->
            val id = checkNotNull(voices[said.speaker])
            assertEquals("Words Kokoro cannot say", emptyList<String>(), voice.unsupportedWords(said.text, id))
            said to withTimeout(5.minutes) { voice.speak(said.text, id).toList() }.let(::join)
        }
        val placed = mutableListOf<Placed>()
        var cursor = KOKORO_HZ
        for ((said, sound) in sounds) {
            placed += Placed(said, cursor * 1_000L / KOKORO_HZ, sound.size * 1_000L / KOKORO_HZ)
            cursor += sound.size + KOKORO_HZ * 3 / 2
        }
        val total = cursor + KOKORO_HZ
        for (speaker in listOf(Speaker.Them, Speaker.Me)) {
            val track = FloatArray(total)
            sounds.forEachIndexed { index, (said, sound) ->
                if (said.speaker == speaker) sound.copyInto(track, (placed[index].startMs * KOKORO_HZ / 1_000).toInt())
            }
            File(fixtures, "$speaker.wav").also { writeWav(it, track) }
        }
        return Fixture(placed, File(fixtures, "Them.wav"), File(fixtures, "Me.wav"))
    }

    private fun join(chunks: List<AudioChunk>): FloatArray {
        val all = FloatArray(chunks.sumOf { it.samples.size })
        var at = 0
        for (chunk in chunks) {
            chunk.samples.copyInto(all, at)
            at += chunk.samples.size
        }
        return all
    }

    private fun writeWav(file: File, samples: FloatArray) {
        val data = ByteBuffer.allocate(44 + samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".toByteArray()).putInt(36 + samples.size * 2).put("WAVEfmt ".toByteArray())
        data.putInt(16).putShort(1).putShort(1).putInt(KOKORO_HZ).putInt(KOKORO_HZ * 2).putShort(2).putShort(16)
        data.put("data".toByteArray()).putInt(samples.size * 2)
        samples.forEach { data.putShort((it.coerceIn(-1f, 1f) * 32_767).roundToInt().toShort()) }
        file.writeBytes(data.array())
    }

    // ---- Words --------------------------------------------------------------------------------

    private fun words(text: String): List<String> =
        text.lowercase().replace('’', '\'').split(Regex("[^a-z']+")).filter { it.isNotEmpty() }

    /** Changed, missing and added words, as a share of the words said. */
    private fun wordErrorRate(said: String, heard: String): Double {
        val a = words(said)
        val b = words(heard)
        var previous = IntArray(b.size + 1) { it }
        for (i in 1..a.size) {
            val current = IntArray(b.size + 1)
            current[0] = i
            for (j in 1..b.size) {
                val swap = previous[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(swap, previous[j] + 1, current[j - 1] + 1)
            }
            previous = current
        }
        return previous[b.size].toDouble() / a.size
    }

    /**
     * The checks every recognizer's lines must pass. [early] and [late] are how far before a
     * sentence's start and after its end a line of it may begin.
     */
    private fun check(
        name: String,
        fixture: Fixture,
        lines: List<TranscriptLine>,
        sideErrors: Double,
        sentenceErrors: Double,
        early: Duration,
        late: Duration,
    ) {
        Log.i(TAG, "$name: " + lines.joinToString(" | ") { "${it.at.toMillis()} ms ${it.speaker}: ${it.text}" })
        assertEquals("Lines are in the order they began", lines.sortedBy { it.at }, lines)
        assertEquals(lines.size, lines.map { it.id }.toSet().size)
        for (speaker in listOf(Speaker.Them, Speaker.Me)) {
            val own = fixture.placed.filter { it.said.speaker == speaker }
            val heard = lines.filter { it.speaker == speaker }
            val rate = wordErrorRate(own.joinToString(" ") { it.said.text }, heard.joinToString(" ") { it.text })
            Log.i(TAG, "$name $speaker: word error rate $rate")
            assertTrue("$name $speaker: $rate for ${heard.map { it.text }}", rate <= sideErrors)
            // The other side's own words never turn up here.
            val others = fixture.placed.filter { it.said.speaker != speaker }.flatMap { it.said.distinct }
            val heardWords = words(heard.joinToString(" ") { it.text })
            assertEquals(
                "$name $speaker holds the other side's words",
                emptyList<String>(),
                others.filter {
                    it in
                        heardWords
                },
            )
        }
        // Each sentence is heard where it was said: the lines of its side that begin inside its span.
        for (sentence in fixture.placed) {
            val from = Duration.ofMillis(sentence.startMs) - early
            val to = Duration.ofMillis(sentence.startMs + sentence.lengthMs) + late
            val inSpan = lines.filter { it.speaker == sentence.said.speaker && it.at >= from && it.at <= to }
            assertTrue(
                "$name: nothing begins near ${sentence.startMs} ms for \"${sentence.said.text}\"",
                inSpan.isNotEmpty(),
            )
            val rate = wordErrorRate(sentence.said.text, inSpan.joinToString(" ") { it.text })
            Log.i(TAG, "$name at ${sentence.startMs} ms: word error rate $rate")
            assertTrue(
                "$name at ${sentence.startMs} ms: $rate, heard ${inSpan.map { it.text }} for \"${sentence.said.text}\"",
                rate <= sentenceErrors,
            )
        }
        // Said in turn: the first line of each sentence follows that of the sentence before.
        val firsts = fixture.placed.map { s ->
            lines.first { it.speaker == s.said.speaker && it.at >= Duration.ofMillis(s.startMs) - early }.at
        }
        assertEquals("The sentences came out of order", firsts.sorted(), firsts)
    }

    // ---- The tests ----------------------------------------------------------------------------

    @Test
    fun parakeetWritesDownBothSidesWithTheWordsAndMomentsSaid() = runBlocking {
        val root = modelRoot(ModelKind.Transcription)
        val fixture = makeFixture()
        val audio = AudioSource(
            listOf(
                AudioSide(FileRef(fixture.them.name), Speaker.Them),
                AudioSide(FileRef(fixture.me.name), Speaker.Me),
            ),
        )

        val lines = withTimeout(10.minutes) { engine(root).transcribe(audio) }

        check(
            "Parakeet",
            fixture,
            lines,
            PARAKEET_SIDE_ERRORS,
            PARAKEET_SENTENCE_ERRORS,
            early = Duration.ofMillis(1_500),
            late = Duration.ofMillis(500),
        )
        assertEquals(emptySet<ModelKind>(), coordinator.loaded.value)
    }

    @Test
    fun moonshineFollowsBothSidesLiveWithTheWordsAndMomentsSaid() = runBlocking {
        val root = modelRoot(ModelKind.LiveTranscription)
        val fixture = makeFixture()
        val engine = engine(root)

        // Both sides at once, at the pace of a call, with two seconds of silence at the end.
        val finals = listOf(fixture.them to Speaker.Them, fixture.me to Speaker.Me).map { (file, speaker) ->
            async(Dispatchers.Default) {
                val recording = WavRecording(file)
                val rate = recording.sampleRate
                val samples = recording.use {
                    FloatArray(it.frameCount.toInt()).also { into -> recording.read(0, into, into.size) }
                }
                val step = rate / 10
                val audio = flow {
                    for (from in 0 until samples.size + rate * 2 step step) {
                        emit(AudioChunk(FloatArray(step) { samples.getOrElse(from + it) { 0f } }, rate))
                        delay(100)
                    }
                }
                withTimeout(10.minutes) { engine.live(audio, speaker).toList() }
                    .filterIsInstance<TranscriptEvent.Final>().map { it.line }
            }
        }.flatMap { it.await() }.sortedBy { it.at }

        check(
            "Moonshine",
            fixture,
            finals,
            MOONSHINE_SIDE_ERRORS,
            MOONSHINE_SENTENCE_ERRORS,
            early = Duration.ofMillis(3_000),
            late = Duration.ofMillis(1_500),
        )
        assertEquals(emptySet<ModelKind>(), coordinator.loaded.value)
    }

    /** The recording that comes with the Parakeet package: a person, not a synthetic voice. */
    @Test
    fun theRecordingThatComesWithParakeetIsWrittenDownByBothRecognizers() = runBlocking {
        val expected = "Ask not what your country can do for you, ask what you can do for your country."
        val parakeetRoot = modelRoot(ModelKind.Transcription)
        val sound = File(parakeetRoot, "test_wavs/en.wav")
        assumeTrue("SKIPPED: no $sound", sound.isFile)
        val seconds = WavRecording(sound).use { it.frameCount.toDouble() / it.sampleRate }

        val audio = AudioSource(listOf(AudioSide(FileRef("test_wavs/en.wav"), Speaker.Them)))
        val lines = withTimeout(5.minutes) {
            androidSpeechToText(
                context,
                coordinator,
                dispatchers,
                wavRecordings {
                    File(parakeetRoot, it.value)
                },
                parakeetRoot,
            )
                .transcribe(audio)
        }
        val parakeet = lines.joinToString(" ") { it.text }
        Log.i(TAG, "Parakeet, en.wav: $parakeet")
        assertTrue("Heard: $parakeet", wordErrorRate(expected, parakeet) <= 0.10)
        assertTrue(lines.all { it.speaker == Speaker.Them })
        // Speech begins in the first second and nothing is placed after the end.
        assertTrue("${lines.first().at}", lines.first().at <= Duration.ofMillis(2_000))
        assertTrue(lines.all { it.at.toMillis() <= seconds * 1_000 })

        val moonshineRoot = modelRoot(ModelKind.LiveTranscription)
        val recording = WavRecording(sound)
        val samples = recording.use {
            FloatArray(it.frameCount.toInt()).also { into -> recording.read(0, into, into.size) }
        }
        val rate = recording.sampleRate
        val step = rate / 10
        val live = flow {
            for (from in 0 until samples.size + rate step step) {
                emit(AudioChunk(FloatArray(step) { samples.getOrElse(from + it) { 0f } }, rate))
                delay(100)
            }
        }
        val finals = withTimeout(5.minutes) {
            androidSpeechToText(
                context,
                coordinator,
                dispatchers,
                wavRecordings {
                    File(moonshineRoot, it.value)
                },
                moonshineRoot,
            )
                .live(live, Speaker.Them).toList()
        }.filterIsInstance<TranscriptEvent.Final>().map { it.line }
        val moonshine = finals.joinToString(" ") { it.text }
        Log.i(TAG, "Moonshine, en.wav: $moonshine")
        assertTrue("Heard: $moonshine", wordErrorRate(expected, moonshine) <= 0.20)
        assertTrue("${finals.first().at}", finals.first().at <= Duration.ofMillis(2_000))
    }
}
