// Jev-Style-2B-Decision-v4.2 GGUF on-device triage classifier via stock llama.cpp JNI.
// Runs 1 single block-causal prefill over compact summaries + to-dos, scoring Spam, Urgent,
// Follow-up, and Appointment in ~50-80ms on Snapdragon 8 Elite without generating text.

package dev.smartdialer.engine.summary

import android.app.ActivityManager
import android.content.Context
import dev.smartdialer.domain.speech.DecisionScores
import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.domain.speech.LabelDecision
import dev.smartdialer.domain.speech.LabelThresholds
import dev.smartdialer.domain.speech.LoadedModel
import dev.smartdialer.domain.speech.ModelCoordinator
import dev.smartdialer.domain.speech.ModelSlot
import dev.smartdialer.domain.speech.SummaryClassifier
import dev.smartdialer.domain.speech.isLabelDecisionUncertain
import dev.smartdialer.domain.speech.normalizeWithCustomLabels
import dev.smartdialer.domain.speech.resolveSummaryLabels
import dev.smartdialer.model.CustomLabel
import dev.smartdialer.model.MAX_CUSTOM_LABELS
import dev.smartdialer.model.ModelKind
import dev.smartdialer.model.SummaryLabel
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

/** Exact GGUF filename in the imported decision model's folder (ModelCatalog.builtIn). */
const val JEV_FILE = "Jev-Style-2B-Decision-v4.2-Q4_K_M.gguf"

/** Frozen global calibration temperature from Jev-Style-2B-Decision-v4.2 readout_config.json. */
internal const val JEV_TEMPERATURE = 0.88135756f

private const val JEV_MIN_FREE_BYTES = 1_200L shl 20 // ~1.2 GB free required before loading
private const val JEV_CPU_THREADS = 4

private object JevNative {
    @Volatile
    private var loaded = false

    fun ensureLoaded() {
        if (!loaded) {
            synchronized(this) {
                if (!loaded) {
                    System.loadLibrary("jev_jni")
                    loaded = true
                }
            }
        }
    }

    external fun nativeLoad(modelPath: String, threads: Int): Long

    external fun nativeScoreBinaryQuestions(
        handle: Long,
        stateText: String,
        questions: Array<String>,
        falseCriteria: Array<String>,
        trueCriteria: Array<String>,
        temperature: Float,
    ): FloatArray?

    external fun nativeClose(handle: Long)
}

internal interface DecisionSession : LoadedModel {
    suspend fun score(
        stateText: String,
        questions: Array<String>,
        falseCriteria: Array<String>,
        trueCriteria: Array<String>,
    ): FloatArray
}

private class NativeJevSession(
    private val handle: Long,
    private val thread: ExecutorCoroutineDispatcher,
) : DecisionSession {
    @Volatile
    private var closed = false

    override suspend fun score(
        stateText: String,
        questions: Array<String>,
        falseCriteria: Array<String>,
        trueCriteria: Array<String>,
    ): FloatArray = withContext(thread) {
        if (closed) throw EngineException(EngineProblem.Failed)
        JevNative.nativeScoreBinaryQuestions(
            handle = handle,
            stateText = stateText,
            questions = questions,
            falseCriteria = falseCriteria,
            trueCriteria = trueCriteria,
            temperature = JEV_TEMPERATURE,
        ) ?: throw EngineException(EngineProblem.Failed)
    }

    override suspend fun close() {
        if (closed) return
        closed = true
        withContext(NonCancellable) {
            try {
                withContext(thread) { JevNative.nativeClose(handle) }
            } finally {
                thread.close()
            }
        }
    }
}

/**
 * On-device Jev-Style-2B triage classifier for summarized calls and voicemails.
 * Coordinated through [coordinator] so it never competes with Parakeet or Gemma for RAM.
 */
fun jevSummaryClassifier(
    context: Context,
    coordinator: ModelCoordinator,
    modelDirectory: () -> File?,
    thresholds: LabelThresholds = LabelThresholds(),
): SummaryClassifier {
    val app = context.applicationContext
    fun file() = modelDirectory()?.resolve(JEV_FILE)?.takeIf { it.isFile }
    val slot = ModelSlot<DecisionSession>(ModelKind.Decision) {
        val model = file() ?: throw EngineException(EngineProblem.ModelMissing(ModelKind.Decision))
        loadJev(app, model)
    }
    return JevSummaryClassifier(
        coordinator = coordinator,
        slot = slot,
        installed = { file() != null },
        thresholds = thresholds,
    )
}

