// What the settings pages need that core:domain has no interface for, or that the app does not hand
// out yet. app provides an implementation through LocalSettingsPorts; until it does, real pages have
// nothing here and sample pages get stand-ins that read and write no file.

package dev.smartdialer.feature.settings.ports

import androidx.compose.runtime.staticCompositionLocalOf
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.export.ImportReport
import dev.smartdialer.domain.export.LeftOut
import dev.smartdialer.domain.speech.ModelStore
import dev.smartdialer.domain.speech.VoiceSex
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.VoiceId
import java.time.Duration

/** What is asked each time a backup is imported. */
enum class BackupImportMode { Merge, Replace }

/** What became of an export or an import. */
sealed interface BackupResult {
    /** Everything was written, or brought in. */
    data object Done : BackupResult

    /** The file was written and kept, and does not hold everything. */
    data class WrittenIncomplete(val leftOut: LeftOut) : BackupResult

    /**
     * The import was saved, and there is something to tell: what [report] says could not be brought
     * in, or, with [intoNewDatabase], that the saved data could not be opened and the backup is in a
     * new database the app uses from its next start.
     */
    data class Imported(val report: ImportReport, val intoNewDatabase: Boolean = false) : BackupResult

    /** The passphrase does not open the file. Nothing changed. */
    data object WrongPassphrase : BackupResult

    /** The file is not a backup, or it is damaged. Nothing changed. */
    data object Damaged : BackupResult

    /** The file could not be read or written. Nothing changed. */
    data object Failed : BackupResult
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

    /**
     * Reads [source] and merges it into, or replaces, what is on this phone. The app's own data is
     * saved all or nothing; call history is added afterwards. While [needsRecovery] it goes into a
     * new database instead, and [mode] makes no difference.
     */
    suspend fun import(source: FileRef, passphrase: CharArray, mode: BackupImportMode): BackupResult

    /** Whether the saved data cannot be opened, so that only an import into a new database works. */
    suspend fun needsRecovery(): Boolean = false
}

/** A voice the assistant can use. [name] comes from the imported model. */
data class AssistantVoice(val id: VoiceId, val name: String, val sex: VoiceSex? = null)

/** The voices of the imported voice models. The phone's own voice is not listed. */
fun interface VoiceList {
    suspend fun voices(): List<AssistantVoice>
}

/** A greeting that was recorded and saved. */
data class SavedGreeting(val file: FileRef, val length: Duration)

/** One greeting being recorded. Exactly one of [keep] and [discard] ends it. */
interface GreetingTake {
    /** Stops and saves. Null when nothing could be saved. */
    suspend fun keep(): SavedGreeting?

    /** Stops and keeps nothing. */
    fun discard()
}

/** Records and plays the user's own greetings. Call it on the main thread. */
interface GreetingStudio {
    /** The Android permission to ask for before recording, or null when it is granted. */
    fun missingPermission(): String?

    /** Starts recording from the microphone, or null when it cannot, such as during a call. */
    fun record(): GreetingTake?

    /** Plays a saved greeting to its end. False when it cannot be played. Cancelling stops it. */
    suspend fun play(file: FileRef): Boolean

    /** Removes the file of a greeting that nothing uses any more. */
    suspend fun delete(file: FileRef)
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

    /** Greeting recording, or null where there is none, such as on sample pages. */
    fun greetings(origin: DataOrigin): GreetingStudio? = null
}

/** The ports of the settings pages. Without a provider, only the sample stand-ins exist. */
val LocalSettingsPorts = staticCompositionLocalOf<SettingsPorts> { StandInPorts() }
