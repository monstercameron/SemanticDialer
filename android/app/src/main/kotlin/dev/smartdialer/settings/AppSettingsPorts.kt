package dev.smartdialer.settings

import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.speech.ModelStore
import dev.smartdialer.domain.speech.Voice
import dev.smartdialer.feature.settings.ports.AssistantVoice
import dev.smartdialer.feature.settings.ports.BackupFiles
import dev.smartdialer.feature.settings.ports.GreetingStudio
import dev.smartdialer.feature.settings.ports.SettingsPorts
import dev.smartdialer.feature.settings.ports.VoiceList
import kotlinx.coroutines.CancellationException

/** The settings pages' services: the real ones for real data, [sample]'s stand-ins for the sample. */
internal class AppSettingsPorts(
    private val sample: SettingsPorts,
    private val models: () -> ModelStore?,
    private val backups: () -> BackupFiles,
    private val voices: VoiceList,
    private val greetings: () -> GreetingStudio? = { null },
) : SettingsPorts {
    override fun greetings(origin: DataOrigin): GreetingStudio? =
        if (origin == DataOrigin.Real) greetings() else sample.greetings(origin)

    override fun models(origin: DataOrigin): ModelStore? =
        if (origin == DataOrigin.Real) models() else sample.models(origin)

    override fun backups(origin: DataOrigin): BackupFiles? =
        if (origin == DataOrigin.Real) backups() else sample.backups(origin)

    override fun voices(origin: DataOrigin): VoiceList =
        if (origin == DataOrigin.Real) voices else sample.voices(origin)
}

/** The voices of the imported voice models, from [voice]. None when it cannot say. */
internal fun importedVoices(voice: () -> Voice) = VoiceList {
    try {
        voice().voices().map { AssistantVoice(it.id, it.name, it.sex) }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        emptyList()
    }
}
