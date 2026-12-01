/*
 * Moving the app's data to another phone, or keeping a backup: one encrypted file, written and
 * read by hand (PLAN.md, DECISIONS.md). The file format is described in docs/export-format.md.
 *
 * The screens give and take only streams. Contacts and imported number lists are not carried, and
 * neither is anything of the sample data. Call history is carried, and only ever added to.
 */
package dev.smartdialer.domain.export

import dev.smartdialer.model.FileRef
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant

/** What the user chose to put in the file. Both are included unless a box is unticked. */
data class ExportOptions(
    /** The audio of recordings and of voice messages. */
    val includeRecordings: Boolean = true,
    /** The words of calls and of voice messages. */
    val includeTranscripts: Boolean = true,
)

/** How a file is brought in. Chosen at every import, with [Merge] preselected. */
enum class ImportMode {
    /** Adds what the file has and this phone lacks. Nothing on this phone is removed. */
    Merge,

    /** Puts what the file carries in place of what is on this phone. */
    Replace,
}

/** The groups of things in a file, for counting. */
enum class ExportCategory {
    Settings,
    PersonChoices,
    Portraits,
    Ringtones,
    Vibrations,
    Places,
    BlockingRules,
    CallNotes,
    TranscriptLines,
    Recordings,
    Messages,
    CallHistory,
}

/** What a transfer is doing. */
enum class TransferStage {
    /** Making the key from the passphrase, which takes a few seconds, and gathering the data. */
    Preparing,

    /** Writing or reading the file. */
    Copying,
}

/**
 * How far a transfer is. The bytes are those of audio and pictures, which make up nearly all of a
 * large file; [bytesTotal] is an estimate and zero while it is not known or there are none.
 */
data class TransferProgress(val stage: TransferStage, val bytesDone: Long = 0, val bytesTotal: Long = 0)

/** What a file holds. */
data class ExportContents(
    val createdAt: Instant,
    val options: ExportOptions,
    /** How many items of each category; a category with none is absent. */
    val counts: Map<ExportCategory, Int>,
)

/**
 * What an export could not carry. Unless it is [complete], the user is told before relying on the
 * file.
 */
data class LeftOut(
    /** Saved items that could not be read. */
    val unreadable: Int = 0,
    /** Audio or picture files that were gone. */
    val missingFiles: Int = 0,
    /** Audio or picture files that are there and could not be opened or read to their end. */
    val unreadableFiles: Int = 0,
    /** The missing and unreadable files, by what each was for. */
    val lostFiles: Map<MediaKind, Int> = emptyMap(),
    /** The contacts could not be read, so the file cannot say who its per-person choices are about. */
    val contactsUnread: Boolean = false,
    /** People with choices who are not in the contacts, so another phone cannot match them. */
    val peopleNotInContacts: Int = 0,
    /** The call history could not be read to its end, so some or all of it is not in the file. */
    val callHistoryUnread: Boolean = false,
) {
    val complete: Boolean get() = this == LeftOut()
}

/**
 * Saved choices that cannot be read and that the user has not acknowledged. Neither export nor
 * import goes on then, so that no restriction is lost without a word.
 */
enum class UnreadableArea { RecordingChoices, Places, PersonChoices, BlockingRules }

/** Why a transfer stopped, apart from anything wrong with the file itself. */
enum class TransferFailure {
    /** The stream given by the caller could not be read or written. */
    Stream,

    /** The app's own data or files could not be read or written, such as with no space left. */
    Storage,
}

sealed interface ExportResult {
    /** The whole file was written. */
    data class Done(val contents: ExportContents, val leftOut: LeftOut = LeftOut()) : ExportResult

    data class Blocked(val areas: Set<UnreadableArea>) : ExportResult

    /** What was written is not a usable file and should be removed. */
    data class Failed(val failure: TransferFailure) : ExportResult
}

/** What came of reading a file. Nothing on the phone has changed in any case. */
sealed interface ReadResult {
    /** The whole file was read and checked. Nothing is saved until [PendingImport.apply]. */
    data class Ready(val pending: PendingImport) : ReadResult

    data object NotAnExport : ReadResult

    /** A newer version of the app wrote the file. */
    data class NewerVersion(val version: Int) : ReadResult

    /** The passphrase does not fit the file. */
    data object WrongPassphrase : ReadResult

    /** The file is cut short, changed or not as this app writes it. */
    data object Damaged : ReadResult

    data class Failed(val failure: TransferFailure) : ReadResult
}

