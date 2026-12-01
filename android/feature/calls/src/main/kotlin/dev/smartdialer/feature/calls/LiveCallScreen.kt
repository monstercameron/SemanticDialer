package dev.smartdialer.feature.calls

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.smartdialer.designsystem.ThemeSettings
import dev.smartdialer.domain.assistant.AssistantState
import dev.smartdialer.domain.assistant.TypeRefusal
import dev.smartdialer.domain.assistant.TypeResult
import dev.smartdialer.domain.assistant.TypedLine
import dev.smartdialer.domain.assistant.TypedStatus
import dev.smartdialer.domain.data.defaultPortrait
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.domain.telecom.TelecomGateway
import dev.smartdialer.domain.translation.CallTranslation
import dev.smartdialer.domain.translation.Translation
import dev.smartdialer.feature.calls.assistant.AssistantScreen
import dev.smartdialer.feature.calls.assistant.LiveAssistant
import dev.smartdialer.feature.calls.assistant.notStartedText
import dev.smartdialer.feature.calls.assistant.refusalOf
import dev.smartdialer.feature.calls.assistant.typeRefusalText
import dev.smartdialer.feature.calls.assistant.typedStatusText
import dev.smartdialer.feature.calls.captions.CaptionsUi
import dev.smartdialer.feature.calls.preview.LivePeek
import dev.smartdialer.feature.calls.preview.LiveTranscript
import dev.smartdialer.feature.calls.preview.LiveTranscriptScreen
import dev.smartdialer.feature.calls.preview.NoteField
import dev.smartdialer.feature.calls.recording.RecordingUi
import dev.smartdialer.feature.calls.state.CallActions
import dev.smartdialer.feature.calls.state.CallSupport
import dev.smartdialer.feature.calls.state.CallTitle
import dev.smartdialer.feature.calls.state.CallViewModel
import dev.smartdialer.feature.calls.state.CallerView
import dev.smartdialer.feature.calls.ui.CallAnnouncements
import dev.smartdialer.feature.calls.ui.CallAppearance
import dev.smartdialer.feature.calls.ui.CallExtras
import dev.smartdialer.feature.calls.ui.CallScreens
import dev.smartdialer.feature.calls.ui.CallSurface
import dev.smartdialer.feature.calls.ui.CallerArtwork
import dev.smartdialer.feature.calls.ui.CaptionsView
import dev.smartdialer.feature.calls.ui.IncomingExtras
import dev.smartdialer.feature.calls.ui.LocalCallClock
import dev.smartdialer.feature.calls.ui.PortraitBackdrop
import dev.smartdialer.feature.calls.ui.PortraitPauseButton
import dev.smartdialer.feature.calls.ui.PortraitThemed
import dev.smartdialer.feature.calls.ui.ReplyChoices
import dev.smartdialer.feature.calls.ui.ReplySpeech
import dev.smartdialer.feature.calls.ui.TextScreen
import dev.smartdialer.feature.calls.ui.TouchGuard
import dev.smartdialer.feature.calls.ui.TranslationReplyScreen
import dev.smartdialer.feature.calls.ui.TranslationView
import dev.smartdialer.feature.calls.ui.portraitTheme
import dev.smartdialer.feature.calls.ui.rememberTextPage
import dev.smartdialer.model.AnswerStyle
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.InCallLayout
import dev.smartdialer.model.LineId
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.model.TypeLayout
import dev.smartdialer.ui.a11y.announceChanges
import dev.smartdialer.ui.components.Banner
import dev.smartdialer.ui.components.BannerKind
import dev.smartdialer.ui.fold.offHinge
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.Duration

/**
 * The screen for the real calls of [gateway]: whichever call screen fits them now, and nothing when
 * there is none. What the app cannot do on real calls yet says so. Recording is whatever the
 * support's recorder says; without one it is unavailable and nothing is spoken or saved. [spam] holds the calls that screening marked as
 * likely spam; pass the same flow for as long as the screen is shown.
 */
