package dev.smartdialer.engine.speech

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.domain.recording.RECORDING_NOTICE
import dev.smartdialer.domain.speech.AudioChunk
import dev.smartdialer.domain.speech.AudioSide
import dev.smartdialer.domain.speech.AudioSource
import dev.smartdialer.domain.speech.ModelCoordinator
import dev.smartdialer.domain.speech.TranscriptEvent
import dev.smartdialer.domain.speech.TranscriptionProgress
import dev.smartdialer.engine.speech.models.IMPORT_MARKER
import dev.smartdialer.engine.speech.models.ModelCatalog
import dev.smartdialer.engine.speech.stt.MoonshineModel
import dev.smartdialer.engine.speech.stt.ParakeetModel
import dev.smartdialer.engine.speech.stt.SPEECH_RATE
import dev.smartdialer.engine.speech.stt.SpeechAudio
import dev.smartdialer.engine.speech.stt.StreamingResampler
import dev.smartdialer.engine.speech.stt.WavRecording
import dev.smartdialer.engine.speech.stt.androidSpeechToText
import dev.smartdialer.engine.speech.stt.planChunks
import dev.smartdialer.engine.speech.stt.quietestPoint
import dev.smartdialer.engine.speech.stt.wavRecordings
import dev.smartdialer.engine.speech.tts.KokoroSpeakers
import dev.smartdialer.engine.speech.tts.SherpaKokoroEngine
import dev.smartdialer.engine.speech.tts.SpeechScript
import dev.smartdialer.engine.speech.tts.kokoroVoice
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.ModelKind
import dev.smartdialer.model.Speaker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onEach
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
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.time.Duration.Companion.minutes

private const val TAG = "EngineMeasure"

/** Sentences with their words known, said by Kokoro and written down again by both recognizers. */
private val PLAIN = listOf(
    "notice" to RECORDING_NOTICE,
    "shop" to "Hi, this is Sarah from the furniture shop about your blue sofa.",
    "delay" to "The delivery is delayed. We can bring it next Tuesday afternoon.",
)
private val NUMBERS = listOf(
    "money" to "Please call me back at 3:30 p.m. about the $45.50 invoice.",
    "phone" to "My number is (555) 123-4567.",
    "date" to "Dr. Smith moved the appointment to Dec. 14 at 9 a.m.",
)
private val LONG = "long" to
    "Thank you for calling about the apartment, which is still available from the first of next month, " +
    "and if you would like to see it we could meet on Friday evening after work or on Saturday morning " +
    "before the market opens, whichever is easier for you and your family."

/**
 * Measures the real engines: load time, speed, memory and what is understood. Everything is logged
 * with the tag `EngineMeasure`, and the sounds are kept in the app's `files/out`. Run one test at a
 * time (`-e class ...#name`), so that the peak memory is that engine's own. The tests are skipped
 * unless the models are in `files/models/<catalog id>/` and `files/kokoro/` (see
 * SpeechToTextDeviceTest). An emulator's speed says nothing about a phone's.
 */
