package dev.smartdialer.engine.speech.tts

import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import dev.smartdialer.domain.speech.AudioChunk
import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.model.ModelKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SherpaKokoroEngineTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var model: File
    private lateinit var work: File
    private val tts = FakeTts()
    private var config: OfflineTtsConfig? = null

    @Before
    fun writeTheModel() {
        model = folder.newFolder("model")
        work = File(folder.root, "work")
        listOf("model.onnx", "voices.bin", "tokens.txt").forEach { File(model, it).writeText("x") }
        File(model, KOKORO_LEXICON).writeText("minute m ɪ n ə t\n")
    }

    private suspend fun load() = SherpaKokoroEngine.load(model, work) {
        config = it
        tts
    }

    @Test
    fun theNativeCodeCanFindTheCallback() {
        // The signature it asks for is ([F)Ljava/lang/Integer;
        val method = SamplesCallback::class.java.getMethod("invoke", FloatArray::class.java)
        assertEquals(Int::class.javaObjectType, method.returnType)
    }

    @Test
    fun theCallbackStopsOnRequestAndKeepsWhatWasThrown() {
        assertEquals(1, SamplesCallback { true }(FloatArray(1)))
        assertEquals(0, SamplesCallback { false }(FloatArray(1)))
        val broken = SamplesCallback { error("broken") }
        assertEquals(0, broken(FloatArray(1)))
        assertEquals("broken", broken.failure?.message)
    }

    @Test
    fun onlyTheImportedFilesAndNoDataFolderAreGiven() = runBlocking {
        load().close()
        val kokoro = config!!.model.kokoro
        assertEquals("", kokoro.dataDir)
        assertEquals("", kokoro.dictDir)
        assertEquals(File(model, "model.onnx").absolutePath, kokoro.model)
        assertEquals(
            listOf(File(model, KOKORO_LEXICON), File(work, "lexicon-supplement.txt")).map { it.absolutePath },
            kokoro.lexicon.split(","),
        )
        assertEquals("minutes m ɪ n ə t s\n", File(work, "lexicon-supplement.txt").readText())
        assertFalse(config.toString().contains("espeak"))
    }

    @Test
    fun aMissingFileFailsBeforeTheNativeCode() {
        File(model, "voices.bin").delete()
        val failed = assertThrows(EngineException::class.java) { runBlocking { load() } }
        assertEquals(EngineProblem.LoadFailed(ModelKind.Voice), failed.problem)
        assertEquals(null, config)
    }

    @Test
    fun aRuntimeThatCannotStartIsALoadFailure() {
        for (failure in listOf(IllegalArgumentException(), UnsatisfiedLinkError(), OutOfMemoryError())) {
            val failed = assertThrows(EngineException::class.java) {
                runBlocking { SherpaKokoroEngine.load(model, work) { throw failure } }
            }
            assertEquals(EngineProblem.LoadFailed(ModelKind.Voice), failed.problem)
        }
    }

    @Test
    fun aModelWithoutASampleRateIsReleased() {
        tts.sampleRate = 0
        assertThrows(EngineException::class.java) { runBlocking { load() } }
        assertEquals(1, tts.releases)
    }

    @Test
    fun piecesAreCopiedAndCarryTheModelsSampleRate() = runBlocking {
        val engine = load()
        val heard = mutableListOf<AudioChunk>()
        engine.synthesize("minute", 3) { heard.add(it) }
        engine.close()
        assertEquals(2, heard.size)
        assertEquals(24_000, heard.first().sampleRate)
        // The runtime may use its array again.
        tts.piece.fill(0f)
        assertArrayEquals(floatArrayOf(0.5f, -0.5f), heard.first().samples, 0f)
        assertEquals("kokoro", tts.thread)
    }

    @Test
    fun decliningAPieceStopsTheRuntime() = runBlocking {
        val engine = load()
        engine.synthesize("minute", 3) { false }
        engine.close()
        assertEquals(listOf(0), tts.answers)
    }

    @Test
    fun theWholeSoundIsUsedWhenNoPieceArrives() = runBlocking {
        tts.pieces = 0
        val engine = load()
        val heard = mutableListOf<AudioChunk>()
        engine.synthesize("minute", 3) { heard.add(it) }
        engine.close()
        assertEquals(1, heard.size)
    }

    @Test
    fun noSoundOrAnExceptionIsAFailure() = runBlocking {
        val engine = load()
        tts.pieces = 0
        tts.whole = FloatArray(0)
        assertEquals(EngineProblem.Failed, problemOf { engine.synthesize("minute", 3) { true } })
        tts.failure = IllegalStateException()
        assertEquals(EngineProblem.Failed, problemOf { engine.synthesize("minute", 3) { true } })
        tts.failure = null
        tts.pieces = 1
        assertEquals(EngineProblem.Failed, problemOf { engine.synthesize("minute", 3) { error("listener") } })
        engine.close()
    }

    @Test
    fun closingTwiceReleasesOnceAndAClosedModelCannotSpeak() = runBlocking {
        val engine = load()
        engine.close()
        engine.close()
        assertEquals(1, tts.releases)
        assertEquals(EngineProblem.Failed, problemOf { engine.synthesize("minute", 3) { true } })
        assertTrue(tts.answers.isEmpty())
    }

    private suspend fun problemOf(work: suspend () -> Unit): EngineProblem? = try {
        work()
        null
    } catch (failed: EngineException) {
        failed.problem
    }

    private class FakeTts : NativeTts {
        override var sampleRate = 24_000
        val piece = floatArrayOf(0.5f, -0.5f)
        var pieces = 2
        var whole = floatArrayOf(0.5f)
        var failure: RuntimeException? = null
        var releases = 0
        var thread = ""
        val answers = mutableListOf<Int>()

        override fun generate(text: String, speaker: Int, callback: (FloatArray) -> Int): FloatArray {
            thread = Thread.currentThread().name.substringBefore(' ')
            failure?.let { throw it }
            for (index in 0 until pieces) {
                val answer = callback(piece)
                answers += answer
                if (answer == 0) break
            }
            return whole
        }

        override fun release() {
            releases++
        }
    }
}
