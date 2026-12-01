// Live call translation (F085): what is waiting to be translated on each call, and what became of
// it. It translates only what captions have heard, so the rules that allow captions decide what it
// gets. It keeps everything in memory and saves nothing.

package dev.smartdialer.domain.translation

import dev.smartdialer.domain.assistant.LONGEST_TYPED_LINE
import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.model.CallId
import dev.smartdialer.model.LineId
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import kotlin.coroutines.CoroutineContext

/** How much waits, how long a text may be and when translating gives up. */
data class TranslationLimits(
    /** Heard lines that may wait. When one more arrives, the oldest is skipped. */
    val waitingLines: Int = 3,
    /** The longest heard line that is translated. */
    val sourceChars: Int = 800,
    /** The longest one text may take. */
    val perText: Duration = Duration.ofSeconds(30),
    /** After this many failures in a row, translating stops. */
    val failuresInARow: Int = 3,
) {
    init {
        require(waitingLines > 0 && sourceChars > 0 && failuresInARow > 0) { "Translation limits must be positive." }
    }
}

/** What captions are doing on a call. Translation follows them. */
enum class CaptionGate {
    /** Captions are off, or the call is gone. Nothing translated is kept. */
    Off,

    /** Captions are on and nothing may be heard now. No model is held. */
    NotHearing,

    /** The rules allow hearing the other person, and captions do. */
    Hearing,
}

/** What became of a text that was to be translated. */
sealed interface Translation {
    data object Pending : Translation

    data class Done(val text: String) : Translation

    /** It was passed over, because translating fell behind. */
    data object Skipped : Translation

    data object Failed : Translation
}

enum class TranslationStatus {
    /** Chosen, and waiting for captions to hear the call. */
    Waiting,

    /** The model is being loaded. */
    Loading,

    Ready,

    /** The language model has not been imported. */
    NoModel,

    /** The model could not be loaded. Choosing the language again tries again. */
    LoadFailed,

    /** Translating failed too often in a row. Choosing the language again tries again. */
    Stopped,
}

/** A reply the user typed, in their language, and its translation into the other person's. */
data class ReplyTranslation(val source: String, val result: Translation)

/** The translation of one call. */
data class CallTranslation(
    val pair: LanguagePair,
    val status: TranslationStatus,
    /** The heard lines by id. A line without an entry was heard before translation was turned on. */
    val lines: Map<LineId, Translation> = emptyMap(),
    /** The latest typed reply, or null before the first. */
    val reply: ReplyTranslation? = null,
    /**
     * False where captions cannot write the other person's language down, for lack of its model, so
     * nothing heard is translated. While true, captions write them down in that language.
     */
    val translatesHeard: Boolean = true,
)

/**
 * The translations of live calls. [update] says what captions do and have heard, [choose] and
 * [reply] what the user wants. One text is translated at a time, a typed reply before heard lines.
 * Work runs on [work], never on the caller's thread, and stops when captions or the call end.
 * Every function may be called from any thread.
 */
