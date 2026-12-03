// On-device decision labeling for summarized calls and voicemails (Jev-Style-2B).

package dev.smartdialer.domain.speech

import dev.smartdialer.model.SummaryLabel

/** Calibrated probabilities (0..1) returned by the decision model for each triage question. */
data class DecisionScores(
    val spam: Float,
    val urgent: Float,
    val followUp: Float,
    val appointment: Float,
)

/** Decision thresholds for turning calibrated probabilities into final [SummaryLabel]s. */
data class LabelThresholds(
    val spam: Float = 0.65f,
    val urgent: Float = 0.65f,
    val followUp: Float = 0.60f,
    val appointment: Float = 0.65f,
)

/**
 * Resolves calibrated probabilities into final triage labels:
 * 1. [SummaryLabel.Spam] is strictly exclusive — if spam triggers, it suppresses every other label.
 * 2. Otherwise, [SummaryLabel.Urgent], [SummaryLabel.FollowUp], and [SummaryLabel.Appointment]
 *    are multi-label.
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
    if (labels.isEmpty()) labels += SummaryLabel.Fyi
    return labels
}

/** Normalizes a manually edited label set so [SummaryLabel.Spam] stays exclusive. */
fun normalizeSummaryLabels(labels: Set<SummaryLabel>): Set<SummaryLabel> {
    if (SummaryLabel.Spam in labels) return setOf(SummaryLabel.Spam)
    val actions = labels.filterTo(linkedSetOf()) {
        it == SummaryLabel.Urgent || it == SummaryLabel.FollowUp || it == SummaryLabel.Appointment
    }
    return if (actions.isNotEmpty()) actions else if (SummaryLabel.Fyi in labels) setOf(SummaryLabel.Fyi) else emptySet()
}

/** On-device decision model that labels a compact call or voicemail summary. */
interface SummaryClassifier {
    /** Whether the decision model file is imported and ready to load. */
    fun isInstalled(): Boolean

    /** Classifies [summaryText] (summary points + to-dos) into calibrated [SummaryLabel]s. */
    suspend fun classify(summaryText: String): Set<SummaryLabel>
}
