// The work still to be done on recordings, kept in a small file so that it survives the process
// stopping. It holds ids and progress only: no number, name or word of any call.

package dev.smartdialer.aftercall

import dev.smartdialer.model.CallId
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.RecordingId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Duration

internal enum class WorkStage { Transcribe, Summarize, SummarizeVoicemail, RefineLabels }

private const val VOICEMAIL_JOB_PREFIX = "vm:"
private const val REFINE_JOB_PREFIX = "refine:"

internal fun voicemailJobKey(id: MessageId): RecordingId = RecordingId("$VOICEMAIL_JOB_PREFIX${id.value}")

internal fun voicemailCallKey(id: MessageId): CallId = CallId("$VOICEMAIL_JOB_PREFIX${id.value}")

internal fun refineJobKey(storeKey: String): RecordingId = RecordingId("$REFINE_JOB_PREFIX$storeKey")

internal fun refineCallKey(storeKey: String): CallId = CallId("$REFINE_JOB_PREFIX$storeKey")

internal val AfterCallJob.isVoicemail: Boolean
    get() = stage == WorkStage.SummarizeVoicemail

internal val AfterCallJob.isLabelRefinement: Boolean
    get() = stage == WorkStage.RefineLabels

internal val AfterCallJob.isRecordingJob: Boolean
    get() = !isVoicemail && !isLabelRefinement

internal fun AfterCallJob.messageIdOrNull(): MessageId? =
    if (isVoicemail && recording.value.startsWith(VOICEMAIL_JOB_PREFIX)) {
        MessageId(recording.value.removePrefix(VOICEMAIL_JOB_PREFIX))
    } else {
        null
    }

internal fun AfterCallJob.refineStoreKeyOrNull(): String? =
    if (isLabelRefinement && recording.value.startsWith(REFINE_JOB_PREFIX)) {
        recording.value.removePrefix(REFINE_JOB_PREFIX)
    } else {
        null
    }

/** Why a job waits. */
internal enum class WorkProblem {
    NoTranscriptionModel,
    NoSummaryModel,
    NotEnoughMemory,

    /** The user's recording choices cannot be read, so it is not known what to make. */
    ChoicesUnreadable,
    UnreadableAudio,
    Failed,
}

/** One recording's next piece of work. */
internal data class AfterCallJob(
    val recording: RecordingId,
    val call: CallId,
    val stage: WorkStage = WorkStage.Transcribe,
    /** Everything said before this time has been written down and saved. */
    val doneUpTo: Duration = Duration.ZERO,
    /** Runs begun since the last progress. A run that kills the process is counted too. */
    val attempts: Int = 0,
    /** Set while the job waits for something. */
    val problem: WorkProblem? = null,
    /** The user asked for this transcript by hand. */
    val asked: Boolean = false,
    /** The user asked to summarize this call right away even on battery. */
    val summarizeNow: Boolean = false,
)

/** Where the jobs are kept. */
internal interface JobFile {
    /** The saved text, or null when there is none. */
    fun read(): String?

    fun write(text: String)
}

internal class DiskJobFile(private val file: File) : JobFile {
    override fun read(): String? = if (file.exists()) file.readText() else null

    override fun write(text: String) {
        val next = File(file.path + ".next")
        next.parentFile?.mkdirs()
        FileOutputStream(next).use {
            it.write(text.toByteArray())
            it.fd.sync()
        }
        Files.move(next.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE)
    }
}

private const val HEADER = "smartdialer-after-call 1"
private const val SEPARATOR = "\t"
private const val MIN_FIELDS = 7
private const val MAX_FIELDS = 8

/**
 * The jobs, one for each recording and stage, in the order they were added. A line that cannot be
 * read is dropped: the recording is still there, and the user can ask for its transcript again.
 */
internal class JobStore(private val file: JobFile) {
    private val current = MutableStateFlow(load())

    val jobs: StateFlow<List<AfterCallJob>> = current.asStateFlow()

    fun find(recording: RecordingId): AfterCallJob? = current.value.firstOrNull { it.recording == recording }

    /** Adds [job] unless its recording has one. */
    @Synchronized
    fun add(job: AfterCallJob) {
        if (find(job.recording) == null) save(current.value + job)
    }

    /** Changes the job of [recording], if there still is one. */
    @Synchronized
    fun update(recording: RecordingId, change: (AfterCallJob) -> AfterCallJob) {
        if (find(recording) == null) return
        save(current.value.map { if (it.recording == recording) change(it) else it })
    }

    @Synchronized
    fun updateAll(change: (AfterCallJob) -> AfterCallJob) = save(current.value.map(change))

    @Synchronized
    fun remove(matching: (AfterCallJob) -> Boolean) = save(current.value.filterNot(matching))

    private fun save(next: List<AfterCallJob>) {
        if (next == current.value) return
        try {
            file.write(text(next))
        } catch (_: IOException) {
            // The work goes on in memory; after a restart some of it is done again.
        }
        current.value = next
    }

    private fun load(): List<AfterCallJob> {
        val lines = try {
            file.read()?.lines()?.filter { it.isNotEmpty() }.orEmpty()
        } catch (_: IOException) {
            emptyList()
        }
        if (lines.firstOrNull() != HEADER) return emptyList()
        return lines.drop(1).mapNotNull(::parse).distinctBy { it.recording }
    }

    private fun text(jobs: List<AfterCallJob>): String = buildString {
        appendLine(HEADER)
        for (job in jobs) {
            appendLine(
                listOf(
                    job.recording.value,
                    job.call.value,
                    job.stage.name,
                    job.doneUpTo.toMillis().toString(),
                    job.attempts.toString(),
                    job.problem?.name.orEmpty(),
                    job.asked.toString(),
                    job.summarizeNow.toString(),
                ).joinToString(SEPARATOR),
            )
        }
    }

    private fun parse(line: String): AfterCallJob? = try {
        val fields = line.split(SEPARATOR)
        require(fields.size in MIN_FIELDS..MAX_FIELDS)
        AfterCallJob(
            recording = RecordingId(fields[0]),
            call = CallId(fields[1]),
            stage = WorkStage.valueOf(fields[2]),
            doneUpTo = Duration.ofMillis(fields[3].toLong()),
            attempts = fields[4].toInt(),
            problem = fields[5].ifEmpty { null }?.let(WorkProblem::valueOf),
            asked = fields[6].toBooleanStrict(),
            summarizeNow = fields.getOrNull(7)?.toBooleanStrict() ?: false,
        )
    } catch (_: IllegalArgumentException) {
        null
    }
}