/** Someone of the file with choices that were not given to a contact of this phone. */
data class UnplacedPerson(
    /** Their name, or number, as the file gives it; null when it gives neither. */
    val name: String?,
    /** More than one contact could be meant, or name and number disagree. Otherwise none fits. */
    val ambiguous: Boolean,
)

/** How many items of the file were saved, and how many were passed over for this phone's own. */
data class ImportReport(
    val saved: Map<ExportCategory, Int> = emptyMap(),
    val kept: Map<ExportCategory, Int> = emptyMap(),
    /** The people whose choices were not given to a contact here. */
    val unplaced: List<UnplacedPerson> = emptyList(),
    /** The file has choices about people and the contacts could not be read, so nobody was matched. */
    val contactsUnread: Boolean = false,
    val history: HistoryRestore = HistoryRestore(),
    /** What the exporting phone could not carry. Older files do not attest to completeness. */
    val omissions: LeftOut? = LeftOut(),
    /** What the exporter chose to include. */
    val fileOptions: ExportOptions = ExportOptions(),
    /** Replace was requested but the file could only be merged safely. */
    val replacementSkipped: Boolean = false,
) {
    /** Whether everything went where it belongs. */
    val complete: Boolean
        get() = omissions?.complete == true && fileOptions.includeRecordings && fileOptions.includeTranscripts &&
            !replacementSkipped && unplaced.isEmpty() && !contactsUnread &&
            history.failed == 0 && history.unmatchedLines == 0
}

sealed interface ApplyResult {
    data class Applied(val report: ImportReport) : ApplyResult

    /** Nothing changed. The same import can be applied again once the user has acknowledged. */
    data class Blocked(val areas: Set<UnreadableArea>) : ApplyResult

    /** Nothing changed. */
    data class Failed(val failure: TransferFailure) : ApplyResult
}

/** What a file in the app's storage is for. */
enum class MediaKind { Portrait, Ringtone, Greeting, Recording, Message }

/**
 * The audio and picture files of the app, as export and import need them. Files are removed through
 * the storage's own remover, which must be able to remove any file named by [newFile] and answer
 * that it is gone for one never written. Calls block and are made off the main thread.
 */
interface ExportMedia {
    /** The file's length in bytes, or null when it is gone. Used only to show progress. */
    fun size(file: FileRef): Long?

    /** The file's plain content, or null when it is gone. A file kept encrypted is opened here. */
    fun read(file: FileRef): InputStream?

    /**
     * A name never used before for a new file. Nothing is created yet. A file of kind
     * [MediaKind.Recording] or [MediaKind.Message] is kept encrypted, which an import relies on for
     * the call history it puts aside.
     */
    fun newFile(kind: MediaKind): FileRef

    /** Where the content of a file named by [newFile] is written. */
    fun write(file: FileRef): OutputStream
}

/** Export and import of the user's real data. All functions are main-safe. */
interface DataTransfer {
    /**
     * Writes everything to [output], encrypted under [passphrase]. The stream is flushed and left
     * open, and the passphrase is neither kept nor changed. Cancelling the coroutine stops the
     * export; a file that is not complete is refused by [read].
     *
     * @param onProgress called off the main thread
     * @throws IllegalArgumentException for an empty passphrase
     */
    suspend fun export(
        output: OutputStream,
        passphrase: CharArray,
        options: ExportOptions = ExportOptions(),
        onProgress: (TransferProgress) -> Unit = {},
    ): ExportResult

    /**
     * Reads [input] to its end and checks all of it. Audio and pictures are put aside in new files
     * that nothing refers to; they are removed unless the import is applied, also after the app is
     * stopped. Nothing else changes. The stream is left open.
     *
     * @param onProgress called off the main thread
     */
    suspend fun read(
        input: InputStream,
        passphrase: CharArray,
        onProgress: (TransferProgress) -> Unit = {},
    ): ReadResult
}

/** A file that has been read and checked, waiting for the user's choice. End it one way or the other. */
interface PendingImport {
    val contents: ExportContents

    /**
     * Saves the file's data, all of it or none. Once saving has begun it runs to the end. Any
     * outcome but [ApplyResult.Blocked], cancelling included, ends this import.
     *
     * @throws IllegalStateException when this import has already ended
     */
    suspend fun apply(mode: ImportMode = ImportMode.Merge): ApplyResult

    /** Gives the import up and removes what was put aside. Does nothing after it has ended. */
    suspend fun discard()
}