@Composable
fun LiveCallScreen(
    gateway: TelecomGateway,
    time: TimeSource,
    modifier: Modifier = Modifier,
    answerStyle: AnswerStyle = AnswerStyle.Swipe,
    inCallLayout: InCallLayout = InCallLayout.FourAcross,
    spam: StateFlow<Set<CallId>> = LocalLiveCallSupport.current?.support?.spam ?: NO_SPAM,
    /** Keeps the page clear of the system bars. Left out where a portrait fills the screen. */
    insets: Modifier = Modifier,
    /** Opens the way to a second call, asked of the call in front. Null where there is none. */
    onAddCall: ((CallId) -> Unit)? = null,
    /** The text replies offered where the user has written none of their own. */
    defaultReplies: List<String> = emptyList(),
    /** The user's theme, from which that of a page filled by a portrait is made. */
    theme: ThemeSettings = ThemeSettings(),
    /** Told whether a portrait fills the screen, which is then dark. */
    onPortrait: (Boolean) -> Unit = {},
) {
    val live = LocalLiveCallSupport.current ?: remember { LiveCallSupport() }
    val model = viewModel(key = "calls/live") {
        CallViewModel(gateway, CallSupport(live.support.names, live.support.recorder, spam))
    }
    val view by model.view.collectAsState()
    val callers by live.callers.collectAsState()
    val covered by live.touchBlocked.collectAsState()
    var keypad by rememberSaveable { mutableStateOf(false) }
    val ringing = view.front?.state == CallState.Ringing
    // A ringing call takes the screen from the keypad.
    LaunchedEffect(ringing) { if (ringing) keypad = false }
    BackHandler(enabled = keypad && !ringing) { keypad = false }
    var reading by rememberSaveable { mutableStateOf(false) }
    val transcripts = live.transcripts
    val assistant = live.assistant
    val assisted by remember(assistant) { assistant?.state ?: NOT_ASSISTED }.collectAsState()
    val typed by remember(assistant) { assistant?.typed ?: NOTHING_TYPED }.collectAsState()
    val front = view.front
    // Another call ringing, or this one going, closes the transcript.
    LaunchedEffect(ringing, front?.id) { if (ringing || front == null) reading = false }
    BackHandler(enabled = reading) { reading = false }
    val ownReplies by live.replies.collectAsState()
    val replies = ownReplies.ifEmpty { defaultReplies }
    // The call the reply choices were opened for. They close should another call take its place.
    var replyingTo by rememberSaveable { mutableStateOf<String?>(null) }
    var replyProblem by remember(front?.id) { mutableStateOf<Int?>(null) }
    val replying = ringing && front != null && replyingTo == front.id.value
    LaunchedEffect(front?.id, ringing) { if (!replying) replyingTo = null }
    BackHandler(enabled = replying) { replyingTo = null }
    val translator = live.translations
    val translations by remember(translator) { translator?.translations ?: NOT_TRANSLATED }.collectAsState()
    // The call whose page for a translated reply is open, and the line last spoken from it.
    var translatingTo by rememberSaveable { mutableStateOf<String?>(null) }
    var spokenReply by rememberSaveable { mutableStateOf<String?>(null) }
    val translation = front?.let { translations[it.id] }
    val answering = !ringing && translation != null && translatingTo == front.id.value
    // Another call ringing or taking its place, or translation ending, closes the page.
    LaunchedEffect(front?.id, ringing, translation == null) { if (!answering) translatingTo = null }
    BackHandler(enabled = answering) { translatingTo = null }
    // The call whose note field is open.
    var noting by rememberSaveable { mutableStateOf<String?>(null) }
    // A call that is or may be a callback after an emergency is answered by any touch.
    val callback = gateway.calls.collectAsState().value
        .any { it.id == view.front?.id && it.emergencyCallback }
    // A warning about likely spam is never covered by a placeholder.
    val waiting = view.front?.takeUnless { it.spam }?.title?.placeholderName
    val caller = liveExtras(view.front?.let { callers[it.id] }, ringing, covered && !callback, waiting)
    // While the assistant has the call in front, its page stands for the call screens. Not while
    // something covers a ringing phone: the ringing screen then ignores touches.
    val taken = assisted?.takeIf { front != null && it.call == front.id && !it.isOver }
    val handedOver = front != null && assistant != null && taken != null && !(ringing && covered && !callback)
    val text = rememberTextPage(front, view.rtt, ringing)
    val transcriptShown = reading && !ringing && front != null && (transcripts != null || assistant != null)
    // The portrait that fills the screen now, behind the ringing or the in-call page.
    val filling = front?.let { callers[it.id] }
        ?.takeUnless { handedOver || text.isShown || transcriptShown || answering }
        ?.let { fillingPicture(it, ringing) }
    val portraitShown = filling != null
    LaunchedEffect(portraitShown) { onPortrait(portraitShown) }
    // Movement behind a call under way, stopped by the user for that call.
    var stillBehind by rememberSaveable(front?.id?.value) { mutableStateOf(false) }
    CompositionLocalProvider(LocalCallClock provides time) {
        // One for all the pages below, drawn over them so that screen readers are told.
        CallAnnouncements(view, Modifier.zIndex(1f))
        if (handedOver && front != null && assistant != null && taken != null) {
            AssistantScreen(front, taken, assistant, modifier.then(insets))
            return@CompositionLocalProvider
        }
        if (front != null && text.isShown) {
            TextScreen(front, view.rtt, model, text.close, modifier.then(insets))
            return@CompositionLocalProvider
        }
        if (transcriptShown && front != null) {
            val typing = assistant?.let { Typist(it, typed.filter { line -> line.call == front.id }) }
            RealTranscript(
                front,
                view.recording,
                transcripts,
                typing,
                { reading = false },
                model,
                modifier.then(insets),
            )
            return@CompositionLocalProvider
        }
        // An open page means there is a call in front and its translation is on.
        if (answering && translator != null) {
            // What was spoken is said to have been only under the reply it was.
            val translated = (translation.reply?.result as? Translation.Done)?.text
            val spoken = typed.lastOrNull { it.call == front.id && it.id.value == spokenReply }
                ?.takeIf { it.text == translated?.trim() }
            TranslationReplyScreen(
                front,
                translation,
                ReplySpeech(
                    refusal = assistant?.typingRefusal(front.id),
                    status = spoken?.status,
                    onSpeak = assistant?.let { typist ->
                        { words ->
                            val result = typist.type(front.id, words)
                            spokenReply = (result as? TypeResult.Queued)?.id?.value
                        }
                    },
                    onStop = { spoken?.let { assistant?.cancelTyped(it.id) } },
                ),
                onTranslate = { translator.reply(front.id, it) },
                onBack = { translatingTo = null },
                onEnd = { model.end(front.id) },
                modifier = modifier.then(insets),
            )
            return@CompositionLocalProvider
        }
        var shown = if (front != null && transcripts != null) {
            caller.withPeek(front.id, transcripts) { reading = true }
        } else {
            caller
        }
        if (front != null) {
            val notes = live.notes
            val id = front.id
            val reply: (() -> Unit)? = if (!ringing || replies.isEmpty()) {
                null
            } else {
                {
                    if (view.controls.canReply) {
                        replyingTo = id.value
                        replyProblem = null
                    } else {
                        replyProblem = R.string.calls_reply_unavailable
                    }
                }
            }
            shown = shown.withLiveActions(
                onReply = reply,
                onAddCall = onAddCall?.let { add -> { add(id) } },
                note = notes?.of(id),
                noteOpen = noting == id.value,
                onNote = { noting = if (noting == id.value) null else id.value },
            )
        }
        // Captions are of a conversation, so not offered while a call rings or waits for a SIM.
        val captions = live.captions?.let { source ->
            val states by source.captions.collectAsState()
            val talking = front?.takeIf { !ringing && it.state != CallState.ChoosingSim }
            if (talking == null || transcripts == null) {
                null
            } else {
                val translating = translator?.let {
                    TranslationView(
                        it.choices,
                        translations[talking.id],
                        onChoose = { pair -> it.choose(talking.id, pair) },
                        onReply = { translatingTo = talking.id.value },
                    )
                }
                CaptionsView(
                    states[talking.id] ?: CaptionsUi.Off,
                    transcripts.words,
                    onToggle = { source.toggleCaptions(talking.id) },
                    translation = translating,
                )
            }
        }
        val problem = replyProblem
        if (front != null && assistant != null) {
            // Why the assistant did not take this call, if it was asked to.
            val asked = assisted?.takeIf { it.call == front.id }
            val reason = refusalOf(asked)
            val busy = ringing && assisted?.let { it.call != front.id && !it.isOver } == true
            val above: (@Composable () -> Unit)? = if ((asked == null || reason == null) && !busy) {
                null
            } else {
                {
                    val text = if (asked != null && reason != null) {
                        notStartedText(asked.mode, reason)
                    } else {
                        stringResource(R.string.calls_assistant_why_busy)
                    }
                    Banner(text, Icons.Rounded.Info, Modifier.announceChanges(), kind = BannerKind.Warning)
                }
            }
            shown = shown.withAssistant(front.id, assistant, ringing, above) { reading = true }
        }
        val screens: @Composable (Modifier) -> Unit = { place ->
            CallScreens(
                view,
                model,
                CallAppearance(answerStyle, inCallLayout),
                keypad,
                onKeypad = { keypad = it },
                modifier = place,
                extras = shown,
                onText = text.open,
                announce = false,
                captions = captions,
            )
        }
        if (problem != null && ringing) shown = shown.withWarning(problem)
        PortraitThemed(filling?.let { portraitTheme(theme, it.portrait) }) {
            Box {
                // While the choices lie over the page, a screen reader meets only them.
                val behind = if (replying) Modifier.clearAndSetSemantics {} else Modifier
                val backdrop = filling?.takeUnless { ringing }
                if (backdrop != null) PortraitBackdrop(backdrop, playing = !stillBehind, Modifier.matchParentSize())
                // A ringing portrait is full bleed and keeps its own text clear of the system bars.
                val place = if (shown.incoming.artwork != null) modifier else modifier.then(insets)
                screens(place.then(behind))
                if (backdrop?.draw != null) {
                    PortraitPauseButton(
                        backdrop.portrait,
                        playing = !stillBehind,
                        onToggle = { stillBehind = !stillBehind },
                        modifier = Modifier.align(Alignment.TopStart).then(insets).padding(4.dp),
                    )
                }
                val replyFor = front?.id?.takeIf { replying }
                if (replyFor != null) {
                    TouchGuard(covered && !callback) {
                        ReplyChoices(
                            replies,
                            onSend = { message ->
                                if (!model.replyWithText(replyFor, message)) replyProblem = R.string.calls_reply_failed
                                replyingTo = null
                            },
                            onCancel = { replyingTo = null },
                            modifier = insets,
                        )
                    }
                }
            }
        }
    }
}

