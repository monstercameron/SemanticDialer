// One call the assistant has. The conversation is one coroutine, read from top to bottom; whatever
// can interrupt it (the user, the caller, the phone) ends it through `finish`, which stops every
// sound and permission at once. Everything runs on one dispatcher.
//
// No caller is left on a silent line: every wait has a limit, and whatever breaks rings the user
// and, if nobody comes, ends the call. An emergency callback is never ended.

package dev.smartdialer.domain.assistant

import dev.smartdialer.domain.recording.ConsentReason
import dev.smartdialer.domain.recording.InjectResult
import dev.smartdialer.domain.recording.RECORDING_NOTICE
import dev.smartdialer.domain.recording.RecordingGrant
import dev.smartdialer.domain.recording.RecordingState
import dev.smartdialer.domain.telecom.ActionResult
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.domain.telecom.isOver
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.CallState
import dev.smartdialer.model.ConsentRecord
import dev.smartdialer.model.LineId
import dev.smartdialer.model.MessageOrigin
import dev.smartdialer.model.NoticeOccasion
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import java.time.Instant

/** A step failed on a call the assistant has. The user is rung. */
private class Broken(val failure: AssistantFailure) : Exception(failure.name)

/** Failures after which the assistant does not try to speak again. */
private val SPEECH_BROKEN = setOf(
    AssistantFailure.SpeechFailed,
    AssistantFailure.NoticeFailed,
    AssistantFailure.NoticeTimedOut,
    AssistantFailure.CannotSpeak,
)

private sealed interface Permission {
    data class Granted(val grant: RecordingGrant) : Permission

    data class Refused(val reason: ConsentReason) : Permission
}

/** Maximum length of a custom typed screening response. */
private const val MAX_CUSTOM_REPLY_CHARS = 240

private sealed interface QueuedReply {
    data class Preset(val reply: Reply) : QueuedReply
    data class Custom(val text: String) : QueuedReply
}

/** What ended a stretch of listening. */
private sealed interface Heard {
    data class Quiet(val callerSpoke: Boolean) : Heard

    data object TimeUp : Heard

    data class Prompted(val action: QueuedReply) : Heard
}

