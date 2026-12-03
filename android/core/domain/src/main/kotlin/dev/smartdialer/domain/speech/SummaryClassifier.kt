// On-device decision labeling for summarized calls and voicemails (Jev-Style-2B).

package dev.smartdialer.domain.speech

import dev.smartdialer.model.CustomLabel
import dev.smartdialer.model.SummaryLabel

/** Calibrated probabilities (0..1) returned by the decision model for each triage question. */
data class DecisionScores(
    val spam: Float,
    val urgent: Float,
    val followUp: Float,
    val appointment: Float,
    val finance: Float = 0f,
    val health: Float = 0f,
    val delivery: Float = 0f,
    val personal: Float = 0f,
)

/** Decision thresholds for turning calibrated probabilities into final [SummaryLabel]s. */
data class LabelThresholds(
    val spam: Float = 0.50f,
    val urgent: Float = 0.70f,
    val followUp: Float = 0.60f,
    val appointment: Float = 0.65f,
    val finance: Float = 0.65f,
    val health: Float = 0.65f,
    val delivery: Float = 0.65f,
    val personal: Float = 0.65f,
)

/**
 * Resolves calibrated probabilities into final triage labels:
 * 1. [SummaryLabel.Spam] is strictly exclusive — if spam triggers, it suppresses every other label.
 * 2. Otherwise, action & topic labels ([SummaryLabel.Urgent], [SummaryLabel.FollowUp],
 *    [SummaryLabel.Appointment], [SummaryLabel.Finance], [SummaryLabel.Health],
 *    [SummaryLabel.Delivery], [SummaryLabel.Personal]) are multi-label.
 * 3. If none of the above trigger, falls back to [SummaryLabel.Fyi].
 */
fun resolveSummaryLabels(
    scores: DecisionScores,
    thresholds: LabelThresholds = LabelThresholds(),
): Set<SummaryLabel> {
    if (scores.spam >= thresholds.spam) return setOf(SummaryLabel.Spam)
    val labels = linkedSetOf<SummaryLabel>()
    if (scores.urgent >= thresholds.urgent) labels += SummaryLabel.Urgent
    if (scores.followUp >= thresholds.followUp) labels += SummaryLabel.FollowUp
    if (scores.appointment >= thresholds.appointment) labels += SummaryLabel.Appointment
    if (scores.finance >= thresholds.finance) labels += SummaryLabel.Finance
    if (scores.health >= thresholds.health) labels += SummaryLabel.Health
    if (scores.delivery >= thresholds.delivery) labels += SummaryLabel.Delivery
    if (scores.personal >= thresholds.personal) labels += SummaryLabel.Personal
    if (labels.isEmpty()) labels += SummaryLabel.Fyi
    return labels
}

/** Normalizes a manually edited label set so [SummaryLabel.Spam] stays exclusive. */
fun normalizeSummaryLabels(labels: Set<SummaryLabel>): Set<SummaryLabel> {
    if (SummaryLabel.Spam in labels) return setOf(SummaryLabel.Spam)
    val specific = labels.filterTo(linkedSetOf()) {
        it != SummaryLabel.Spam && it != SummaryLabel.Fyi
    }
    return if (specific.isNotEmpty()) specific else if (SummaryLabel.Fyi in labels) setOf(SummaryLabel.Fyi) else emptySet()
}

/**
 * Normalizes built-in + custom label sets together:
 * - [SummaryLabel.Spam] suppresses every other built-in and custom label.
 * - Any custom label suppresses [SummaryLabel.Fyi].
 */
fun normalizeWithCustomLabels(
    labels: Set<SummaryLabel>,
    customLabelIds: Set<String>,
): Pair<Set<SummaryLabel>, Set<String>> {
    if (SummaryLabel.Spam in labels) return setOf(SummaryLabel.Spam) to emptySet()
    val cleanCustom = customLabelIds.filterTo(linkedSetOf()) { it.isNotBlank() }
    val specific = labels.filterTo(linkedSetOf()) {
        it != SummaryLabel.Spam && it != SummaryLabel.Fyi
    }
    return when {
        cleanCustom.isNotEmpty() -> specific to cleanCustom
        specific.isNotEmpty() -> specific to emptySet()
        SummaryLabel.Fyi in labels -> setOf(SummaryLabel.Fyi) to emptySet()
        else -> emptySet<SummaryLabel>() to emptySet()
    }
}

/** Result of System-1 classification: provisional labels plus whether System-2 (Gemma) should refine them. */
data class LabelDecision(
    val labels: Set<SummaryLabel>,
    val uncertain: Boolean = false,
    val customLabelIds: Set<String> = emptySet(),
)

/** Result of System-2 (Gemma) refinement for built-in + custom labels. */
data class RefinedLabels(
    val labels: Set<SummaryLabel>,
    val customLabelIds: Set<String> = emptySet(),
)

/**
 * Returns true when System-1 (Jev-Style-2B) is not confident enough and the item should be deferred
 * to System-2 (Gemma) in the shared FIFO queue.
 *
 * Particularly cautious around the Spam gray zone (0.20..0.75) and borderline Urgent (0.35..0.80)
 * so fake-urgency scams are verified by Gemma before firing an Urgent notification.
 */
fun isLabelDecisionUncertain(
    scores: DecisionScores,
    customScores: FloatArray = FloatArray(0),
): Boolean {
    if (scores.spam in 0.20f..0.75f) return true
    if (scores.urgent in 0.35f..0.80f) return true
    val others = floatArrayOf(scores.followUp, scores.appointment, scores.finance, scores.health, scores.delivery, scores.personal)
    if (others.any { it in 0.40f..0.68f }) return true
    return customScores.any { it in 0.40f..0.68f }
}

/** On-device System-1 decision model that labels a compact call or voicemail summary. */
interface SummaryClassifier {
    /** Whether the decision model file is imported and ready to load. */
    fun isInstalled(): Boolean

    /** Classifies [summaryText] (summary points + to-dos) into calibrated [SummaryLabel]s. */
    suspend fun classify(summaryText: String): Set<SummaryLabel>

    /** Classifies [summaryText] against built-in + [customLabels] and reports System-2 uncertainty. */
    suspend fun classifyWithConfidence(
        summaryText: String,
        customLabels: List<CustomLabel> = emptyList(),
    ): LabelDecision = LabelDecision(classify(summaryText), uncertain = false)
}

/** On-device System-2 refiner (Gemma) used when System-1 (Jev) is uncertain. */
interface LabelRefiner {
    fun isInstalled(): Boolean

    suspend fun refineLabels(
        summaryText: String,
        customLabels: List<CustomLabel> = emptyList(),
    ): RefinedLabels
}