/** [this] with Reply, Add call and Note, each doing nothing but for the call they were made for. */
private fun CallExtras.withLiveActions(
    onReply: (() -> Unit)?,
    onAddCall: (() -> Unit)?,
    note: LiveNote?,
    noteOpen: Boolean,
    onNote: () -> Unit,
) = CallExtras(
    picture = picture,
    transcriptPeek = transcriptPeek,
    incoming = incoming,
    onReply = onReply,
    onAddCall = onAddCall,
    onNote = if (note == null) null else onNote,
    noteOpen = note != null && noteOpen,
    note = note?.let { { LiveNoteField(it) } },
)

@Composable
private fun LiveNoteField(note: LiveNote) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        NoteField(note.text, note::change)
        if (note.notSaved) {
            Banner(
                stringResource(R.string.calls_note_not_saved),
                Icons.Rounded.Info,
                Modifier.announceChanges(),
                kind = BannerKind.Warning,
            )
        }
    }
}

/** [this] with [message] above the answer buttons. */
private fun CallExtras.withWarning(message: Int): CallExtras {
    val before = incoming.above
    return CallExtras(
        onScreen = onScreen,
        onTakeMessage = onTakeMessage,
        onReply = onReply,
        onAddCall = onAddCall,
        onTypeToSpeak = onTypeToSpeak,
        onNote = onNote,
        noteOpen = noteOpen,
        note = note,
        picture = picture,
        transcriptPeek = transcriptPeek,
        incoming = IncomingExtras(
            signals = incoming.signals,
            artwork = incoming.artwork,
            touchBlocked = incoming.touchBlocked,
            above = {
                before?.invoke()
                Banner(
                    stringResource(message),
                    Icons.Rounded.Info,
                    Modifier.announceChanges(),
                    kind = BannerKind.Warning,
                )
            },
        ),
    )
}