@RunWith(AndroidJUnit4::class)
class EngineMeasureDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dispatchers = AppDispatchers(Dispatchers.Main, Dispatchers.IO, Dispatchers.Default)
    private val coordinator = ModelCoordinator(MutableStateFlow(false))
    private val models = File(context.filesDir, "models")
    private val kokoroFolder = File(context.filesDir, "kokoro")
    private val out = File(context.filesDir, "out").apply { mkdirs() }
    private val heart = KokoroSpeakers.id("af_heart")

    private fun folder(kind: ModelKind): File {
        val model = checkNotNull(ModelCatalog.builtIn.forKind(kind))
        val folder = File(models, model.id.value)
        assumeTrue(
            "SKIPPED: no ${model.name} in $folder",
            model.files.all { File(folder, it.name).length() == it.sizeBytes },
        )
        File(folder, IMPORT_MARKER).takeUnless { it.exists() }?.writeText("1")
        return folder
    }

    private fun kokoro(): File {
        assumeTrue("SKIPPED: no Kokoro model in $kokoroFolder", File(kokoroFolder, "model.onnx").canRead())
        return kokoroFolder
    }

    private fun speechToText() =
        androidSpeechToText(context, coordinator, dispatchers, wavRecordings { File(out, it.value) }, models)

    // ---- Parakeet ------------------------------------------------------------------------------

    @Test
    fun parakeetOnTheRecordingAndALongCall() = runBlocking {
        val folder = folder(ModelKind.Transcription)
        val english = File(models, "test_wavs/en.wav")
        assumeTrue("SKIPPED: no $english", english.isFile)
        val memory = MemoryWatch("Parakeet")
        val (model, loadMs) = timed { ParakeetModel.load(folder) }
        log("Parakeet load: $loadMs ms")
        try {
            for (file in listOf(english) + listOfNotNull(File(out, CALL_THEM).takeIf { it.isFile })) {
                SpeechAudio(WavRecording(file)).use { audio ->
                    val seconds = audio.length.toDouble() / SPEECH_RATE
                    val (speech, vadMs) = timed { model.findSpeech(audio) }
                    val chunks = planChunks(speech, audio.length) { from, to ->
                        from + quietestPoint(audio.read(from, (to - from).toInt()))
                    }
                    var decodeMs = 0L
                    val text = chunks.map { chunk ->
                        val samples = audio.read(chunk.start, chunk.length.toInt())
                        val (heard, ms) = timed { model.recognize(samples) }
                        decodeMs += ms
                        assertEquals("Token times", heard.tokens.size, heard.tokenSeconds.size)
                        heard.text.trim()
                    }
                    log(
                        "Parakeet ${file.name}: ${format(seconds)} s of sound, ${speech.size} stretches of speech, " +
                            "${chunks.size} pieces (${chunks.joinToString { format(it.length / 16_000.0) }} s); " +
                            "VAD $vadMs ms, recognition $decodeMs ms, " +
                            "real-time factor ${format((vadMs + decodeMs) / 1000.0 / seconds)}",
                    )
                    log("Parakeet ${file.name} text: ${text.joinToString(" | ")}")
                }
            }
        } finally {
            model.close()
            memory.close()
        }
    }

    /** Two recorded sides through the public interface, then resumed from the middle. */
    @Test
    fun parakeetWritesDownBothSidesAndResumes() = runBlocking {
        folder(ModelKind.Transcription)
        val sayings = sayings()
        // The other side says its sentences while this one is silent.
        writeCall(sayings)
        val audio = AudioSource(
            listOf(AudioSide(FileRef(CALL_THEM), Speaker.Them), AudioSide(FileRef(CALL_ME), Speaker.Me)),
        )
        val engine = speechToText()
        val reports = mutableListOf<TranscriptionProgress>()
        val memory = MemoryWatch("Parakeet, two sides")
        val (lines, ms) = timed { withTimeout(10.minutes) { engine.transcribe(audio, onProgress = reports::add) } }
        memory.close()
        val seconds = WavRecording(File(out, CALL_THEM)).use { it.frameCount.toDouble() / it.sampleRate }
        log("Parakeet two sides: ${format(seconds)} s each, $ms ms with loading, ${reports.size} reports")
        lines.forEach { log("  ${it.at.toMillis()} ms ${it.speaker}: ${it.text}") }

        assertEquals(lines.sortedBy { it.at }, lines)
        assertEquals(lines.size, lines.map { it.id }.toSet().size)
        for (speaker in listOf(Speaker.Them, Speaker.Me)) {
            val heard = lines.filter { it.speaker == speaker }.joinToString(" ") { it.text }
            val errors = wordErrorRate(saidBy(speaker, sayings), heard)
            log("Parakeet two sides, $speaker: word error rate ${format(errors)}")
            assertTrue("$speaker: $heard", errors < 0.25)
        }

        assertTrue("The call is too short to resume within", reports.size >= 2)
        val middle = reports[reports.size / 2 - 1].doneUpTo
        val rest = withTimeout(10.minutes) { engine.transcribe(audio, resumeAt = middle) }
        assertEquals(lines.filter { it.at >= middle }, rest)
        assertEquals(emptySet<ModelKind>(), coordinator.loaded.value)
    }

    @Test
    fun parakeetHearsNothingInSilence() = runBlocking {
        folder(ModelKind.Transcription)
        writeWav(File(out, "silence.wav"), FloatArray(16_000 * 30), 16_000)
        writeWav(File(out, "empty.wav"), FloatArray(0), 16_000)
        writeWav(File(out, "blip.wav"), FloatArray(40) { 0.5f }, 8_000)
        val engine = speechToText()
        for (name in listOf("silence.wav", "empty.wav", "blip.wav")) {
            val audio = AudioSource(listOf(AudioSide(FileRef(name), Speaker.Them)))
            val lines = withTimeout(5.minutes) { engine.transcribe(audio) }
            log("Parakeet $name: ${lines.map { it.text }}")
            assertEquals(name, emptyList<Any>(), lines)
        }
    }

    // ---- Moonshine -----------------------------------------------------------------------------

    @Test
    fun moonshineSpeed() = runBlocking {
        val folder = folder(ModelKind.LiveTranscription)
        val english = File(models, "test_wavs/en.wav")
        assumeTrue("SKIPPED: no $english", english.isFile)
        val memory = MemoryWatch("Moonshine")
        val (model, loadMs) = timed { MoonshineModel.load(folder) }
        log("Moonshine load: $loadMs ms")
        try {
            for (file in listOf(english) + listOfNotNull(File(out, CALL_THEM).takeIf { it.isFile })) {
                val samples = at16k(file)
                val session = model.open()
                var slowest = 0L
                val lines = LinkedHashMap<Long, String>()
                val (_, ms) = timed {
                    for (from in samples.indices step 1_600) {
                        val piece = samples.copyOfRange(from, minOf(from + 1_600, samples.size))
                        val (heard, one) = timed { session.accept(piece) }
                        slowest = maxOf(slowest, one)
                        heard.forEach { lines[it.key] = it.text }
                    }
                    session.finish().forEach { lines[it.key] = it.text }
                }
                session.close()
                val seconds = samples.size / 16_000.0
                log(
                    "Moonshine ${file.name}: ${format(seconds)} s in 100 ms pieces took $ms ms, " +
                        "real-time factor ${format(ms / 1000.0 / seconds)}, slowest piece $slowest ms",
                )
                log("Moonshine ${file.name} text: ${lines.values.joinToString(" | ")}")
            }
        } finally {
            model.close()
            memory.close()
        }
    }

    /** Both sides of a call at once, at the pace of a call, as the app would feed them. */
    @Test
    fun moonshineFollowsBothSidesOfALiveCall() = runBlocking {
        folder(ModelKind.LiveTranscription)
        val sayings = sayings()
        writeCall(sayings)
        val engine = speechToText()
        val memory = MemoryWatch("Moonshine, two live sides")
        val results = listOf(CALL_THEM to Speaker.Them, CALL_ME to Speaker.Me).map { (name, speaker) ->
            async(Dispatchers.Default) {
                val recording = WavRecording(File(out, name))
                val rate = recording.sampleRate
                val samples = recording.use {
                    FloatArray(it.frameCount.toInt()).also { into -> recording.read(0, into, into.size) }
                }
                val step = rate / 10
                var start = 0L
                val audio = flow {
                    start = System.nanoTime()
                    var n = 0
                    for (from in 0 until samples.size + rate * 2 step step) {
                        emit(AudioChunk(FloatArray(step) { samples.getOrElse(from + it) { 0f } }, rate))
                        n++
                        // Keeps the pace of the call, whatever the engine takes.
                        delay((n * 100L - (System.nanoTime() - start) / 1_000_000).coerceAtLeast(0))
                    }
                }
                // How long after it was said a line's first words and its last wording were shown.
                val first = LinkedHashMap<String, Long>()
                val events = mutableListOf<Pair<TranscriptEvent, Long>>()
                engine.live(audio, speaker).collect { event ->
                    val now = (System.nanoTime() - start) / 1_000_000
                    events += event to now
                    val line = (event as? TranscriptEvent.Partial)?.line
                    if (line != null) first.putIfAbsent(line.id.value, now - line.at.toMillis())
                }
                Triple(speaker, events, first.values.toList())
            }
        }.map { it.await() }
        memory.close()

        for ((speaker, events, firstDelays) in results) {
            val finals = events.mapNotNull { (event, _) -> (event as? TranscriptEvent.Final)?.line }
            val skipped = events.mapNotNull { it.first as? TranscriptEvent.Skipped }
            val partials = events.count { it.first is TranscriptEvent.Partial }
            log(
                "Moonshine live $speaker: ${finals.size} lines, $partials partial updates, skipped " +
                    "${skipped.fold(Duration.ZERO) { all, it -> all + it.length }.toMillis()} ms; " +
                    "first words shown after the line began: $firstDelays ms",
            )
            finals.forEach { log("  ${it.at.toMillis()} ms: ${it.text}") }
            val errors = wordErrorRate(saidBy(speaker, sayings), finals.joinToString(" ") { it.text })
            log("Moonshine live $speaker: word error rate ${format(errors)}")
            assertTrue("$speaker: ${finals.map { it.text }}", errors < 0.35)
            assertTrue(finals.all { it.speaker == speaker })
            assertEquals(finals.size, finals.map { it.id }.toSet().size)
        }
        assertEquals(emptySet<ModelKind>(), coordinator.loaded.value)
    }

    // ---- Kokoro --------------------------------------------------------------------------------

    @Test
    fun kokoroSpeed() = runBlocking {
        val folder = kokoro()
        val memory = MemoryWatch("Kokoro")
        val (engine, loadMs) = timed { SherpaKokoroEngine.load(folder, File(context.cacheDir, "kokoro-measure")) }
        log("Kokoro load: $loadMs ms")
        try {
            val speaker = checkNotNull(KokoroSpeakers.number(heart))
            for ((name, text) in PLAIN + NUMBERS + LONG) {
                val chunks = mutableListOf<AudioChunk>()
                var firstMs = -1L
                val started = System.nanoTime()
                val segments = SpeechScript.of(text).segments()
                for (segment in segments) {
                    engine.synthesize(segment, speaker) {
                        if (firstMs < 0) firstMs = (System.nanoTime() - started) / 1_000_000
                        chunks.add(it)
                    }
                }
                val ms = (System.nanoTime() - started) / 1_000_000
                val sound = join(chunks)
                val seconds = sound.size / 24_000.0
                log(
                    "Kokoro $name: ${format(seconds)} s of sound in $ms ms, real-time factor " +
                        "${format(ms / 1000.0 / seconds)}, first sound after $firstMs ms; " +
                        "${segments.size} segments, ${chunks.size} pieces; ${level(sound)}",
                )
                writeWav(File(out, "kokoro-$name.wav"), sound, 24_000)
                assertTrue(name, chunks.all { it.sampleRate == 24_000 })
                assertTrue("$name is $seconds s", seconds > segments.sumOf { it.length } / 40.0)
                assertTrue("$name: ${level(sound)}", rms(sound) > 0.01 && sound.all { it in -1f..1f })
            }
        } finally {
            engine.close()
            memory.close()
        }
    }

    /** Several voices, and stopping in the middle. */
    @Test
    fun kokoroOtherVoicesAndStopping() = runBlocking {
        val folder = kokoro()
        val voice = kokoroVoice(context, coordinator, dispatchers) { folder }
        for (name in listOf("af_heart", "am_michael", "am_santa", "af_sky")) {
            val sound = join(withTimeout(5.minutes) { voice.speak(RECORDING_NOTICE, KokoroSpeakers.id(name)).toList() })
            writeWav(File(out, "voice-$name.wav"), sound, 24_000)
            log("Kokoro voice $name: ${format(sound.size / 24_000.0)} s, ${level(sound)}, pitch ${pitch(sound)} Hz")
            assertTrue(name, rms(sound) > 0.01)
        }
        val text = (PLAIN + NUMBERS + LONG).joinToString(" ") { it.second }
        var firstAt = 0L
        val started = System.nanoTime()
        withTimeout(5.minutes) { voice.speak(text, heart).onEach { firstAt = System.nanoTime() }.first() }
        // The model is released before the stopped flow returns.
        assertEquals(emptySet<ModelKind>(), coordinator.loaded.value)
        log(
            "Kokoro: first piece after ${(firstAt - started) / 1_000_000} ms, with loading; stopping there " +
                "took ${(System.nanoTime() - firstAt) / 1_000_000} ms until the model was released",
        )
        assertEquals(
            listOf("Zyxqvia"),
            voice.unsupportedWords("Please ask Zyxqvia to call.", heart),
        )
    }

    // ---- Kokoro, written down again ------------------------------------------------------------

    @Test
    fun bothRecognizersUnderstandKokoro() = runBlocking {
        folder(ModelKind.Transcription)
        folder(ModelKind.LiveTranscription)
        val sayings = sayings(PLAIN + NUMBERS + LONG)
        val engine = speechToText()
        val after = sayings.associate { saying ->
            val audio = AudioSource(listOf(AudioSide(FileRef(saying.file), Speaker.Them)))
            saying.name to withTimeout(5.minutes) { engine.transcribe(audio) }.joinToString(" ") { it.text }
        }
        val moonshine = MoonshineModel.load(folder(ModelKind.LiveTranscription))
        val live = try {
            sayings.associate { saying ->
                val samples = at16k(File(out, saying.file)) + FloatArray(16_000)
                val session = moonshine.open()
                val lines = LinkedHashMap<Long, String>()
                for (from in samples.indices step 1_600) {
                    session.accept(samples.copyOfRange(from, minOf(from + 1_600, samples.size)))
                        .forEach { lines[it.key] = it.text }
                }
                session.finish().forEach { lines[it.key] = it.text }
                session.close()
                saying.name to lines.values.joinToString(" ")
            }
        } finally {
            moonshine.close()
        }
        val rates = sayings.map { saying ->
            val parakeet = wordErrorRate(saying.text, after.getValue(saying.name))
            val other = wordErrorRate(saying.text, live.getValue(saying.name))
            log("Round trip ${saying.name} said:      ${saying.text}")
            log("Round trip ${saying.name} Parakeet:  ${after[saying.name]} [errors ${format(parakeet)}]")
            log("Round trip ${saying.name} Moonshine: ${live[saying.name]} [errors ${format(other)}]")
            saying.name to parakeet
        }.toMap()
        for ((name, _) in PLAIN) assertTrue("$name: ${after[name]}", rates.getValue(name) <= 0.15)
        val notice = words(after.getValue("notice"))
        assertTrue("$notice", notice.containsAll(listOf("recorded", "agree", "hang", "up")))
    }

    // ---- Helpers -------------------------------------------------------------------------------

    private class Saying(val name: String, val text: String) {
        val file get() = "said-$name.wav"
    }

    /** The sentences as sound in `files/out`, made with Kokoro unless they are there already. */
    private suspend fun sayings(wanted: List<Pair<String, String>> = PLAIN + LONG): List<Saying> {
        val sayings = wanted.map { Saying(it.first, it.second) }
        val missing = sayings.filterNot { File(out, it.file).isFile }
        if (missing.isNotEmpty()) {
            val folder = kokoro()
            val voice = kokoroVoice(context, coordinator, dispatchers) { folder }
            for (saying in missing) {
                val chunks = withTimeout(5.minutes) { voice.speak(saying.text, heart).toList() }
                writeWav(File(out, saying.file), join(chunks), 24_000)
            }
        }
        return sayings
    }

    private fun speakerOf(index: Int) = if (index % 2 == 0) Speaker.Them else Speaker.Me

    /** What [speaker] says in the call that [writeCall] makes. */
    private fun saidBy(speaker: Speaker, sayings: List<Saying>): String {
        val once = sayings.filterIndexed { index, _ -> speakerOf(index) == speaker }.joinToString(" ") { it.text }
        return "$once $once"
    }

    /** The sentences in turn, twice over, as the two sides of a call of about a minute. */
    private fun writeCall(sayings: List<Saying>) {
        val them = mutableListOf<FloatArray>()
        val me = mutableListOf<FloatArray>()
        repeat(2) {
            sayings.forEachIndexed { index, saying ->
                val sound = samples(File(out, saying.file))
                val quiet = FloatArray(sound.size)
                val gap = FloatArray(36_000)
                them += if (speakerOf(index) == Speaker.Them) sound else quiet
                me += if (speakerOf(index) == Speaker.Me) sound else quiet
                them += gap
                me += gap
            }
        }
        writeWav(File(out, CALL_THEM), concat(them), 24_000)
        writeWav(File(out, CALL_ME), concat(me), 24_000)
    }

    private fun samples(file: File): FloatArray = WavRecording(file).use {
        FloatArray(it.frameCount.toInt()).also { into -> it.read(0, into, into.size) }
    }

    private fun at16k(file: File): FloatArray = WavRecording(file).use {
        val all = FloatArray(it.frameCount.toInt())
        it.read(0, all, all.size)
        val resampler = StreamingResampler(it.sampleRate)
        resampler.accept(all) + resampler.finish()
    }

    private fun concat(pieces: List<FloatArray>): FloatArray {
        val all = FloatArray(pieces.sumOf { it.size })
        var at = 0
        for (piece in pieces) {
            piece.copyInto(all, at)
            at += piece.size
        }
        return all
    }

    private fun join(chunks: List<AudioChunk>) = concat(chunks.map { it.samples })

    private fun writeWav(file: File, samples: FloatArray, rate: Int) {
        val data = ByteBuffer.allocate(44 + samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".toByteArray()).putInt(36 + samples.size * 2).put("WAVEfmt ".toByteArray())
        data.putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
        data.put("data".toByteArray()).putInt(samples.size * 2)
        samples.forEach { data.putShort((it.coerceIn(-1f, 1f) * 32_767).roundToInt().toShort()) }
        file.writeBytes(data.array())
    }

    private fun rms(samples: FloatArray) = sqrt(samples.sumOf { (it * it).toDouble() } / samples.size.coerceAtLeast(1))

    private fun level(samples: FloatArray): String {
        val peak = samples.maxOfOrNull { abs(it) } ?: 0f
        val clipped = samples.count { abs(it) >= 0.999f }
        return "level ${format(rms(samples))}, peak ${format(peak.toDouble())}, $clipped samples at full scale"
    }

    /** A rough pitch: the middle of the best repeat length in each loud 40 ms. */
    private fun pitch(samples: FloatArray): Int {
        val found = (0 until samples.size - 1_440 step 960).mapNotNull { start ->
            val window = samples.copyOfRange(start, start + 1_440)
            if (rms(window) < 0.05) return@mapNotNull null
            val best = (60..400).maxBy { lag ->
                (0 until 960).sumOf { (window[it] * window[it + lag]).toDouble() }
            }
            24_000 / best
        }.sorted()
        return found.getOrElse(found.size / 2) { 0 }
    }

    /** The words as the voice would say them, so that digits and number words compare equal. */
    private fun words(text: String): List<String> = SpeechScript.of(text).segments().joinToString(" ")
        .split(Regex("[^a-z']+")).filter { it.isNotEmpty() }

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

    /** Watches the process's memory until closed, and logs the most it held. */
    private inner class MemoryWatch(private val name: String) {
        private val before = status("VmRSS")
        private var anonymous = 0L

        @Volatile
        private var watching = true
        private val watcher = thread {
            while (watching) {
                anonymous = maxOf(anonymous, status("RssAnon"))
                Thread.sleep(50)
            }
        }

        fun close() {
            watching = false
            watcher.join()
            log(
                "$name memory: resident $before MB before, peak ${status("VmHWM")} MB, " +
                    "peak unshared (anonymous) $anonymous MB, ${status("VmRSS")} MB after",
            )
        }

        private fun status(key: String): Long = File("/proc/self/status").readLines()
            .first { it.startsWith("$key:") }.split(Regex("\\s+"))[1].toLong() / 1024
    }

    private inline fun <T> timed(work: () -> T): Pair<T, Long> {
        val start = System.nanoTime()
        val result = work()
        return result to (System.nanoTime() - start) / 1_000_000
    }

    private fun format(value: Double) = "%.3f".format(java.util.Locale.ROOT, value)

    private fun log(message: String) {
        Log.i(TAG, message)
    }

    private companion object {
        const val CALL_THEM = "call-them.wav"
        const val CALL_ME = "call-me.wav"
    }
}
