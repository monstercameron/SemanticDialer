package dev.smartdialer.platform.telecom.screening

import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.model.Party
import dev.smartdialer.platform.telecom.Scheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.time.Duration
import java.util.concurrent.atomic.AtomicBoolean

/**
 * How long a decision may take. Android waits five seconds for the screening service, counted from
 * before the app's process may even have started.
 */
val SCREENING_LIMIT: Duration = Duration.ofSeconds(3)

/**
 * Answers every call once and in time. A decision that fails, or is not made by [limit], lets the
 * call ring. The limit runs on [timer], so it holds even when the work is stuck.
 */
class DeadlineScreening(
    private val decide: suspend (ScreenedCall) -> ScreeningVerdict,
    private val journal: ScreeningJournal,
    private val time: TimeSource,
    private val scope: CoroutineScope,
    private val timer: Scheduler,
    /** Told after Android has its answer. */
    private val decided: suspend (ScreeningRecord, Party) -> Unit = { _, _ -> },
    private val limit: Duration = SCREENING_LIMIT,
    private val log: (String) -> Unit = {},
) {
    /** [respond] is called exactly once, on any thread. */
    fun start(call: ScreenedCall, source: ScreeningSource, respond: (ScreeningVerdict) -> Unit) {
        val answered = AtomicBoolean()

        fun answer(verdict: ScreeningVerdict) {
            if (!answered.compareAndSet(false, true)) return
            // Outgoing calls and unreadable ones are not decisions worth keeping.
            val party = call.party.takeIf { call.direction == ScreenedDirection.Incoming }
            val record = party?.let { remember(call, verdict, source) }
            attempt("answer") { respond(verdict) }
            if (party != null && record != null) {
                scope.launch {
                    attempt("save") { journal.persist() }
                    try {
                        decided(record, party)
                    } catch (e: Exception) {
                        log("The app could not keep a decision: ${e.javaClass.simpleName}")
                    }
                }
            }
        }

        fun letThrough(outcome: ScreeningOutcome) = ScreeningVerdict(
            CallTreatment.Ring,
            signals = CallSignals(call.verification),
            outcome = outcome,
        )

        val deadline = timer.schedule(limit) {
            log("Screening took too long; the call rings.")
            answer(letThrough(ScreeningOutcome.TimedOut))
        }
        val work = scope.launch {
            val verdict = try {
                decide(call)
            } catch (e: Throwable) {
                // Nothing that goes wrong here may cost the user a call.
                log("Screening failed; the call rings: ${e.javaClass.simpleName}")
                letThrough(ScreeningOutcome.Failed)
            }
            answer(verdict)
            deadline.cancel()
        }
        // Work that ends without an answer, because the scope was cancelled, still answers.
        work.invokeOnCompletion { if (it != null) answer(letThrough(ScreeningOutcome.Failed)) }
    }

    private fun remember(call: ScreenedCall, verdict: ScreeningVerdict, source: ScreeningSource): ScreeningRecord? {
        var kept: ScreeningRecord? = null
        attempt("remember") {
            val record = ScreeningRecord(
                createdAt = call.createdAt,
                decidedAt = time.now(),
                treatment = verdict.treatment,
                reason = verdict.reason,
                wanted = verdict.wanted,
                outcome = verdict.outcome,
                verification = verdict.signals.verification,
                likelySpam = verdict.signals.likelySpam,
                source = source,
                doNotCall = verdict.signals.doNotCall,
            )
            journal.remember(RememberedCall(record, verdict.signals, call.number))
            kept = record
        }
        return kept
    }

    private fun attempt(what: String, action: () -> Unit) {
        try {
            action()
        } catch (e: Exception) {
            log("Screening could not $what: ${e.javaClass.simpleName}")
        }
    }
}