private val NO_SPAM: StateFlow<Set<CallId>> = MutableStateFlow(emptySet())
private val NOT_TRANSLATED: StateFlow<Map<CallId, CallTranslation>> = MutableStateFlow(emptyMap())
private val NOT_ASSISTED: StateFlow<AssistantState?> = MutableStateFlow(null)
private val NOTHING_TYPED: StateFlow<List<TypedLine>> = MutableStateFlow(emptyList())
private val NO_WORDS: StateFlow<Map<CallId, LiveCallWords>> = MutableStateFlow(emptyMap())

/** Type-to-speak for one call: whom to ask, and the lines typed to it. */
private class Typist(val assistant: LiveAssistant, val lines: List<TypedLine>)

/** [this] with the way into the live transcript of [call], which is shown while recording is on. */
private fun CallExtras.withPeek(call: CallId, transcripts: LiveTranscripts, onOpen: () -> Unit) = CallExtras(
    picture = picture,
    incoming = incoming,
    transcriptPeek = {
        val words by transcripts.words.collectAsState()
        LivePeek(words[call]?.lines?.lastOrNull { it.speaker == Speaker.Them && !it.isGap }?.shownText) {
            transcripts.open(call)
            onOpen()
        }
    },
)

/**
 * [this] with the buttons the assistant gives a call: Screen and Take message while it rings, and
 * Type to speak once it is connected. A button that cannot work says why when pressed.
 */