internal class AssistantSession(
    private val ports: AssistantPorts,
    val call: CallId,
    private val party: Party,
    private val caller: CallerFacts,
    val task: AssistantTask,
    private val appScope: CoroutineScope,
    private val state: MutableStateFlow<AssistantState?>,
) {
    private val limits = ports.limits
    private val script = ports.script

    private val lifetime = SupervisorJob(appScope.coroutineContext[Job])
    private val scope = CoroutineScope(appScope.coroutineContext + lifetime)

    /** Parent of whatever is being spoken, so that it can be stopped without waiting. */
    private val speaking = SupervisorJob(lifetime)
    private val speech = CoroutineScope(appScope.coroutineContext + speaking)

    private var conversation: Job? = null
    private var watcher: Job? = null

    private var mode = when (task) {
        is AssistantTask.Screen -> AssistantMode.Screening
        is AssistantTask.TakeMessage -> AssistantMode.TakingMessage
    }

    var isOver = false
        private set

    /** The phone was asked to answer. */
    var answerSent = false
        private set
    private var answeredAt: Instant? = null
    private var answeredElapsed: Duration = Duration.ZERO

    private var mutedBefore = false
    private var mutedByUs = false
    private var recordingAsked = false
    private var consent: ConsentRecord? = null
    private var refusal: ConsentReason? = null
    private var hearing: Hearing? = null
    private var alerting = false

    /** The call turned out to be an emergency callback and is left to the user. */
    private var parked = false

    /** The outcome to report if the call goes while the assistant is ending it. */
    private var ending: AssistantOutcome? = null
    private var failure: AssistantFailure? = null

    private val replies = ArrayDeque<QueuedReply>()
    private var broke: AssistantFailure? = null
    private val wake = Channel<Unit>(Channel.CONFLATED)

    fun start() {
        val showTranscript = mode == AssistantMode.TakingMessage || ports.screening.value.value.liveTranscript
        state.value = AssistantState(call, task, mode, showTranscript = showTranscript)
        val watching = scope.launch(start = CoroutineStart.LAZY) { ports.telecom.calls.collect { check(it) } }
        val talking = scope.launch(start = CoroutineStart.LAZY) { converse() }
        watcher = watching
        conversation = talking
        talking.invokeOnCompletion { abandoned() }
        watching.start()
        if (!isOver) talking.start()
    }

    // ---- What the user can do -------------------------------------------------------------------

    /** The user takes the call. The assistant stops at once. */
    fun takeOver(): Boolean {
        if (isOver) return false
        val ringing = isRinging()
        finish(AssistantOutcome.TakenOver)
        if (ringing) ports.telecom.send(call, CallAction.Answer)
        return true
    }

    fun hangUp(): Boolean = endForUser(AssistantOutcome.HungUp)

    fun reportSpam(): Boolean {
        // An emergency callback is never marked as spam.
        if (parked || !endForUser(AssistantOutcome.SpamReported)) return false
        appScope.launch {
            try {
                ports.spam.report(call, party)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // The call has ended either way.
            }
        }
        return true
    }

    /** Gives way, before answering, to another task for the same call. */
    fun replaced() = finish(AssistantOutcome.NotStarted(NotStartedReason.Busy))

    fun reply(reply: Reply): Boolean {
        if (isOver || state.value?.repliesAllowed != true) return false
        replies.addLast(QueuedReply.Preset(reply))
        wake.trySend(Unit)
        return true
    }

    fun sayCustom(text: String): Boolean {
        if (isOver || state.value?.repliesAllowed != true) return false
        val clean = text.trim().take(MAX_CUSTOM_REPLY_CHARS)
        if (clean.isEmpty()) return false
        replies.addLast(QueuedReply.Custom(clean))
        wake.trySend(Unit)
        return true
    }

    private fun endForUser(outcome: AssistantOutcome): Boolean {
        if (isOver) return false
        val ringing = isRinging()
        finish(outcome)
        ports.telecom.send(call, if (ringing) CallAction.Reject else CallAction.End)
        return true
    }

    // ---- What the phone does --------------------------------------------------------------------

    private fun find(): PhoneCall? = ports.telecom.calls.value.firstOrNull { it.id == call }

    private fun isRinging() = find()?.state == CallState.Ringing

    /** Ends or changes the conversation if the calls no longer allow it. */
    private fun check(calls: List<PhoneCall>) {
        if (isOver) return
        val ours = calls.firstOrNull { it.id == call }
        if (ours == null || ours.state.isOver) return finish(ending ?: AssistantOutcome.CallerLeft)
        val others = calls.filter { it.id != call && !it.state.isOver }
        if (others.any { ports.emergency.involves(it) }) {
            return stepBack(InterruptReason.Emergency, NotStartedReason.Emergency)
        }
        val elsewhere = ours.parent != null || others.any { it.state != CallState.Ringing }
        if (elsewhere) return stepBack(InterruptReason.OtherCall, NotStartedReason.Busy)
        if (parked) return
        if (ports.emergency.involves(ours)) {
            return if (answerSent) park() else finish(AssistantOutcome.NotStarted(NotStartedReason.Emergency))
        }
        if (!answerSent) {
            // Someone else answered it.
            if (ours.state != CallState.Ringing) finish(AssistantOutcome.TakenOver)
            return
        }
        if (ours.state == CallState.Active) answered()
        if (ours.state == CallState.Holding) finish(AssistantOutcome.Interrupted(InterruptReason.Held))
    }

    private fun stepBack(reason: InterruptReason, beforeAnswer: NotStartedReason) = finish(
        if (answerSent) AssistantOutcome.Interrupted(reason) else AssistantOutcome.NotStarted(beforeAnswer),
    )

    private fun answered() {
        if (answeredAt != null) return
        answeredAt = ports.time.now()
        answeredElapsed = ports.time.elapsed()
    }

    /** Stops at once, gives the user the microphone and rings. The call is never ended from here. */
    private fun park() {
        if (isOver || parked) return
        parked = true
        hearing?.cut()
        speaking.cancelChildren()
        conversation?.cancel()
        stopRecording()
        unmute()
        ports.openings.remove(call)
        show { it.copy(repliesAllowed = false) }
        ring(RingReason.Emergency)
    }

    // ---- The conversation -----------------------------------------------------------------------

    private suspend fun converse() {
        try {
            talk()
        } catch (broken: Broken) {
            recover(broken.failure)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            recover(AssistantFailure.Unexpected)
        }
    }

    /** The conversation stopped without finishing, which only a fault elsewhere can cause. */
    private fun abandoned() {
        if (isOver || parked) return
        if (lifetime.isActive) {
            scope.launch { recover(AssistantFailure.Unexpected) }
        } else {
            finish(AssistantOutcome.Failed(AssistantFailure.Unexpected))
        }
    }

    private suspend fun recover(why: AssistantFailure) {
        try {
            fail(why)
        } catch (cancelled: CancellationException) {
            currentCoroutineContext().ensureActive()
            lastResort(why)
        } catch (_: Exception) {
            lastResort(why)
        }
    }

    /** Even ringing the user failed: the caller is still not left on a silent line. */
    private fun lastResort(why: AssistantFailure) {
        if (isOver || parked) return
        val ours = find()
        if (answeredAt != null && ours != null && !ports.emergency.involves(ours)) {
            try {
                ports.telecom.send(call, CallAction.End)
            } catch (_: Exception) {
                // Nothing else is left to try.
            }
        }
        finish(AssistantOutcome.Failed(why))
    }

    /** Throws if the conversation is over, after looking at the calls as they are now. */
    private suspend fun stillOn() {
        check(ports.telecom.calls.value)
        currentCoroutineContext().ensureActive()
    }

    private suspend fun talk() {
        stillOn()
        if (!voiceReady()) {
            stillOn()
            return finish(AssistantOutcome.NotStarted(NotStartedReason.VoiceUnavailable))
        }
        stillOn()
        if (!answer()) return finish(AssistantOutcome.NotStarted(NotStartedReason.AnswerFailed))
        when (val permission = askToRecord()) {
            is Permission.Refused -> refuse(permission.reason)
            is Permission.Granted -> converseWith(permission.grant)
        }
    }

    /** Checked while the call still rings: without a voice there is nothing to answer it with. */
    private suspend fun voiceReady(): Boolean {
        val chosen = ports.screening.value.value.voice
        val trying = speech.async {
            listOf(chosen, null).distinct().any { voice ->
                try {
                    ports.voice.unsupportedWords(RECORDING_NOTICE, voice).isEmpty()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    false
                }
            }
        }
        return try {
            withTimeoutOrNull(limits.preparing.toMillis()) { trying.await() } == true
        } catch (_: CancellationException) {
            currentCoroutineContext().ensureActive()
            false
        } finally {
            trying.cancel()
        }
    }

    private suspend fun answer(): Boolean {
        phase(AssistantPhase.Answering)
        // First: a process that ends during the call must leave behind whose it was.
        val kept = keepOwnership()
        // The call may have changed during the wait.
        stillOn()
        if (!kept) return false
        mutedBefore = ports.telecom.audio.value.muted
        // Answer may connect immediately. An accepted request alone says nothing about the microphone.
        if (!mute() || !awaitMuted()) return false
        stillOn()
        if (!ports.telecom.audio.value.muted) return false
        answerSent = true
        if (ports.telecom.send(call, CallAction.Answer) != ActionResult.Requested) {
            answerSent = false
            return false
        }
        // At once, so that nothing of the room is heard; checked again once the call is up.
        stillOn()
        mute()
        val up = withTimeoutOrNull(limits.answering.toMillis()) {
            ports.telecom.calls.first { calls -> calls.any { it.id == call && it.state == CallState.Active } }
        }
        stillOn()
        if (up == null) return false
        answered()
        val quiet = mute()
        currentCoroutineContext().ensureActive()
        if (!quiet) throw Broken(AssistantFailure.CannotMute)
        // The opening starts only once the phone itself says that the microphone is off, not once the
        // request was accepted.
        val observed = awaitMuted()
        stillOn()
        if (!observed || !ports.telecom.audio.value.muted) throw Broken(AssistantFailure.CannotMute)
        return true
    }

    private suspend fun awaitMuted(): Boolean =
        withTimeoutOrNull(limits.marking.toMillis()) { ports.telecom.audio.first { it.muted } } != null

    private suspend fun keepOwnership(): Boolean = try {
        withTimeoutOrNull(limits.marking.toMillis()) { ports.ownership.keep(call) } == true
    } catch (_: CancellationException) {
        currentCoroutineContext().ensureActive()
        false
    } catch (_: Exception) {
        false
    }

    private fun mute(): Boolean {
        if (isOver || parked) return false
        // Marked first: asking can run code that ends the conversation at once.
        val alreadyAsked = mutedByUs
        mutedByUs = true
        val done = ports.telecom.setMuted(true) == ActionResult.Requested
        if (isOver || parked) {
            ports.telecom.setMuted(mutedBefore)
        } else if (!done) {
            mutedByUs = alreadyAsked
        }
        return done
    }

    /** Speaking may have turned the microphone back on. */
    private fun keepMuted() {
        if (mutedByUs) mute()
    }

    private fun unmute() {
        if (!mutedByUs) return
        mutedByUs = false
        ports.telecom.setMuted(mutedBefore)
    }

    /** Has the greeting and the notice said, and waits for what the recording rules allow. */
    private suspend fun askToRecord(): Permission {
        phase(AssistantPhase.GivingNotice)
        val screening = ports.screening.value.value
        val occasion: NoticeOccasion
        val opening: Opening
        if (mode == AssistantMode.Screening) {
            occasion = NoticeOccasion.Screening
            opening = screeningOpening(screening, script)
        } else {
            occasion = NoticeOccasion.TakingMessage
            opening = messageOpening(ports.takeMessage.value.value, caller.contact, screening.voice, script)
        }
        ports.openings.put(call, opening)
        // The user's own recording has no words to show; the notice does.
        val greeting = if (opening.recording == null) (opening.words ?: opening.standard) + " " else ""
        line(newLine(Speaker.Assistant, greeting + RECORDING_NOTICE, intoCall()))
        stillOn()
        recordingAsked = true
        // Whatever was already under way starts over, so that this greeting and notice are heard.
        ports.recorder.stop(call)
        stillOn()
        ports.recorder.start(call, occasion)
        // Asking can run code that ends the conversation at once.
        if (isOver || parked) ports.recorder.stop(call)
        val reached = withTimeoutOrNull(limits.notice.toMillis()) {
            ports.recorder.state(call).first {
                it !is RecordingState.Idle &&
                    it !is RecordingState.Waiting &&
                    it !is RecordingState.GivingNotice
            }
        }
        stillOn()
        return when (reached) {
            is RecordingState.Recording -> {
                val record = reached.grant.consent
                val ours = record is ConsentRecord.NoticeGiven && record.occasion == occasion
                if (!ours || !reached.grant.isActive) throw Broken(AssistantFailure.RecordingStopped)
                consent = record
                keepMuted()
                stillOn()
                Permission.Granted(reached.grant)
            }

            is RecordingState.Blocked -> when (val reason = reached.decision.reason) {
                ConsentReason.EmergencyCall -> {
                    park()
                    awaitCancellation()
                }

                ConsentReason.CannotSpeakNotice -> throw Broken(AssistantFailure.CannotSpeak)

                else -> Permission.Refused(reason)
            }

            RecordingState.NoticeFailed -> throw Broken(AssistantFailure.NoticeFailed)

            RecordingState.Stopped -> throw Broken(AssistantFailure.RecordingStopped)

            is RecordingState.Ended -> {
                finish(AssistantOutcome.CallerLeft)
                awaitCancellation()
            }

            RecordingState.Idle, RecordingState.Waiting, is RecordingState.GivingNotice, null ->
                throw Broken(AssistantFailure.NoticeTimedOut)
        }
    }

    /** The rules say not to record. Nothing is captured and nothing but the call is kept. */
    private suspend fun refuse(reason: ConsentReason) {
        refusal = reason
        stopRecording()
        show { it.copy(refusal = reason) }
        phase(AssistantPhase.Speaking)
        if (mode == AssistantMode.TakingMessage) {
            mustSay(script.messageRefusal)
            endCall(AssistantOutcome.Declined(reason))
        } else {
            mustSay(script.screeningRefusal)
            ringThenGiveUp(RingReason.RecordingRefused(reason), AssistantOutcome.Unanswered, canSpeak = true)
        }
    }

    private suspend fun converseWith(grant: RecordingGrant) {
        val screening = mode == AssistantMode.Screening
        val header = HeardHeader(
            call = call,
            party = party,
            origin = if (screening) MessageOrigin.Screened else MessageOrigin.TakenHere,
            receivedAt = answeredAt ?: ports.time.now(),
        )
        val listening = Hearing(
            ports = ports,
            grant = grant,
            header = header,
            scope = scope,
            keeping = !screening || ports.screening.value.value.saveAudio,
            offset = intoCall(),
            show = ::line,
            signal = ::hear,
        )
        hearing = listening
        val begun = listening.begin()
        stillOn()
        if (!grant.isActive) throw Broken(AssistantFailure.RecordingStopped)
        if (!begun) throw Broken(AssistantFailure.StorageFailed)
        show { it.copy(recording = true) }
        phase(AssistantPhase.Speaking)
        mustSay(if (screening) script.screeningInvitation else script.messageInvitation)
        if (screening) {
            show { it.copy(repliesAllowed = true) }
            screen()
        } else {
            takeMessage()
        }
    }

    private suspend fun screen() {
        val hearing = checkNotNull(hearing)
        // Whether the user is taking part. Then nothing moves on just because the caller paused.
        var watched = task == AssistantTask.Screen(automatic = false)
        // How much had been heard when the caller was last asked whether they are there.
        var askedAt: Int? = null
        val start = ports.time.elapsed()
        val latest = start.plus(limits.screening)
        val answerBy = minOf(latest, start.plus(limits.longestAnswer))
        val mark = hearing.activity
        while (true) {
            val until = if (watched) latest else answerBy
            val heard = listen(mark, until, AssistantPhase.Listening) { spoke ->
                when {
                    watched -> limits.watchedSilence
                    spoke -> limits.answerPause
                    else -> limits.firstSilence
                }
            }
            when (heard) {
                is Heard.Prompted -> {
                    if (reactTo(heard.action)) return
                    watched = true
                    askedAt = null
                }

                Heard.TimeUp -> return handOff(RingReason.TimeLimit)

                is Heard.Quiet -> {
                    if (askedAt != null && hearing.activity > askedAt) askedAt = null
                    when {
                        !watched && heard.callerSpoke -> return handOff(RingReason.CallerAnswered)

                        askedAt == null -> {
                            phase(AssistantPhase.Speaking)
                            mustSay(script.stillThere)
                            askedAt = hearing.activity
                        }

                        !watched && caller.likelySpam ->
                            return close(script.unavailableGoodbye, AssistantOutcome.SilentCaller)

                        else -> return handOff(RingReason.CallerSilent)
                    }
                }
            }
        }
    }

    /** Says what a preset reply or custom typed prompt stands for. True when screening is over. */
    private suspend fun reactTo(action: QueuedReply): Boolean = when (action) {
        is QueuedReply.Preset -> react(action.reply)

        is QueuedReply.Custom -> {
            phase(AssistantPhase.Speaking)
            mustSay(action.text, speaker = Speaker.Me)
            false
        }
    }

    /** Says what a reply button stands for. True when the screening is over with it. */
    private suspend fun react(reply: Reply): Boolean {
        when (reply) {
            Reply.CallYouBack -> {
                noMoreReplies()
                stopAlert()
                phase(AssistantPhase.Speaking)
                mustSay(script.of(reply))
                close(null, AssistantOutcome.EndedByReply)
                return true
            }

            Reply.LeaveMessage -> {
                noMoreReplies()
                stopAlert()
                phase(AssistantPhase.Speaking)
                mustSay(script.of(reply))
                switchToMessage()
                return true
            }

            Reply.WhoIsThis, Reply.IsItUrgent, Reply.TellMeMore, Reply.OneMoment -> {
                phase(AssistantPhase.Speaking)
                mustSay(script.of(reply))
                return false
            }
        }
    }

    /** Rings the user while still listening. If nobody comes, takes a message or says goodbye. */
    private suspend fun handOff(reason: RingReason) {
        val hearing = checkNotNull(hearing)
        phase(AssistantPhase.Speaking)
        mustSay(script.pleaseHold)
        if (ring(reason)) {
            val until = ports.time.elapsed().plus(limits.ringUser)
            val mark = hearing.activity
            while (true) {
                val heard = listen(mark, until, AssistantPhase.RingingUser(reason)) { null }
                if (heard !is Heard.Prompted) break
                if (reactTo(heard.action)) return
            }
        }
        stillOn()
        stopAlert()
        if (ports.takeMessage.value.value.onMissed) {
            noMoreReplies()
            phase(AssistantPhase.Speaking)
            mustSay(script.leaveMessageNow)
            switchToMessage()
        } else {
            close(script.unavailableGoodbye, AssistantOutcome.Unanswered)
        }
    }

    private suspend fun switchToMessage() {
        mode = AssistantMode.TakingMessage
        show { it.copy(mode = AssistantMode.TakingMessage) }
        checkNotNull(hearing).keepAudio()
        stillOn()
        takeMessage()
    }

    private suspend fun takeMessage() {
        val hearing = checkNotNull(hearing)
        val until = ports.time.elapsed().plus(limits.message)
        val mark = hearing.activity
        var asked = false
        fun outcome() = if (hearing.activity > 0) AssistantOutcome.MessageTaken else AssistantOutcome.NothingSaid
        while (true) {
            val heard = listen(mark, until, AssistantPhase.Listening) { spoke ->
                if (spoke) limits.messageSilence else limits.firstSilence
            }
            when (heard) {
                Heard.TimeUp -> return close(script.timeUpGoodbye, outcome())

                is Heard.Quiet -> if (!heard.callerSpoke && !asked) {
                    phase(AssistantPhase.Speaking)
                    mustSay(script.stillThere)
                    asked = true
                } else {
                    return close(script.messageGoodbye, outcome())
                }

                is Heard.Prompted -> Unit
            }
        }
    }

    /**
     * Listens until [until], a reply button, or a silence as long as [silence] allows for a caller
     * who has or has not spoken since [mark]. Null allows any silence.
     */
    private suspend fun listen(
        mark: Int,
        until: Duration,
        shownAs: AssistantPhase,
        silence: (callerSpoke: Boolean) -> Duration?,
    ): Heard {
        val hearing = checkNotNull(hearing)
        phase(shownAs)
        val from = ports.time.elapsed()
        while (true) {
            stillOn()
            if (!hearing.permission.isActive) throw Broken(AssistantFailure.RecordingStopped)
            broke?.let { throw Broken(it) }
            replies.removeFirstOrNull()?.let { return Heard.Prompted(it) }
            val now = ports.time.elapsed()
            val spoke = hearing.activity > mark
            val silentAt = silence(spoke)?.let { maxOf(from, hearing.lastActivity).plus(it) }
            val stalledAt = hearing.lastSound.plus(limits.captureStall)
            if (now >= until) return Heard.TimeUp
            if (now >= stalledAt) throw Broken(AssistantFailure.CaptureFailed)
            if (silentAt != null && now >= silentAt) return Heard.Quiet(spoke)
            val next = listOfNotNull(until, stalledAt, silentAt).min()
            withTimeoutOrNull(next.minus(now).toMillis().coerceAtLeast(1)) { wake.receive() }
        }
    }

    private fun hear(signal: Signal) {
        if (isOver) return
        if (signal is Signal.Broke) {
            if (signal.failure == AssistantFailure.TranscriptFailed) {
                show { it.copy(transcriptFailed = true) }
                // A message is still worth saving without its words; screening is not worth much.
                if (mode == AssistantMode.TakingMessage) return
            }
            if (broke == null) broke = signal.failure
        }
        wake.trySend(Unit)
    }

    // ---- Speaking -------------------------------------------------------------------------------

    /** Says [text] to the caller. True only when all of it played. */
    private suspend fun say(text: String, speaker: Speaker = Speaker.Assistant): Boolean {
        currentCoroutineContext().ensureActive()
        val at = intoCall()
        val audio = ports.voice.callAudio(text, ports.screening.value.value.voice)
        val result = speech.playWithin(limits.speech, ports.injector, call, audio)
        stillOn()
        keepMuted()
        currentCoroutineContext().ensureActive()
        if (result != InjectResult.Played) return false
        val said = newLine(speaker, text, at)
        line(said)
        val hearing = hearing
        if (hearing != null && hearing.permission.isActive) {
            hearing.save(TranscriptLine(said.id, said.at, said.speaker, said.text))
            stillOn()
        }
        return true
    }

    private suspend fun mustSay(text: String, speaker: Speaker = Speaker.Assistant) {
        if (!say(text, speaker)) throw Broken(AssistantFailure.SpeechFailed)
    }

    // ---- Ending ---------------------------------------------------------------------------------

    /** The assistant's own ending: saves the last words, says goodbye and ends the call. */
    private suspend fun close(goodbye: String?, outcome: AssistantOutcome) {
        ending = outcome
        noMoreReplies()
        stopAlert()
        phase(AssistantPhase.Ending)
        hearing?.drain()
        stillOn()
        stopRecording()
        // A goodbye that cannot be said changes nothing: the call ends now.
        if (goodbye != null) say(goodbye)
        endCall(outcome)
    }

    private suspend fun endCall(outcome: AssistantOutcome) {
        ending = outcome
        phase(AssistantPhase.Ending)
        stillOn()
        if (ports.telecom.send(call, CallAction.End) == ActionResult.Requested) {
            withTimeoutOrNull(limits.answering.toMillis()) {
                ports.telecom.calls.first { calls -> calls.none { it.id == call && !it.state.isOver } }
            }
        }
        // Finishes here if the call is gone.
        stillOn()
        ending = null
        ring(RingReason.CouldNotEnd)
        awaitCancellation()
    }

    /** Stops the assistant's work and rings the user; ends the call if nobody comes. */
    private suspend fun fail(why: AssistantFailure) {
        stillOn()
        failure = why
        noMoreReplies()
        hearing?.cut()
        stopRecording()
        // A call that was never answered is simply left ringing.
        if (answeredAt == null) return finish(AssistantOutcome.Failed(why))
        var speaks = why !in SPEECH_BROKEN
        if (speaks) {
            phase(AssistantPhase.Speaking)
            speaks = say(script.pleaseHold)
        }
        ringThenGiveUp(RingReason.Failed(why), AssistantOutcome.Failed(why), speaks)
    }

    private suspend fun ringThenGiveUp(reason: RingReason, outcome: AssistantOutcome, canSpeak: Boolean) {
        if (ring(reason)) delay(limits.ringUser.toMillis())
        stillOn()
        stopAlert()
        if (canSpeak) {
            phase(AssistantPhase.Ending)
            ending = outcome
            say(script.unavailableGoodbye)
        }
        endCall(outcome)
    }

    /** False when the user could not be alerted. */
    private fun ring(reason: RingReason): Boolean {
        if (isOver || (parked && reason != RingReason.Emergency)) return false
        phase(AssistantPhase.RingingUser(reason))
        alerting = true
        return try {
            ports.alert.ring(call, reason)
            // Ringing can run code that ends the conversation at once.
            if (isOver) ports.alert.stop(call)
            !isOver
        } catch (_: Exception) {
            false
        }
    }

    private fun stopAlert() {
        if (!alerting) return
        alerting = false
        try {
            ports.alert.stop(call)
        } catch (_: Exception) {
            // Nothing depends on it.
        }
    }

    /** Cancels the notice or withdraws the permission to record. */
    private fun stopRecording() {
        show { it.copy(recording = false) }
        if (!recordingAsked) return
        recordingAsked = false
        ports.recorder.stop(call)
    }

    private fun noMoreReplies() {
        replies.clear()
        show { it.copy(repliesAllowed = false) }
    }

    /** The one way out. Safe to call at any time and more than once; it never waits. */
    private fun finish(outcome: AssistantOutcome) {
        if (isOver) return
        isOver = true
        hearing?.cut()
        speaking.cancel()
        conversation?.cancel()
        watcher?.cancel()
        stopRecording()
        unmute()
        stopAlert()
        ports.openings.remove(call)
        val unanswered = outcome is AssistantOutcome.NotStarted || outcome is AssistantOutcome.Failed
        if (unanswered && answeredAt == null && task == AssistantTask.TakeMessage(MessageTrigger.Declined)) {
            // The user declined; with no message to take, the call is declined as asked.
            if (isRinging()) ports.telecom.send(call, CallAction.Reject)
        }
        val report = report(outcome)
        appScope.launch { settle(outcome, report) }
        state.update {
            it?.copy(phase = AssistantPhase.Over(outcome), recording = false, repliesAllowed = false)
        }
    }

    /** The history entry, or null for a call the assistant never answered. */
    private fun report(outcome: AssistantOutcome): AssistantReport? {
        val since = answeredAt ?: return null
        val kind = when {
            outcome == AssistantOutcome.TakenOver -> CallKind.Incoming
            mode == AssistantMode.TakingMessage && refusal != null -> CallKind.Rejected
            task is AssistantTask.Screen -> CallKind.Screened
            task == AssistantTask.TakeMessage(MessageTrigger.Declined) -> CallKind.Rejected
            else -> CallKind.Missed
        }
        return AssistantReport(
            call = call,
            party = party,
            kind = kind,
            answeredAt = since,
            duration = ports.time.elapsed().minus(answeredElapsed),
            mode = mode,
            outcome = outcome,
            consent = consent,
            messageKept = false,
            failure = failure,
        )
    }

    private suspend fun settle(outcome: AssistantOutcome, report: AssistantReport?) {
        try {
            val kept = hearing?.settle(
                complete = failure == null,
                answeredByUser = outcome == AssistantOutcome.TakenOver,
            ) == true
            if (report != null) ports.history.record(report.copy(messageKept = kept))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // The call log still has the call.
        } finally {
            lifetime.cancel()
        }
    }

    // ---- What is shown --------------------------------------------------------------------------

    private fun show(change: (AssistantState) -> AssistantState) {
        if (!isOver) state.update { it?.let(change) }
    }

    private fun phase(phase: AssistantPhase) {
        // A call left to the user stays shown as that.
        if (parked && phase != AssistantPhase.RingingUser(RingReason.Emergency)) return
        show { it.copy(phase = phase) }
    }

    private fun newLine(speaker: Speaker, text: String, at: Duration) =
        AssistantLine(LineId(ports.ids.newId()), speaker, text, at)

    /** Adds a line, or replaces the one with the same id. */
    private fun line(line: AssistantLine) = show { shown ->
        val old = shown.lines.indexOfFirst { it.id == line.id }
        val lines = if (old < 0) shown.lines + line else shown.lines.toMutableList().also { it[old] = line }
        shown.copy(lines = lines.sortedBy { it.at })
    }

    /** How far into the call it is now. */
    private fun intoCall(): Duration {
        val connected = find()?.connectedAt
        val length = if (connected != null) {
            Duration.between(connected, ports.time.now())
        } else if (answeredAt != null) {
            ports.time.elapsed().minus(answeredElapsed)
        } else {
            Duration.ZERO
        }
        return length.coerceAtLeast(Duration.ZERO)
    }
}
