/*
 * Summing up a call: clean the transcript, ask the model about each part, keep only what the
 * transcript supports, and put the parts together.
 */
package dev.smartdialer.engine.summary

import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.domain.speech.LoadedModel
import dev.smartdialer.domain.speech.ModelCoordinator
import dev.smartdialer.domain.speech.ModelSlot
import dev.smartdialer.domain.speech.Summarizer
import dev.smartdialer.model.CallSummary
import dev.smartdialer.model.ModelKind
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** A loaded text model. */
interface TextModel : LoadedModel {
    /**
     * The model's answer to [message] under the standing [instructions], in a conversation of its
     * own, of at most [maxOutputTokens] tokens. Cancelling stops the model before this returns.
     * [onText] hears how many characters have been written so far, on any thread.
     */
    suspend fun generate(
        instructions: String,
        message: String,
        maxOutputTokens: Int,
        onText: (Int) -> Unit = {},
    ): String
}

/** The phone had too little free memory for the model. It is the cause of an [EngineException]. */
class NotEnoughMemory(message: String, cause: Throwable? = null) : Exception(message, cause)

/** How much the model is given and how much is kept. */
data class SummaryLimits(
    /** The tokens of one conversation, question and answer together. */
    val contextTokens: Int = 8_192,
    /** The longest answer. */
    val outputTokens: Int = 1_024,
    val maxPoints: Int = 6,
    val maxNextSteps: Int = 8,
) {
    init {
        require(outputTokens > 0 && maxPoints > 0 && maxNextSteps > 0) { "Summary limits must be positive." }
        require(partBudget(this) >= MIN_PART_TOKENS) { "The context leaves no room for a transcript." }
    }
}

/** What summing up is doing. */
enum class SummaryStage {
    /** Waiting for its turn, then loading the model. This can take a while. */
    Loading,

    /** Reading the transcript, part by part. */
    Reading,

    /** Putting the parts' notes together. */
    Merging,
    Done,
}

/** How far a summary has got: [fraction] runs from 0 to 1; [part] of [parts] is being read. */
data class SummaryProgress(val stage: SummaryStage, val fraction: Float, val part: Int = 0, val parts: Int = 0)

/** A summary and how it was made. */
data class SummaryResult(
    val summary: CallSummary,
    /**
     * The model gave no point the transcript supports, so the points are lines quoted from the call.
     * They should not be presented as the model's summary.
     */
    val quoted: Boolean = false,
    /** How many of the model's items were dropped as unsupported. */
    val dropped: Int = 0,
)

/** No item is longer than this; a longer one is dropped. */
private const val MAX_ITEM_CHARS = 300

/** The length of a usual answer, for showing progress within a part. */
private const val USUAL_ANSWER_CHARS = 900f
private const val MAX_MERGE_PASSES = 3
private const val MAX_QUOTES = 3
private const val MAX_QUOTE_CHARS = 200

/** Reading takes this much of the progress bar; merging takes the rest. */
private const val READING_SHARE = 0.9f

/**
 * Sums up transcripts with the model of [slot], which [coordinator] loads for the work and releases
 * afterwards. [isInstalled] says whether the model has been imported.
 *
 * Failures are thrown as [EngineException]: [EngineProblem.ModelMissing]; [EngineProblem.LoadFailed];
 * [EngineProblem.Interrupted] when a call needed the memory; and [EngineProblem.Failed]. Where
 * memory ran short, the cause is [NotEnoughMemory].
 */
