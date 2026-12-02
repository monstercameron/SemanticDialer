// Writes down, on the phone, the voicemail that came without words: one at a time, newest first,
// never during a call, with the speech model that writes down recordings. Only sound already on the
// phone is used, so no voicemail app is asked to fetch anything. What is heard is saved encrypted
// and removed with its voicemail (DECISIONS.md).

package dev.smartdialer.voicemail

import android.util.Log
import dev.smartdialer.aftercall.MAX_ATTEMPTS
import dev.smartdialer.domain.speech.AudioSide
import dev.smartdialer.domain.speech.AudioSource
import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.domain.speech.SpeechToText
import dev.smartdialer.domain.voicemail.SavedVoicemailText
import dev.smartdialer.domain.voicemail.VoicemailInbox
import dev.smartdialer.domain.voicemail.VoicemailRepository
import dev.smartdialer.domain.voicemail.VoicemailState
import dev.smartdialer.domain.voicemail.VoicemailTextProblem
import dev.smartdialer.domain.voicemail.VoicemailTextStore
import dev.smartdialer.domain.voicemail.VoicemailTranscription
import dev.smartdialer.domain.voicemail.VoicemailTranscripts
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.ModelKind
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.VoiceMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val TAG = "SmartDialerVoicemail"

/** Also the size of the recent inbox watched for changes and held between scans. */
private const val DISCOVERY_PAGE_SIZE = 100

private const val AFTER_INTERRUPTION_MILLIS = 2_000L

private class CallBegan : CancellationException()

private class VoicemailDeleted : CancellationException()

