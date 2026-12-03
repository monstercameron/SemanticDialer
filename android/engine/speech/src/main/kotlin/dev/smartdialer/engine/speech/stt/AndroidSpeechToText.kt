/* Speech to text on a phone, with the models the user imported. */
package dev.smartdialer.engine.speech.stt

import android.app.ActivityManager
import android.content.Context
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.domain.speech.ModelCoordinator
import dev.smartdialer.domain.speech.SpeechToText
import dev.smartdialer.engine.speech.models.InstalledModels
import dev.smartdialer.engine.speech.models.ModelCatalog
import dev.smartdialer.engine.speech.models.modelsDirectory
import dev.smartdialer.model.ModelKind
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The speech to text of this app; make one for each process. [recordings] reads the recorded sides
 * of a call, for example with [wavRecordings]. [modelsRoot] is where the model store keeps models.
 *
 * Live speech in a language other than English uses the after-call model too, with the same memory.
 *
 * After-call transcription needs about a gigabyte and minutes of work: run it where Android will not
 * stop it, preferably in a process of its own (docs/planning/inference.md section 7). When it fails
 * with `Interrupted`, or the process dies, call it again with the last saved `doneUpTo`.
 */
fun androidSpeechToText(
    context: Context,
    coordinator: ModelCoordinator,
    dispatchers: AppDispatchers,
    recordings: RecordingOpener,
    modelsRoot: File = modelsDirectory(context),
    // Installed tests use an isolated catalog to exercise discovery without shipping a model.
    catalog: ModelCatalog = ModelCatalog.builtIn,
): SpeechToText {
    val installed = InstalledModels(modelsRoot, catalog)
    val activity = context.getSystemService(ActivityManager::class.java)

    /** Finds the model's files and makes sure that there is memory for them. */
    suspend fun prepare(kind: ModelKind): File = withContext(dispatchers.io) {
        val folder = modelFolder(installed, kind, catalog)
        val memory = ActivityManager.MemoryInfo().also(activity::getMemoryInfo)
        // Loading takes at least the size of the files: a floor, not an estimate.
        requireMemory(kind, catalog.forKind(kind)?.sizeBytes ?: 0, memory.availMem)
        folder
    }

    val liveUsesLiteRt = catalog.forKind(ModelKind.LiveTranscription)
        ?.files?.any { it.name == PARAKEET_LITERTLM } == true

    return OnDeviceSpeechToText(
        coordinator = coordinator,
        loadLive = {
            val folder = prepare(ModelKind.LiveTranscription)
            if (File(folder, PARAKEET_LITERTLM).isFile) {
                MediaPipeParakeetModel.load(context, folder)
            } else {
                MoonshineModel.load(folder)
            }
        },
        loadRecorded = { ParakeetModel.load(prepare(ModelKind.Transcription)) },
        recordings = recordings,
        dispatchers = dispatchers,
        // Generous 0.5s padding around VAD spans for the non-realtime after-call pass.
        rules = ChunkRules(pad = SPEECH_RATE / 2L),
        preferSegmentedLive = !liveUsesLiteRt && cpuAdvertisesSme(),
    )
}

/**
 * Moonshine's bundled ONNX Runtime 1.23.2 enables KleidiAI SME kernels on CPUs advertising `sme`
 * (such as Snapdragon 8 Elite Gen 5), which traps with SIGILL on Android. Fall back to Parakeet
 * TDT + Silero VAD (statically linked without SME) on those devices.
 */
private fun cpuAdvertisesSme(): Boolean = runCatching {
    File("/proc/cpuinfo").useLines { lines ->
        lines.any { line ->
            line.startsWith("Features") &&
                line.substringAfter(':').split(' ', '\t').any { it == "sme" }
        }
    }
}.getOrDefault(false)
