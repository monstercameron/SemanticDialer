// Live Jev-Style-2B reply pill ranker for active call screening.
// Uses a `servesCall = true` ModelSlot so ModelCoordinator keeps Jev loaded alongside
// Parakeet LiveTranscription during an active screened call without interrupting live captions.

package dev.smartdialer.engine.summary

import android.content.Context
import dev.smartdialer.domain.assistant.Reply
import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.domain.speech.ModelCoordinator
import dev.smartdialer.domain.speech.ModelSlot
import dev.smartdialer.domain.speech.RankedReplies
import dev.smartdialer.domain.speech.ScreeningReplyRanker
import dev.smartdialer.model.ModelKind
import java.io.File

/**
 * Live screening reply ranker powered by Jev-Style-2B.
 * Coexists in memory with Parakeet live STT via `servesCall = true`.
 */
fun jevScreeningReplyRanker(
    context: Context,
    coordinator: ModelCoordinator,
    modelDirectory: () -> File?,
): ScreeningReplyRanker {
    val app = context.applicationContext
    fun file() = modelDirectory()?.resolve(JEV_FILE)?.takeIf { it.isFile }
    val slot = ModelSlot<DecisionSession>(ModelKind.Decision, servesCall = true) {
        val model = file() ?: throw EngineException(EngineProblem.ModelMissing(ModelKind.Decision))
        loadJev(app, model)
    }
    return JevScreeningReplyRanker(
        coordinator = coordinator,
        slot = slot,
        installed = { file() != null },
    )
}

internal class JevScreeningReplyRanker(
    private val coordinator: ModelCoordinator,
    private val slot: ModelSlot<DecisionSession>,
    private val installed: () -> Boolean,
) : ScreeningReplyRanker {
    override fun isInstalled(): Boolean = installed()

    override suspend fun rankReplies(transcriptText: String): RankedReplies {
        val cleaned = transcriptText.trim()
        if (cleaned.isEmpty()) return RankedReplies()
        val probs = coordinator.use(slot) { session ->
            val out = session.score(cleaned, QUESTIONS, FALSE_CRITERIA, TRUE_CRITERIA)
            if (out.size < QUESTIONS.size) throw EngineException(EngineProblem.Failed)
            out
        }
        return rankRepliesFromScores(probs)
    }

    internal companion object {
        private const val LIVE_SPAM_THRESHOLD = 0.60f

        private val CANDIDATE_REPLIES = listOf(
            Reply.WhoIsThis,
            Reply.IsItUrgent,
            Reply.TellMeMore,
            Reply.OneMoment,
            Reply.CallYouBack,
            Reply.LeaveMessage,
        )

        fun rankRepliesFromScores(probs: FloatArray): RankedReplies {
            val likelySpam = probs.isNotEmpty() && probs[0] >= LIVE_SPAM_THRESHOLD
            val scored = CANDIDATE_REPLIES.mapIndexed { index, reply ->
                reply to (probs.getOrNull(index + 1) ?: 0f)
            }
            val ordered = scored.sortedByDescending { it.second }.map { it.first }
            return RankedReplies(ordered = ordered, likelySpam = likelySpam)
        }

        val QUESTIONS = arrayOf(
            "Is this caller likely spam, telemarketing, a robocall, a scam, or an unsolicited sales pitch?",
            "Has the caller failed to clearly state who they are, so asking 'Who is this?' is the best reply?",
            "Does this call sound potentially urgent or time-sensitive, so asking 'Is it urgent?' is helpful?",
            "Was the caller vague or brief, so asking 'Tell me more' would clarify why they are calling?",
            "Is this a legitimate caller worth asking to hold for one moment while the user picks up?",
            "Is this a legitimate call that can wait, so saying 'I'll call you back' is the best response?",
            "Does the caller have detailed information that is best captured by asking them to leave a message?",
        )

        val FALSE_CRITERIA = arrayOf(
            "No, this appears to be a legitimate personal or expected business call.",
            "No, the caller already clearly identified themselves.",
            "No, this sounds routine or promotional rather than urgent.",
            "No, the caller already explained the reason for calling clearly.",
            "No, the user should not pause to pick up this call.",
            "No, a callback is not the best fit here.",
            "No, asking them to leave a message is not needed.",
        )

        val TRUE_CRITERIA = arrayOf(
            "Yes, this sounds like spam, a robocall, telemarketing, or an unsolicited pitch.",
            "Yes, the caller has not said their name or organization clearly yet.",
            "Yes, the caller mentions an urgent issue, deadline, delivery, or emergency.",
            "Yes, the caller gave very little context and more details would help.",
            "Yes, this is a legitimate caller the user might want to answer in a moment.",
            "Yes, this is a legitimate matter that can be handled with a callback later.",
            "Yes, asking the caller to leave full details as a message is ideal.",
        )
    }
}
