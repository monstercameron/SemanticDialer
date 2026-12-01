// What the settings pages need that core:domain has no interface for, or that the app does not hand
// out yet. app provides an implementation through LocalSettingsPorts; until it does, real pages have
// nothing here and sample pages get stand-ins that read and write no file.

package dev.smartdialer.feature.settings.ports

import androidx.compose.runtime.staticCompositionLocalOf
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.speech.ModelStore
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.VoiceId

/** What is asked each time a backup is imported. */
enum class BackupImportMode { Merge, Replace }

/** What became of an export or an import. */
enum class BackupResult {
    Done,

    /** The passphrase does not open the file. Nothing changed. */
    WrongPassphrase,

    /** The file is not a backup, or it is damaged. Nothing changed. */
    Damaged,

    /** The file could not be read or written. Nothing changed. */
    Failed,
}

/** The fewest characters a new backup's passphrase may have. */
const val MIN_BACKUP_PASSPHRASE = 8

/** The one encrypted export file (feature X06). */
interface BackupFiles {
    /** Whether this only pretends: no file is picked, read or written, and no passphrase is asked. */
    val simulated: Boolean

    /**
     * Writes everything to [destination], a `content:` address from the system picker, locked with
     * [passphrase]. The implementation may clear the passphrase; nothing else keeps it.
     */
    suspend fun export(destination: FileRef, passphrase: CharArray, includeRecordings: Boolean): BackupResult

    /** Reads [source] and merges it into, or replaces, what is on this phone. All or nothing. */
    suspend fun import(source: FileRef, passphrase: CharArray, mode: BackupImportMode): BackupResult
}

/** A voice the assistant can use. [name] comes from the imported model. */
data class AssistantVoice(val id: VoiceId, val name: String)

/** The voices of the imported voice models. The phone's own voice is not listed. */
fun interface VoiceList {
    suspend fun voices(): List<AssistantVoice>
}

/** The services behind the settings pages, one set for each [DataOrigin]. */
interface SettingsPorts {
    /**
     * The model store, or null when there is none yet. For [DataOrigin.Real] its imports can take
     * minutes, so the implementation keeps the process alive while one runs.
     */
    fun models(origin: DataOrigin): ModelStore?

    /** Export and import, or null when they do not exist yet. */
    fun backups(origin: DataOrigin): BackupFiles?

    /** The voices to choose from. */
    fun voices(origin: DataOrigin): VoiceList
}

/** The ports of the settings pages. Without a provider, only the sample stand-ins exist. */
val LocalSettingsPorts = staticCompositionLocalOf<SettingsPorts> { StandInPorts() }
