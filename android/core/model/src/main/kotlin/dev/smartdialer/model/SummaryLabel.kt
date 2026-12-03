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