class TranscriptSummarizer(
    private val coordinator: ModelCoordinator,
    private val slot: ModelSlot<TextModel>,
    private val isInstalled: () -> Boolean,
    private val limits: SummaryLimits = SummaryLimits(),
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : Summarizer {
    override suspend fun summarize(lines: List<TranscriptLine>): CallSummary = summarizeWithDetails(lines).summary

    /** As [summarize], saying how it went. [onProgress] may be called on any thread. */
    suspend fun summarizeWithDetails(
        lines: List<TranscriptLine>,
        onProgress: (SummaryProgress) -> Unit = {},
    ): SummaryResult = withContext(dispatcher) {
        val spoken = cleanTranscript(lines)
        if (spoken.isEmpty()) {
            onProgress(SummaryProgress(SummaryStage.Done, 1f))
            return@withContext SummaryResult(CallSummary(emptyList()))
        }
        if (!isInstalled()) throw EngineException(EngineProblem.ModelMissing(ModelKind.Summary))
        val parts = chunk(spoken, partBudget(limits))
        onProgress(SummaryProgress(SummaryStage.Loading, 0f, parts = parts.size))
        val result = coordinator.use(slot) { model -> run(model, spoken, parts, onProgress) }
        onProgress(SummaryProgress(SummaryStage.Done, 1f, parts.size, parts.size))
        result
    }

    private suspend fun run(
        model: TextModel,
        spoken: List<SpokenLine>,
        parts: List<List<SpokenLine>>,
        onProgress: (SummaryProgress) -> Unit,
    ): SummaryResult {
        val whole = Evidence(spoken.map { it.text })
        val points = mutableListOf<String>()
        val steps = mutableListOf<String>()
        var dropped = 0
        parts.forEachIndexed { index, part ->
            fun report(within: Float) = onProgress(
                SummaryProgress(
                    SummaryStage.Reading,
                    (index + within) / parts.size * READING_SHARE,
                    index + 1,
                    parts.size,
                ),
            )
            report(0f)
            val answer = ask(model, summaryPrompt(part, index + 1, parts.size, limits)) {
                report((it / USUAL_ANSWER_CHARS).coerceAtMost(READING_SHARE))
            }
            val draft = parseAnswer(answer) ?: return@forEachIndexed
            // Each part's notes must be supported by that part.
            val evidence = if (parts.size == 1) whole else Evidence(part.map { it.text })
            val goodPoints = draft.points.filter { it.length <= MAX_ITEM_CHARS && evidence.supports(it) }
            val goodSteps = draft.steps.mapNotNull { checkStep(it, evidence) }
            dropped += draft.points.size - goodPoints.size + draft.steps.size - goodSteps.size
            points += goodPoints
            steps += goodSteps
        }

        var merged = distinct(points)
        if (merged.size > limits.maxPoints && parts.size > 1) {
            onProgress(SummaryProgress(SummaryStage.Merging, READING_SHARE, parts.size, parts.size))
            merged = merge(model, merged, whole)
        }
        val quoted = merged.isEmpty()
        val summary = CallSummary(
            points = if (quoted) quotes(spoken) else spread(merged, limits.maxPoints),
            // What was agreed late in a call usually settles what was said before.
            nextSteps = distinct(steps).takeLast(limits.maxNextSteps),
        )
        return SummaryResult(summary, quoted, dropped)
    }

    /** Asks the model to shorten the points, in as many goes as the context needs. */
    private suspend fun merge(model: TextModel, points: List<String>, evidence: Evidence): List<String> {
        var current = points
        repeat(MAX_MERGE_PASSES) {
            if (current.size <= limits.maxPoints) return current
            val batches = batches(current, partBudget(limits))
            val shorter = batches.flatMap { batch ->
                // Each batch gets its share of the points.
                val share = (limits.maxPoints / batches.size).coerceAtLeast(1)
                val answer = ask(model, mergePrompt(batch, share))
                val good = parseAnswer(answer)?.points.orEmpty()
                    .filter { it.length <= MAX_ITEM_CHARS && evidence.supports(it) }
                spread(distinct(good).ifEmpty { batch }, share)
            }
            if (shorter.size >= current.size) return current
            current = shorter
        }
        return current
    }

    private fun batches(points: List<String>, budget: Int): List<List<String>> {
        val batches = mutableListOf<MutableList<String>>()
        var used = 0
        for (point in points) {
            val cost = estimateTokens(point) + 2
            if (batches.isEmpty() || used + cost > budget) {
                batches += mutableListOf<String>()
                used = 0
            }
            batches.last() += point
            used += cost
        }
        return batches
    }

    private suspend fun ask(model: TextModel, prompt: Prompt, onText: (Int) -> Unit = {}): String {
        currentCoroutineContext().ensureActive()
        return try {
            model.generate(prompt.instructions, prompt.message, limits.outputTokens, onText)
        } catch (known: EngineException) {
            throw known
        } catch (cancelled: CancellationException) {
            // Ours is passed on; one the model made up by itself is a failure.
            currentCoroutineContext().ensureActive()
            throw EngineException(EngineProblem.Failed, cancelled)
        } catch (failed: Exception) {
            throw EngineException(EngineProblem.Failed, asMemoryProblem(failed))
        } catch (full: OutOfMemoryError) {
            throw EngineException(EngineProblem.Failed, NotEnoughMemory("Out of memory while summing up.", full))
        }
    }
}

private val MEMORY_WORDS = Regex(
    "out of memory|resource.?exhausted|bad_alloc|cannot allocate|failed to allocate|\\boom\\b",
    RegexOption.IGNORE_CASE,
)

/** [failed] as [NotEnoughMemory] when the runtime's message says that memory ran out. */
internal fun asMemoryProblem(failed: Throwable): Throwable =
    if (failed.message?.let(MEMORY_WORDS::containsMatchIn) == true) {
        NotEnoughMemory("The model ran out of memory.", failed)
    } else {
        failed
    }

/** The step as it will be shown, with the time as said, or null when it is not supported. */
private fun checkStep(step: DraftStep, evidence: Evidence): String? {
    if (step.text.length > MAX_ITEM_CHARS || !evidence.supports(step.text)) return null
    // A time that was not said in those words is left out, not repaired.
    val time = step.time.trim().trimEnd('.')
    val add = time.isNotEmpty() && time.length <= MAX_ITEM_CHARS && !step.text.contains(time, ignoreCase = true) &&
        !isSteering(time) && evidence.saidVerbatim(time)
    return if (add) "${step.text.trimEnd('.')} ($time)" else step.text
}

private fun distinct(items: List<String>): List<String> =
    items.fold(emptyList()) { kept, item -> if (kept.any { sameItem(it, item) }) kept else kept + item }

/** At most [count] of [items], taken evenly from the start of the call to its end. */
private fun spread(items: List<String>, count: Int): List<String> =
    if (items.size <= count) items else List(count) { items[it * items.size / count] }

/** The longest things said, quoted word for word, in the order said. Nothing here is made up. */
private fun quotes(lines: List<SpokenLine>): List<String> = lines.withIndex()
    .sortedByDescending { it.value.text.length }
    .take(MAX_QUOTES)
    .sortedBy { it.index }
    .map { (_, line) ->
        val who = when (line.speaker) {
            Speaker.Me -> "You said"
            Speaker.Them -> "They said"
            Speaker.Assistant -> "The assistant said"
        }
        val text = if (line.text.length <= MAX_QUOTE_CHARS) {
            line.text
        } else {
            line.text.take(MAX_QUOTE_CHARS).substringBeforeLast(' ') + "…"
        }
        "$who: \"$text\""
    }
