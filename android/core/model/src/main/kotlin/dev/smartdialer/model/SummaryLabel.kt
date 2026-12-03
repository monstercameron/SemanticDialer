package dev.smartdialer.model

/**
 * Calibrated triage labels assigned to summarized calls and voicemails.
 *
 * [Spam] is strictly exclusive (never combined with other labels and never fires urgent alerts).
 * [Urgent], [FollowUp], and [Appointment] are multi-label. [Fyi] is the fallback when none of the
 * action or spam labels apply.
 */
enum class SummaryLabel {
    Urgent,
    FollowUp,
    Appointment,
    Finance,
    Health,
    Delivery,
    Personal,
    Spam,
    Fyi,
}

/**
 * On-device model capacity limits for user-defined custom labels.
 *
 * Jev-Style-2B runs one binary forward pass per label question (~0.9s each) and Gemma 4 E2B
 * includes all label definitions inside a 2048-token prompt with a compact label output budget.
 * Capping custom labels at [MAX_CUSTOM_LABELS] keeps total latency and prompt budget bounded.
 */
const val MAX_CUSTOM_LABELS = 6
const val MAX_CUSTOM_LABEL_NAME_CHARS = 24
const val MAX_CUSTOM_LABEL_DESCRIPTION_CHARS = 120

/** A user-defined triage label evaluated alongside built-in [SummaryLabel]s. */
data class CustomLabel(
    val id: String,
    val name: String,
    val description: String = "",
)
