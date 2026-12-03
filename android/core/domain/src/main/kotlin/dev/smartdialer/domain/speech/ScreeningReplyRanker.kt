// Live Jev-Style-2B ranking of screening follow-up response pills while a call is being screened.

package dev.smartdialer.domain.speech

import dev.smartdialer.domain.assistant.Reply

/** Ranked follow-up reply pills for an active screened call, best-first. */
data class RankedReplies(
    val ordered: List<Reply> = Reply.entries,
    val likelySpam: Boolean = false,
)

/**
 * Ranks [Reply] pills from the live screening transcript.
 * Runs on a `servesCall = true` [ModelSlot] so it coexists with Parakeet live transcription.
 */
interface ScreeningReplyRanker {
    fun isInstalled(): Boolean

    suspend fun rankReplies(transcriptText: String): RankedReplies
}
