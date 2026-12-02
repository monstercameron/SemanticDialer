package dev.smartdialer.engine.speech.tts

import android.content.Context
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.domain.speech.ModelCoordinator
import dev.smartdialer.domain.speech.Voice
import dev.smartdialer.engine.speech.models.InstalledModels
import dev.smartdialer.engine.speech.models.installedModels
import dev.smartdialer.model.ModelKind
import java.io.File

/**
 * The app's voice on a phone: Kokoro when its model is imported and one of its voices is asked for,
 * and otherwise the phone's own offline voice. Make one for each process. [coordinator] decides when
 * the model is in memory.
 */
fun deviceVoice(
    context: Context,
    coordinator: ModelCoordinator,
    dispatchers: AppDispatchers,
    models: InstalledModels = installedModels(context),
): Voice = FallbackVoice(
    preferred = kokoroVoice(context, coordinator, dispatchers) { models.directory(ModelKind.Voice) },
    system = SystemVoice(AndroidSystemTts(context.applicationContext), dispatchers.io),
)

/** Kokoro alone, from the folder that [modelDirectory] gives. */
internal fun kokoroVoice(
    context: Context,
    coordinator: ModelCoordinator,
    dispatchers: AppDispatchers,
    modelDirectory: () -> File?,
): Voice {
    val work = File(context.applicationContext.noBackupFilesDir, "kokoro")
    return KokoroVoice(coordinator, dispatchers, modelDirectory) { dir ->
        if (File(dir, KOKORO_LITERTLM).isFile) {
            MediaPipeKokoroEngine.load(context, dir)
        } else {
            SherpaKokoroEngine.load(dir, work)
        }
    }
}