private fun CallExtras.withAssistant(
    call: CallId,
    assistant: LiveAssistant,
    ringing: Boolean,
    above: (@Composable () -> Unit)?,
    onType: () -> Unit,
) = CallExtras(
    onScreen = if (ringing) ({ assistant.screen(call) }) else null,
    onTakeMessage = if (ringing) ({ assistant.takeMessage(call) }) else null,
    onTypeToSpeak = if (ringing) null else onType,
    onReply = onReply,
    onAddCall = onAddCall,
    onNote = onNote,
    noteOpen = noteOpen,
    note = note,
    picture = picture,
    transcriptPeek = transcriptPeek,
    incoming = IncomingExtras(
        signals = incoming.signals,
        artwork = incoming.artwork,
        touchBlocked = incoming.touchBlocked,
        above = above,
    ),
)

/** The live transcript of a real call, with the field for typing into it. */
@Composable
private fun RealTranscript(
    caller: CallerView,
    recording: RecordingUi,
    transcripts: LiveTranscripts?,
    typist: Typist?,
    onBack: () -> Unit,
    actions: CallActions,
    modifier: Modifier,
) {
    val words by remember(transcripts) { transcripts?.words ?: NO_WORDS }.collectAsState()
    val own = words[caller.id]
    // Opened before recording started again: the new recording is written down too.
    LaunchedEffect(caller.id) { transcripts?.open(caller.id) }
    var draft by rememberSaveable(caller.id.value) { mutableStateOf("") }
    var rejected by remember(caller.id) { mutableStateOf<TypeRefusal?>(null) }
    val blocked = typist?.assistant?.typingRefusal(caller.id)
    val lines = typist?.lines.orEmpty()
    val states = HashMap<LineId, String>()
    for (line in lines) {
        val state = typedStatusText(line.status)
        if (state != null) states[line.id] = state
    }
    val pending = lines.filter { it.status == TypedStatus.Waiting || it.status == TypedStatus.Speaking }
    val notice = (blocked ?: rejected)?.let { typeRefusalText(it) }
    LiveTranscriptScreen(
        LiveTranscript(
            caller = caller,
            recording = recording,
            heard = own?.lines.orEmpty(),
            typed = lines.map { TranscriptLine(it.id, Duration.ZERO, Speaker.Me, it.text) },
            draft = draft,
            onDraft = {
                draft = it
                rejected = null
            },
            onSpeak = {
                val result = typist?.assistant?.type(caller.id, draft)
                if (result is TypeResult.Queued) draft = ""
                rejected = (result as? TypeResult.Refused)?.reason
            },
            onBack = onBack,
            onEnd = { actions.end(caller.id) },
            canSpeak = typist != null && blocked == null,
            problem = when (own?.problem) {
                null -> null
                LiveWordsProblem.ModelMissing -> stringResource(R.string.calls_transcript_no_model)
                LiveWordsProblem.Failed -> stringResource(R.string.calls_transcript_failed)
                LiveWordsProblem.LanguageModelMissing -> stringResource(R.string.calls_captions_language_no_model)
                LiveWordsProblem.LanguageFailed -> stringResource(R.string.calls_captions_language_failed)
            },
            typedStates = states,
            speakNotice = notice,
            onStopTyped = if (pending.isEmpty()) {
                null
            } else {
                // The waiting ones first, so that stopping one does not start the next.
                { pending.asReversed().forEach { typist?.assistant?.cancelTyped(it.id) } }
            },
        ),
        modifier,
    )
}