class CallTranslations(
    private val translator: Translator,
    private val scope: CoroutineScope,
    private val work: CoroutineContext,
    private val limits: TranslationLimits = TranslationLimits(),
    /** The languages captions can write down now. Asked each time a language is chosen. */
    private val captioned: () -> Set<Language> = { captionedLanguages(emptySet()) },
) {
    private class Heard(
        val gate: CaptionGate,
        private val lines: List<TranscriptLine>,
        private val languages: Map<LineId, Language>,
    ) {
        /** The lines written down in [language]. Others cannot be translated from it. */
        fun linesIn(language: Language) = lines.filter { (languages[it.id] ?: Language.English) == language }
    }

    /** A text to translate: a heard line, or the typed reply when [line] is null. */
    private class Item(val line: LineId?, val text: String)

    private class Session(var view: CallTranslation) {
        val waiting = ArrayDeque<Item>()
        var reply: Item? = null

        /** The heard lines taken note of, with their words. */
        val seen = HashMap<LineId, String>()
        val wake = Channel<Unit>(Channel.CONFLATED)
        var job: Job? = null
        var failures = 0

        val stopped: Boolean
            get() = view.status == TranslationStatus.NoModel ||
                view.status == TranslationStatus.LoadFailed ||
                view.status == TranslationStatus.Stopped
    }

    private val lock = Any()
    private val heard = HashMap<CallId, Heard>()
    private val sessions = HashMap<CallId, Session>()
    private val turn = Mutex()
    private val shown = MutableStateFlow<Map<CallId, CallTranslation>>(emptyMap())

    /** The calls with translation turned on. */
    val translations: StateFlow<Map<CallId, CallTranslation>> = shown.asStateFlow()

    /** The choices there are: whatever the other person speaks, into any other language. */
    val choices: List<LanguagePair> = translator.languages.sorted().flatMap { theirs ->
        translator.languages.sorted().filter { it != theirs }.map { LanguagePair(theirs, it) }
    }

    /**
     * What captions do on [call], and every line they show. [languages] says what each line was
     * written down in, where that is not English.
     */
    fun update(
        call: CallId,
        gate: CaptionGate,
        lines: List<TranscriptLine> = emptyList(),
        unfinished: Set<LineId> = emptySet(),
        languages: Map<LineId, Language> = emptyMap(),
    ) = synchronized(lock) {
        if (gate == CaptionGate.Off) {
            heard.remove(call)
            end(call)
            return@synchronized
        }
        val theirs = lines.filter {
            it.speaker == Speaker.Them && !it.isGap && it.id !in unfinished && it.shownText.isNotBlank()
        }
        heard[call] = Heard(gate, theirs, languages)
        sessions[call]?.let { follow(call, it) }
    }

    /**
     * Turns translation of [call] to [pair], or off. It is refused while captions are off. Of what
     * was heard before, only the latest line is translated.
     */
    fun choose(call: CallId, pair: LanguagePair?) = synchronized(lock) {
        if (pair == null) {
            end(call)
            return@synchronized
        }
        val now = heard[call] ?: return@synchronized
        if (pair !in choices) return@synchronized
        val readable = pair.theirs in captioned()
        val before = sessions[call]
        // The same choice again changes something only after a failure, or once a model came or went.
        val same = before != null && before.view.pair == pair && before.view.translatesHeard == readable
        if (same && !before.stopped) return@synchronized
        before?.job?.cancel()
        val session = Session(CallTranslation(pair, TranslationStatus.Waiting, translatesHeard = readable))
        now.linesIn(pair.theirs).dropLast(1).forEach { session.seen[it.id] = it.shownText }
        sessions[call] = session
        follow(call, session)
    }

    /**
     * Translates [text], typed in the user's language, into the other person's. It takes the place
     * of an earlier reply. False when it cannot be taken: translation is off or not hearing the
     * call, or the text is blank or too long.
     */
    fun reply(call: CallId, text: String): Boolean = synchronized(lock) {
        val session = sessions[call] ?: return@synchronized false
        val wanted = text.trim()
        val able = heard[call]?.gate == CaptionGate.Hearing && !session.stopped
        if (!able || wanted.isEmpty() || wanted.length > LONGEST_TYPED_LINE) return@synchronized false
        session.reply = Item(null, wanted)
        session.view = session.view.copy(reply = ReplyTranslation(wanted, Translation.Pending))
        publish()
        session.wake.trySend(Unit)
        true
    }

    private fun end(call: CallId) {
        val session = sessions.remove(call) ?: return
        session.job?.cancel()
        publish()
    }

    /** Takes in what was heard, and runs or rests the work as captions allow. */
    private fun follow(call: CallId, session: Session) {
        val now = heard.getValue(call)
        take(session, now.linesIn(session.view.pair.theirs))
        if (!session.stopped) {
            if (now.gate != CaptionGate.Hearing) {
                session.job?.cancel()
                session.job = null
                session.view = session.view.copy(status = TranslationStatus.Waiting)
            } else if (session.job == null) {
                session.view = session.view.copy(status = TranslationStatus.Loading)
                session.job = scope.launch(work) { run(call, session) }
            }
            session.wake.trySend(Unit)
        }
        publish()
    }

    private fun take(session: Session, lines: List<TranscriptLine>) {
        val present = lines.mapTo(HashSet()) { it.id }
        session.waiting.removeAll { it.line !in present }
        session.seen.keys.retainAll(present)
        var shownLines = session.view.lines.filterKeys { it in present }
        for (line in lines) {
            if (!session.view.translatesHeard || session.seen[line.id] == line.shownText) continue
            session.seen[line.id] = line.shownText
            session.waiting.removeAll { it.line == line.id }
            val state = when {
                session.stopped -> continue

                line.shownText.length > limits.sourceChars -> Translation.Failed

                else -> {
                    session.waiting.addLast(Item(line.id, line.shownText))
                    Translation.Pending
                }
            }
            shownLines = shownLines + (line.id to state)
            while (session.waiting.size > limits.waitingLines) {
                val dropped = session.waiting.removeFirst().line ?: continue
                shownLines = shownLines + (dropped to Translation.Skipped)
            }
        }
        session.view = session.view.copy(lines = shownLines)
    }

    private suspend fun run(call: CallId, session: Session) {
        val job = currentCoroutineContext()[Job]
        try {
            translator.translating { engine ->
                if (!mark(session, job, TranslationStatus.Ready)) return@translating
                while (true) {
                    val item = next(session)
                    if (item == null) {
                        session.wake.receive()
                    } else if (!translate(call, session, engine, item)) {
                        return@translating
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            // Ours is passed on; one the engine made up by itself is a failure.
            currentCoroutineContext().ensureActive()
            stop(session, job, TranslationStatus.LoadFailed)
        } catch (failed: EngineException) {
            val missing = failed.problem is EngineProblem.ModelMissing
            stop(session, job, if (missing) TranslationStatus.NoModel else TranslationStatus.LoadFailed)
        } catch (_: Exception) {
            stop(session, job, TranslationStatus.LoadFailed)
        }
    }

    private fun next(session: Session): Item? = synchronized(lock) {
        session.reply?.also { session.reply = null } ?: session.waiting.removeFirstOrNull()
    }

    /** Translates [item] and shows what came of it. False when translating is to stop. */
    private suspend fun translate(call: CallId, session: Session, engine: TranslationSession, item: Item): Boolean {
        val pair = session.view.pair
        val from = if (item.line == null) pair.mine else pair.theirs
        val to = if (item.line == null) pair.theirs else pair.mine
        var answered = false
        try {
            val answer = try {
                turn.withLock {
                    withTimeoutOrNull(limits.perText.toMillis()) { engine.translate(item.text, from, to) }
                }
            } catch (cancelled: CancellationException) {
                currentCoroutineContext().ensureActive()
                null
            } catch (_: Exception) {
                null
            }
            // Nothing is shown of work that was called off meanwhile.
            currentCoroutineContext().ensureActive()
            answered = true
            return settle(call, session, item, answer?.let { checkedTranslation(item.text, it) })
        } finally {
            if (!answered) putBack(session, item)
        }
    }

    /** What was being translated when the work was rested waits again. */
    private fun putBack(session: Session, item: Item) = synchronized(lock) {
        if (item.line == null) {
            val newer = session.view.reply?.source != item.text
            if (session.reply == null && !newer) session.reply = item
        } else if (session.seen[item.line] == item.text && session.waiting.none { it.line == item.line }) {
            session.waiting.addFirst(item)
        }
        session.wake.trySend(Unit)
    }

    private fun settle(call: CallId, session: Session, item: Item, text: String?): Boolean = synchronized(lock) {
        if (sessions[call] !== session) return@synchronized false
        val result = if (text == null) Translation.Failed else Translation.Done(text)
        session.failures = if (text == null) session.failures + 1 else 0
        val view = session.view
        session.view = if (item.line == null) {
            // A newer reply has taken its place.
            if (session.reply != null || view.reply?.source != item.text) {
                view
            } else {
                view.copy(reply = ReplyTranslation(item.text, result))
            }
        } else if (session.seen[item.line] != item.text || session.waiting.any { it.line == item.line }) {
            view
        } else {
            view.copy(lines = view.lines + (item.line to result))
        }
        val goOn = session.failures < limits.failuresInARow
        if (!goOn) giveUp(session, TranslationStatus.Stopped)
        publish()
        goOn
    }

    private fun mark(session: Session, job: Job?, status: TranslationStatus): Boolean = synchronized(lock) {
        if (session.job !== job) return@synchronized false
        session.view = session.view.copy(status = status)
        publish()
        true
    }

    private fun stop(session: Session, job: Job?, status: TranslationStatus) = synchronized(lock) {
        if (session.job !== job) return@synchronized
        giveUp(session, status)
        publish()
    }

    private fun giveUp(session: Session, status: TranslationStatus) {
        session.waiting.clear()
        session.reply = null
        val view = session.view
        session.view = view.copy(
            status = status,
            lines = view.lines.mapValues { if (it.value == Translation.Pending) Translation.Failed else it.value },
            reply = view.reply?.let {
                if (it.result == Translation.Pending) it.copy(result = Translation.Failed) else it
            },
        )
    }

    private fun publish() {
        shown.value = sessions.mapValues { it.value.view }
    }
}

/** No translation is longer than this. */
private const val LONGEST_TRANSLATION = 1_500
private const val GROWTH = 3
private const val GROWTH_MARGIN = 60
private val BREAKS = Regex("\\s+")

/**
 * The engine's [answer] for [source] as it may be shown, on one line, or null when it cannot be a
 * translation: empty, far longer than the source, or carrying the markers of a prompt.
 */
fun checkedTranslation(source: String, answer: String): String? {
    val text = answer.replace(BREAKS, " ").trim()
    val longest = minOf(source.length * GROWTH + GROWTH_MARGIN, LONGEST_TRANSLATION)
    return text.takeIf { it.isNotEmpty() && it.length <= longest && "<<<" !in it }
}