internal class JevSummaryClassifier(
    private val coordinator: ModelCoordinator,
    private val slot: ModelSlot<DecisionSession>,
    private val installed: () -> Boolean,
    private val thresholds: LabelThresholds = LabelThresholds(),
) : SummaryClassifier {
    override fun isInstalled(): Boolean = installed()

    override suspend fun classify(summaryText: String): Set<SummaryLabel> =
        classifyWithConfidence(summaryText).labels

    override suspend fun classifyWithConfidence(
        summaryText: String,
        customLabels: List<CustomLabel>,
    ): LabelDecision {
        val cleaned = summaryText.trim()
        if (cleaned.isEmpty()) return LabelDecision(emptySet(), uncertain = false)
        val activeCustom = customLabels.take(MAX_CUSTOM_LABELS)
        val allQuestions = if (activeCustom.isEmpty()) {
            QUESTIONS
        } else {
            QUESTIONS + activeCustom.map { custom ->
                val hint = custom.description.trim()
                if (hint.isNotEmpty()) {
                    "Does this call or voicemail belong to the category '${custom.name}' ($hint)?"
                } else {
                    "Does this call or voicemail belong to the category '${custom.name}'?"
                }
            }
        }
        val allFalse = if (activeCustom.isEmpty()) {
            FALSE_CRITERIA
        } else {
            FALSE_CRITERIA + activeCustom.map { custom ->
                "No, this message is not about ${custom.name}."
            }
        }
        val allTrue = if (activeCustom.isEmpty()) {
            TRUE_CRITERIA
        } else {
            TRUE_CRITERIA + activeCustom.map { custom ->
                val hint = custom.description.trim()
                if (hint.isNotEmpty()) {
                    "Yes, this message matches ${custom.name}: $hint."
                } else {
                    "Yes, this message matches ${custom.name}."
                }
            }
        }
        val expected = QUESTIONS.size + activeCustom.size
        val (scores, customScores) = coordinator.use(slot) { session ->
            val probs = session.score(cleaned, allQuestions, allFalse, allTrue)
            if (probs.size < expected) throw EngineException(EngineProblem.Failed)
            val builtIn = DecisionScores(
                spam = probs[0],
                urgent = probs[1],
                followUp = probs[2],
                appointment = probs[3],
                finance = probs[4],
                health = probs[5],
                delivery = probs[6],
                personal = probs[7],
            )
            val custom = FloatArray(activeCustom.size) { i -> probs[QUESTIONS.size + i] }
            builtIn to custom
        }
        val builtInLabels = resolveSummaryLabels(scores, thresholds)
        val matchedCustom = linkedSetOf<String>()
        if (SummaryLabel.Spam !in builtInLabels) {
            activeCustom.forEachIndexed { idx, label ->
                if (customScores[idx] >= CUSTOM_LABEL_THRESHOLD) matchedCustom += label.id
            }
        }
        val (normalizedBuiltIn, normalizedCustom) = normalizeWithCustomLabels(builtInLabels, matchedCustom)
        return LabelDecision(
            labels = normalizedBuiltIn,
            uncertain = isLabelDecisionUncertain(scores, customScores),
            customLabelIds = normalizedCustom,
        )
    }

    private companion object {
        const val CUSTOM_LABEL_THRESHOLD = 0.65f
        val QUESTIONS = arrayOf(
            "Is this call or voicemail spam, telemarketing, a robocall, a scam, or an unsolicited sales pitch (such as tax relief, debt reduction, loan offers, extended warranties, or fake 'final notice' deadlines)?",
            "Does this message require genuine urgent or same-day attention (not artificial sales or scam urgency)?",
            "Does the recipient need to call back, reply, or take a specific follow-up action?",
            "Is this about scheduling, confirming, rescheduling, or reminding about an appointment or meeting?",
            "Is this about money, billing, payments, banking, tolls, invoices, or insurance claims?",
            "Is this about healthcare, a doctor, clinic, nurse, pharmacy, prescription, or medical care?",
            "Is this about a package, shipping, courier, order, or delivery pickup?",
            "Is this a personal call or message from a friend, family member, or roommate?",
        )
        val FALSE_CRITERIA = arrayOf(
            "No, this is a legitimate personal call or an expected communication from a real provider, employer, clinic, carrier, or known contact.",
            "No, it is routine, promotional, or can wait without urgent impact.",
            "No action, reply, or callback is needed.",
            "No, it is not about an appointment or scheduled meeting.",
            "No, it is not about bills, banking, payments, or financial accounts.",
            "No, it is not about medical care, health plans, doctors, or prescriptions.",
            "No, it is not about a package, shipment, or delivery.",
            "No, this is from a business, organization, automated system, or stranger.",
        )
        val TRUE_CRITERIA = arrayOf(
            "Yes, this is spam, a robocall, telemarketing, a scam, or an unsolicited pitch (e.g. tax relief programs, unfiled tax returns, debt/loan offers, car warranty, or 'final attempt before programs expire').",
            "Yes, it involves a real emergency, tight personal deadline, medical or safety issue, or genuinely time-sensitive matter.",
            "Yes, the recipient needs to return a call, send information, pay something, or complete a task.",
            "Yes, it concerns booking, confirming, changing, or reminding about an appointment or meeting.",
            "Yes, it involves a bill, payment, bank account, toll, invoice, refund, or financial matter.",
            "Yes, it involves a doctor, nurse, clinic, pharmacy, lab test, prescription, or health plan.",
            "Yes, it involves tracking, delivering, reattempting, or picking up a package or order.",
            "Yes, it is a personal message from family, a friend, or someone known socially.",
        )
    }
}

private suspend fun loadJev(context: Context, model: File): NativeJevSession {
    val memory = ActivityManager.MemoryInfo()
    context.getSystemService(ActivityManager::class.java).getMemoryInfo(memory)
    if (memory.lowMemory || memory.availMem < JEV_MIN_FREE_BYTES) {
        throw EngineException(EngineProblem.LoadFailed(ModelKind.Decision))
    }
    val thread = Executors.newSingleThreadExecutor { Thread(it, "decision-model") }.asCoroutineDispatcher()
    var handle = 0L
    try {
        handle = withContext(thread) {
            JevNative.ensureLoaded()
            JevNative.nativeLoad(model.absolutePath, JEV_CPU_THREADS)
        }
        if (handle == 0L) {
            throw EngineException(EngineProblem.LoadFailed(ModelKind.Decision))
        }
        return NativeJevSession(handle, thread)
    } catch (failed: Throwable) {
        withContext(NonCancellable) {
            if (handle != 0L) {
                try {
                    withContext(thread) { JevNative.nativeClose(handle) }
                } catch (_: Throwable) {
                }
            }
            thread.close()
        }
        if (failed is EngineException) throw failed
        throw EngineException(EngineProblem.LoadFailed(ModelKind.Decision))
    }
}