/**
 * The portrait, saved or standing in for one, that fills the screen for [caller]: always while the
 * call rings, and afterwards where it is to be kept behind the call. Whether a portrait asks for
 * the full screen decides only whether a phone in use opens this screen at all, which the call
 * notifications see to.
 */
internal fun fillingPicture(caller: LiveCaller, ringing: Boolean): CallerPicture? =
    caller.picture?.takeIf { ringing || it.portrait.keepDuringCall }

/**
 * The name a placeholder draws for this caller while their portrait loads: their name, else their
 * number. Null where there can be no portrait.
 */
internal val CallTitle.placeholderName: String?
    get() = when (this) {
        is CallTitle.Named -> name
        is CallTitle.Number -> number.raw
        CallTitle.Hidden, CallTitle.Conference -> null
    }

/**
 * Typography made from [name] alone, which needs nothing saved: it stands where the avatar would
 * until it is known whether the caller has a portrait. A number is spread out whole, as it has no
 * initials.
 */
internal fun placeholderPicture(name: String): CallerPicture {
    val layout = if (name.any(Char::isLetter)) TypeLayout.Initials else TypeLayout.Poster
    return CallerPicture(defaultPortrait(PLACEHOLDER).copy(layout = layout), name)
}

private val PLACEHOLDER = PersonId("calls/placeholder")

/**
 * What the call screens show for [caller] beyond the phone's own facts. While their portrait
 * loads, a placeholder made from [loadingName] takes the avatar's place; null leaves the avatar.
 */
internal fun liveExtras(
    caller: LiveCaller?,
    ringing: Boolean,
    covered: Boolean,
    loadingName: String? = null,
): CallExtras {
    val picture = caller?.let { fillingPicture(it, ringing) }
    val placeholder = loadingName
        ?.takeIf { caller?.pictureLoading == true && caller.signals?.likelySpam != true }
        ?.let(::placeholderPicture)
    return CallExtras(
        // Behind a call under way the portrait also stands, small and still, for the avatar.
        picture = picture.takeUnless { ringing } ?: placeholder,
        incoming = IncomingExtras(
            signals = caller?.signals,
            artwork = picture?.takeIf { ringing }?.let { CallerArtwork(it.portrait, it.name, null, it.draw) },
            touchBlocked = ringing && covered,
        ),
    )
}

/** Says that there is no call, on a call page opened without one. */
@Composable
internal fun NoCall(modifier: Modifier = Modifier) {
    CallSurface(modifier) {
        Box(Modifier.offHinge(), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.calls_no_call), style = MaterialTheme.typography.titleLarge)
        }
    }
}
