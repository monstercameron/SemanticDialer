// What the real call screen shows beyond what the phone says: contact names, screening signals and
// saved portraits. All of it arrives when it can; a ringing call never waits for any of it.

package dev.smartdialer.callscreen

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.PortraitRepository
import dev.smartdialer.domain.data.defaultPortrait
import dev.smartdialer.domain.telecom.TelecomGateway
import dev.smartdialer.feature.calls.CallerPicture
import dev.smartdialer.feature.calls.CallerSignals
import dev.smartdialer.feature.calls.LiveCallSupport
import dev.smartdialer.feature.calls.LiveCaller
import dev.smartdialer.feature.calls.LiveNotes
import dev.smartdialer.feature.calls.LiveTranscripts
import dev.smartdialer.feature.calls.assistant.LiveAssistant
import dev.smartdialer.feature.calls.captions.LiveCaptions
import dev.smartdialer.feature.calls.recording.CallRecorder
import dev.smartdialer.feature.calls.recording.UnavailableRecorder
import dev.smartdialer.feature.calls.state.CallSupport
import dev.smartdialer.feature.calls.state.CallerNames
import dev.smartdialer.feature.calls.state.KnownCaller
import dev.smartdialer.feature.calls.translation.LiveTranslations
import dev.smartdialer.feature.portraits.CallArtwork
import dev.smartdialer.feature.portraits.CallPortraitRenderer
import dev.smartdialer.model.CallId
import dev.smartdialer.model.Contact
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.ReplySettings
import dev.smartdialer.platform.telecom.screening.CallSignals
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn

/** The user's own replies that say something. None means that the usual ones are offered. */
internal fun replyTexts(saved: ReplySettings): List<String> = saved.messages.filter { it.isNotBlank() }

internal fun callerSignals(found: CallSignals) = CallerSignals(
    likelySpam = found.likelySpam,
    spamSource = found.spamSource,
    listedName = found.listedName?.name,
    listedNameSource = found.listedName?.source?.sourceName,
    registrySource = found.doNotCall?.sourceName,
)

/** Who has [number] in the contacts, or null when nobody is known to or it cannot be told. */
internal suspend fun knownCaller(contacts: ContactRepository, number: PhoneNumber): KnownCaller? = try {
    contacts.lookup(number)?.let { KnownCaller(it.id, it.name, it is Contact) }
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}

/** A saved portrait that is used for a caller, and the name it draws. */
internal data class ChosenPortrait(val portrait: Portrait, val name: String)

/**
 * The saved portrait used for whoever has [number], as it is now: the contact's own, else one saved
 * for the number itself, which also serves while the contacts cannot be read. Null where there is
 * none, and when the portraits cannot be read.
 */
internal fun chosenPortrait(
    contacts: ContactRepository,
    portraits: PortraitRepository,
    number: PhoneNumber,
): Flow<ChosenPortrait?> = flow<ChosenPortrait?> {
    emitAll(savedFor(knownCaller(contacts, number), portraits, number))
}.catch { emit(null) }.distinctUntilChanged()

private fun savedFor(person: KnownCaller?, portraits: PortraitRepository, number: PhoneNumber): Flow<ChosenPortrait?> {
    val ids = listOfNotNull(person?.person, PersonId.ofNumber(number))
    return portraits.saved().map { saved ->
        ids.firstNotNullOfOrNull { saved[it] }?.let { ChosenPortrait(it, person?.name ?: number.raw) }
    }
}

/**
 * What the call screen draws for whoever has [number]: their [chosenPortrait], else, for a contact
 * without one, the typography made from their name that stands in for it. Null for anyone else, and
 * when the portraits cannot be read. [picture] makes what is drawn.
 */
internal fun savedPicture(
    contacts: ContactRepository,
    portraits: PortraitRepository,
    number: PhoneNumber,
    picture: (Portrait, String) -> CallerPicture,
): Flow<CallerPicture?> = flow<CallerPicture?> {
    val person = knownCaller(contacts, number)
    emitAll(
        savedFor(person, portraits, number).distinctUntilChanged().map { chosen ->
            if (chosen != null) picture(chosen.portrait, chosen.name) else standIn(person, picture)
        },
    )
}.catch { emit(null) }