@OptIn(ExperimentalCoroutinesApi::class)
internal class VoicemailTranscriber(
    /** The phone's voicemail with its source's words only. */
    private val voicemail: VoicemailRepository,
    /** Null when the app's saved data cannot be used. */
    private val store: suspend () -> VoicemailTextStore?,
    private val speech: () -> SpeechToText,
    /** Whether the user has writing down switched on. Otherwise it is done when asked for. */
    private val automatic: Flow<Boolean>,
    /** The kinds of model imported, now and after each change. */
    private val models: Flow<Set<ModelKind>>,
    private val callActive: StateFlow<Boolean>,
    /** Lives as long as the process, off the main thread. */
    private val scope: CoroutineScope,
) : VoicemailTranscripts {
    private data class Known(
        val inbox: VoicemailInbox? = null,
        val scanRevision: Long = 0,
        val olderPage: List<VoiceMessage> = emptyList(),
        /** Null until read. */
        val saved: Map<MessageId, SavedVoicemailText>? = null,
        val automatic: Boolean = false,
        /** Explicit requests can also name older messages outside the recent list. */
        val asked: Map<MessageId, VoiceMessage> = emptyMap(),
        /** Those whose outcome could not be saved. They are left alone until asked for. */
        val unsaved: Set<MessageId> = emptySet(),
        /** The one being written down, and how far it is. */
        val working: Pair<MessageId, Float>? = null,
    )

    private val known = MutableStateFlow(Known())
    private val signals = Channel<Unit>(Channel.CONFLATED)
    private var running: Job? = null

    override val states: StateFlow<Map<MessageId, VoicemailTranscription>> =
        known.map(::statesOf).stateIn(scope, SharingStarted.Eagerly, emptyMap())

    override fun stateFor(id: MessageId): Flow<VoicemailTranscription?> {
        val texts = flow<Map<MessageId, SavedVoicemailText>> {
            val saved = store()
            if (saved == null) emit(emptyMap()) else emitAll(saved.textsFor(setOf(id)))
        }.catch { emit(emptyMap()) }
        return combine(voicemail.message(id), texts, known) { message, saved, now ->
            message?.takeIf { it.transcript.isNullOrBlank() }?.let { stateOf(now.copy(saved = saved), it) }
        }.distinctUntilChanged()
    }

    /** Does the work as it comes, from now on. Calling it again changes nothing. */
    @Synchronized
    @Suppress("TooGenericExceptionCaught")
    fun start() {
        if (running?.isActive == true) return
        running = scope.launch {
            try {
                run()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failed: Exception) {
                // The voicemail is still listed and played. The next start tries again.
                Log.w(TAG, "Voicemail is not being written down: ${failed.javaClass.simpleName}")
            }
        }
    }

    override fun writeDown(id: MessageId) {
        start()
        scope.launch {
            val saved = store() ?: return@launch
            quietly {
                val message = voicemail.message(id).first() ?: return@quietly
                val entry = saved.textsFor(setOf(id)).first()[id]?.takeIf { it.receivedAt == message.receivedAt }
                if (entry != null && entry.text == null) saved.save(entry.copy(attempts = 0, problem = null))
                known.update { it.copy(asked = it.asked + (id to message), unsaved = it.unsaved - id) }
            }
        }
    }

    private suspend fun run(): Unit = coroutineScope {
        val saved = store() ?: return@coroutineScope
        launch {
            known.map { Triple(it.inbox, it.asked, it.olderPage) }.distinctUntilChanged()
                .map { (inbox, asked, older) -> (inbox?.messages.orEmpty() + asked.values + older).textIds() }
                .distinctUntilChanged()
                .flatMapLatest(saved::textsFor)
                .collect { texts -> known.update { it.copy(saved = texts) } }
        }
        launch {
            automatic.distinctUntilChanged().catch { emit(false) }.collect { on ->
                known.update { it.copy(automatic = on, scanRevision = it.scanRevision + 1) }
            }
        }
        launch {
            models.distinctUntilChanged().catch { }.collect { imported ->
                modelsAre(saved, imported)
                known.update { it.copy(scanRevision = it.scanRevision + 1) }
            }
        }
        launch {
            voicemail.inbox(limit = DISCOVERY_PAGE_SIZE).catch { }.collect { inbox ->
                // Before anything new is saved for what this list holds.
                forgetGone(saved, inbox)
                known.update { it.copy(inbox = inbox, scanRevision = it.scanRevision + 1) }
            }
        }
        launch {
            known.map { listOf(it.scanRevision, it.saved, it.asked, it.unsaved) }
                .distinctUntilChanged()
                .collect { signals.trySend(Unit) }
        }
        var scanned = -1L
        for (signal in signals) {
            while (true) {
                callActive.first { !it }
                val now = known.value
                if (now.saved == null) break
                val candidates = now.candidates().toList()
                // Read afresh, so that nothing just finished is done again.
                val texts = saved.textsFor(candidates.textIds()).first()
                val fresh = now.copy(saved = texts)
                val message = candidates.firstOrNull { eligible(fresh, it, fresh.entry(it)) }
                if (message != null) {
                    if (!callActive.value && now.scanRevision == known.value.scanRevision) {
                        process(saved, message, fresh.entry(message))
                    }
                } else {
                    val inbox = now.inbox
                    if (now.automatic && inbox != null && !inbox.whole &&
                        inbox.state !is VoicemailState.Blocked && scanned != now.scanRevision
                    ) {
                        scanned = now.scanRevision
                        discoverOlder(saved, scanned, inbox.messages.mapTo(HashSet()) { it.id })
                    }
                    break
                }
            }
        }
    }

    private fun Known.candidates(): Sequence<VoiceMessage> {
        val inbox = inbox ?: return emptySequence()
        if (inbox.state is VoicemailState.Blocked) return emptySequence()
        val olderRequests = if (inbox.whole) emptySequence() else asked.values.asSequence()
        return (inbox.messages.asSequence() + olderRequests).distinctBy { it.id }
    }

    private fun List<VoiceMessage>.textIds(): Set<MessageId> =
        filter { it.transcript.isNullOrBlank() }.mapTo(HashSet()) { it.id }

    private fun eligible(now: Known, message: VoiceMessage, entry: SavedVoicemailText?): Boolean =
        message.transcript.isNullOrBlank() &&
            message.audio != null &&
            message.id !in now.unsaved &&
            (now.automatic || message.id in now.asked) &&
            (entry == null || (entry.text == null && entry.problem == null))

    /** Take one provider page at a time. Saved outcomes make a new scan safe after a restart. */
    private suspend fun discoverOlder(saved: VoicemailTextStore, revision: Long, recent: Set<MessageId>) {
        fun current() = known.value.scanRevision == revision
        var failedToSave = false
        try {
            voicemail.transcriptionPages(DISCOVERY_PAGE_SIZE)
                .takeWhile { current() && !failedToSave }
                .collect { page ->
                    callActive.first { !it }
                    if (!current()) return@collect
                    val older = page.filterNot { it.id in recent }
                    if (older.isEmpty()) return@collect
                    known.update { it.copy(olderPage = older) }
                    val texts = saved.textsFor(older.textIds()).first()
                    for (message in older) {
                        var text = texts[message.id]?.takeIf { it.receivedAt == message.receivedAt }
                        while (eligible(known.value, message, text)) {
                            callActive.first { !it }
                            if (!current()) return@collect
                            if (!process(saved, message, text)) {
                                failedToSave = true
                                return@collect
                            }
                            text = saved.textsFor(setOf(message.id)).first()[message.id]
                                ?.takeIf { it.receivedAt == message.receivedAt }
                        }
                    }
                }
        } finally {
            known.update { now ->
                now.copy(
                    olderPage = emptyList(),
                    unsaved = now.unsaved.filterTo(HashSet()) { it in recent || it in now.asked },
                )
            }
        }
    }

    private fun Known.entry(message: VoiceMessage): SavedVoicemailText? =
        saved?.get(message.id)?.takeIf { it.receivedAt == message.receivedAt }

    private fun statesOf(now: Known): Map<MessageId, VoicemailTranscription> {
        if (now.saved == null) return emptyMap()
        return (now.candidates() + now.olderPage.asSequence())
            .filter { it.transcript.isNullOrBlank() }
            .associate { it.id to stateOf(now, it) }
    }

    private fun stateOf(now: Known, message: VoiceMessage): VoicemailTranscription {
        val entry = now.entry(message)
        val text = entry?.text
        val working = now.working?.takeIf { it.first == message.id }
        return when {
            text != null ->
                if (text.isBlank()) VoicemailTranscription.NoSpeech else VoicemailTranscription.Written

            working != null -> VoicemailTranscription.Working(working.second)

            message.audio == null -> VoicemailTranscription.NoSound

            message.id in now.unsaved -> VoicemailTranscription.Failed(VoicemailTextProblem.Failed)

            entry?.problem != null -> VoicemailTranscription.Failed(entry.problem!!)

            now.automatic || message.id in now.asked -> VoicemailTranscription.Queued

            else -> VoicemailTranscription.Offered
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun process(
        saved: VoicemailTextStore,
        message: VoiceMessage,
        before: SavedVoicemailText?,
    ): Boolean {
        val audio = message.audio ?: return false
        return try {
            if (voicemail.confirmedMissing(message.id, message.receivedAt)) {
                known.update { it.copy(asked = it.asked - message.id, unsaved = it.unsaved + message.id) }
                true
            } else {
                work(saved, audio, before ?: SavedVoicemailText(message.id, message.receivedAt))
                true
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Its outcome could not be saved. Trying again at once would only repeat that.
            known.update { it.copy(unsaved = it.unsaved + message.id) }
            false
        } finally {
            known.update { it.copy(working = null) }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun work(saved: VoicemailTextStore, audio: FileRef, entry: SavedVoicemailText) {
        // A run that stops the process must not be repeated for ever.
        if (entry.attempts >= MAX_ATTEMPTS) {
            saved.save(entry.copy(attempts = 0, problem = VoicemailTextProblem.Failed))
            return
        }
        saved.save(entry.copy(attempts = entry.attempts + 1))
        known.update { it.copy(working = entry.id to 0f) }
        val heard = try {
            whileAvailable(entry) { hear(entry.id, audio) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failed: EngineException) {
            if (failed.problem == EngineProblem.Interrupted) {
                // A call or live work needed the memory. It is not the message's fault.
                if (!voicemail.confirmedMissing(entry.id, entry.receivedAt)) saved.save(entry)
                // It waits again, and is shown as waiting.
                known.update { it.copy(working = null) }
                delay(AFTER_INTERRUPTION_MILLIS)
            } else {
                saved.save(entry.copy(attempts = 0, problem = problemOf(failed.problem)))
            }
            return
        } catch (_: Exception) {
            saved.save(entry.copy(attempts = 0, problem = VoicemailTextProblem.Failed))
            return
        }
        if (heard == null) {
            saved.delete(entry.id)
            return
        }
        saved.save(entry.copy(text = heard, attempts = 0, problem = null))
        // Deleted while it was being saved: its words go too.
        if (voicemail.confirmedMissing(entry.id, entry.receivedAt)) saved.delete(entry.id)
    }

    /** Stops listening when a call begins or this provider row is deleted. */
    private suspend fun <T : Any> whileAvailable(entry: SavedVoicemailText, work: suspend () -> T): T? =
        coroutineScope {
            val running = async {
                if (callActive.value) throw EngineException(EngineProblem.Interrupted)
                work()
            }
            val calls = launch {
                callActive.first { it }
                running.cancel(CallBegan())
            }
            val provider = launch {
                known.map { it.scanRevision }.distinctUntilChanged().first {
                    known.value.inbox?.lacks(entry.id) == true ||
                        voicemail.confirmedMissing(entry.id, entry.receivedAt)
                }
                running.cancel(VoicemailDeleted())
            }
            try {
                running.await()
            } catch (cancelled: CancellationException) {
                ensureActive()
                when (cancelled) {
                    is CallBegan -> throw EngineException(EngineProblem.Interrupted)
                    is VoicemailDeleted -> null
                    else -> throw cancelled
                }
            } finally {
                calls.cancel()
                provider.cancel()
            }
        }

    private suspend fun hear(id: MessageId, audio: FileRef): String {
        // The caller is the only one on a voicemail.
        val source = AudioSource(listOf(AudioSide(audio, Speaker.Them)))
        val lines = speech().transcribe(source) { progress ->
            val fraction = progress.fraction.coerceIn(0f, 1f)
            known.update { if (it.working?.first == id) it.copy(working = id to fraction) else it }
        }
        return lines.sortedBy { it.at }.map { it.text.trim() }.filter { it.isNotEmpty() }.joinToString(" ")
    }

    private fun problemOf(problem: EngineProblem): VoicemailTextProblem = when (problem) {
        is EngineProblem.ModelMissing -> VoicemailTextProblem.NoModel

        is EngineProblem.LoadFailed -> VoicemailTextProblem.NotEnoughMemory

        EngineProblem.UnreadableAudio -> VoicemailTextProblem.UnreadableAudio

        EngineProblem.Interrupted, is EngineProblem.UnsupportedWords, EngineProblem.Failed ->
            VoicemailTextProblem.Failed
    }

    /** Whether this list shows that voicemail [id] is not on the phone. One it cannot read shows nothing. */
    private fun VoicemailInbox.lacks(id: MessageId): Boolean =
        state !is VoicemailState.Blocked && whole && messages.none { it.id == id }

    /** Removes the words of voicemail that was deleted, here or by the app that provides it. */
    private suspend fun forgetGone(saved: VoicemailTextStore, inbox: VoicemailInbox) {
        if (inbox.state is VoicemailState.Blocked) return
        quietly {
            val there = inbox.messages.associate { it.id to it.receivedAt }
            saved.textPages().collect { page ->
                for (entry in page) {
                    if (there[entry.id] == entry.receivedAt) continue
                    // A missing ID in a partial list needs a successful read of that specific row.
                    if (inbox.whole || voicemail.confirmedMissing(entry.id, entry.receivedAt)) {
                        saved.updateIfCurrent(entry, replacement = null)
                    }
                }
            }
        }
    }

    /** What waited for a model may go on once it is there, and so may what waited for memory. */
    private suspend fun modelsAre(saved: VoicemailTextStore, imported: Set<ModelKind>) = quietly {
        if (ModelKind.Transcription !in imported) return@quietly
        saved.textPages().collect { page ->
            for (entry in page) {
                if (entry.problem == VoicemailTextProblem.NoModel ||
                    entry.problem == VoicemailTextProblem.NotEnoughMemory
                ) {
                    saved.updateIfCurrent(entry, entry.copy(attempts = 0, problem = null))
                }
            }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun quietly(action: suspend () -> Unit) {
        try {
            action()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failed: Exception) {
            Log.w(TAG, "Voicemail words could not be kept up: ${failed.javaClass.simpleName}")
        }
    }
}