private fun standIn(person: KnownCaller?, picture: (Portrait, String) -> CallerPicture): CallerPicture? {
    val contact = person?.takeIf { it.isContact } ?: return null
    val name = contact.name?.takeIf { it.isNotBlank() } ?: return null
    val made = picture(defaultPortrait(contact.person), name)
    return CallerPicture(made.portrait, made.name, standIn = true, draw = made.draw)
}

/** A portrait drawn by [renderer]. */
internal fun callerPicture(renderer: CallPortraitRenderer, portrait: Portrait, name: String) =
    CallerPicture(portrait, name) { playing, modifier, onNameInPicture ->
        renderer.CallPortrait(portrait, name, playing, modifier) { onNameInPicture(it == CallArtwork.Name) }
    }

/** What looking for a caller's picture came to; a null [picture] means that there is none. */
private data class Looked(val picture: CallerPicture?)

/**
 * What is known about each of [calls]. A conference has neither signals nor a portrait. Nothing
 * waits for [picture]: a call is listed at once, as still loading until [picture] first says what
 * there is, and keeps that while the calls change around it. A call in [spam], or one whose signals
 * say likely spam, gets no stand-in portrait: only one the user saved.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun liveCallers(
    calls: Flow<List<PhoneCall>>,
    signals: Flow<Map<CallId, CallSignals>>,
    spam: Flow<Set<CallId>> = flowOf(emptySet()),
    picture: (PhoneNumber) -> Flow<CallerPicture?>,
): Flow<Map<CallId, LiveCaller>> {
    val shown = HashMap<CallId, Looked>()
    val pictures = calls
        .map { all ->
            all.filterNot { it.isConference }
                .mapNotNull { call -> (call.party as? Party.Known)?.let { call.id to it.number } }
        }
        .distinctUntilChanged()
        .flatMapLatest { numbered ->
            if (numbered.isEmpty()) {
                flowOf(emptyMap())
            } else {
                val each = numbered.map { (id, number) ->
                    picture(number)
                        .map<CallerPicture?, Looked?> { Looked(it) }
                        .onStart { emit(shown[id]) }
                        .map { id to it }
                }
                combine(each) { it.toMap() }.onEach { all ->
                    all.forEach { (id, looked) -> if (looked != null) shown[id] = looked }
                }
            }
        }
    return combine(pictures, signals, spam) { drawn, found, marked ->
        (drawn.keys + found.keys).associateWith { id ->
            val isSpam = id in marked || found[id]?.likelySpam == true
            LiveCaller(
                signals = found[id]?.let(::callerSignals),
                picture = drawn[id]?.picture?.takeUnless { it.standIn && isSpam },
                pictureLoading = id in drawn && drawn[id] == null,
            )
        }
    }
}

/** The real call screen's [support] for as long as a window shows it. */
internal class CallScreenViewModel(
    gateway: TelecomGateway,
    contacts: ContactRepository,
    portraits: PortraitRepository,
    signals: Flow<Map<CallId, CallSignals>>,
    spam: StateFlow<Set<CallId>>,
    touchBlocked: StateFlow<Boolean>,
    renderer: CallPortraitRenderer,
    recorder: CallRecorder = UnavailableRecorder,
    transcripts: LiveTranscripts? = null,
    assistant: LiveAssistant? = null,
    notes: LiveNotes? = null,
    replies: StateFlow<ReplySettings> = MutableStateFlow(ReplySettings()),
    captions: LiveCaptions? = null,
    translations: LiveTranslations? = null,
) : ViewModel() {
    val support = LiveCallSupport(
        support = CallSupport(
            names = CallerNames(gateway.calls, { knownCaller(contacts, it) }, viewModelScope).known,
            recorder = recorder,
            spam = spam,
        ),
        transcripts = transcripts,
        captions = captions,
        translations = translations,
        callers = liveCallers(gateway.calls, signals, spam) { number ->
            savedPicture(contacts, portraits, number) { portrait, name -> callerPicture(renderer, portrait, name) }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap()),
        touchBlocked = touchBlocked,
        assistant = assistant,
        notes = notes,
        replies = replies.map(::replyTexts).stateIn(viewModelScope, SharingStarted.Eagerly, replyTexts(replies.value)),
    )
}
