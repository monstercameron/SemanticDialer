package dev.smartdialer.feature.everyday

import androidx.compose.runtime.Immutable
import androidx.lifecycle.viewModelScope
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.capability.FeatureRegistry
import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.PersonPrefsRepository
import dev.smartdialer.domain.telecom.PlaceBlocker
import dev.smartdialer.domain.telecom.TelecomGateway
import dev.smartdialer.domain.telecom.VoicemailResult
import dev.smartdialer.model.Contact
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.SimId
import dev.smartdialer.ui.nav.Destination
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The characters the keypad takes. */
private const val DIALABLE = "0123456789*#+"

/** The most characters kept; longer than any number that can be dialed. */
internal const val MAX_DIGITS = 64

private const val SHOWN_MATCHES = 3

/** A contact the typed keys find, with the number to show under the name. */
internal data class DialMatch(val id: PersonId, val name: String, val number: PhoneNumber?)

/** Who has exactly the number [digits], and the SIM chosen for them. */
internal data class ExactMatch(val digits: String, val person: PersonId?, val sim: SimId? = null)

@Immutable
internal data class KeypadState(
    /** The keys that [matches] belong to. */
    val digits: String = "",
    /** Null until the contacts have been searched. */
    val matches: List<DialMatch>? = null,
    val exact: ExactMatch? = null,
    val access: CapabilityState = CapabilityState.Paused(PauseReason.Unknown),
    /** Whether real calls can be made. It never stops the Call button, as emergency calls go through. */
    val calls: CapabilityState = CapabilityState.Available,
)

/** The keypad: typing, T9 matches and calling. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class KeypadViewModel(
    private val origin: DataOrigin,
    private val contacts: ContactRepository,
    private val prefs: PersonPrefsRepository,
    private val telecom: TelecomGateway,
    features: FeatureRegistry,
) : PageViewModel() {
    private val caller = Caller(origin, telecom)
    private val digits = MutableStateFlow("")
    private var taken: Pair<PhoneNumber, Any?>? = null

    /** The number on the keypad. */
    val typed: StateFlow<String> = digits.asStateFlow()

    private data class Found(val digits: String, val matches: List<DialMatch>?, val exact: ExactMatch?)

    private val found: Flow<Found> = digits.flatMapLatest { keys ->
        if (keys.isEmpty()) {
            flowOf(Found(keys, null, null))
        } else {
            combine(
                contacts.dialMatches(keys, SHOWN_MATCHES).orElse(emptyList()),
                exactly(keys),
            ) { matching, exact -> Found(keys, matching.map { it.match(keys) }, exact) }
        }
    }

    val state: StateFlow<KeypadState> = combine(
        found,
        features.access(origin, FeatureId.Recents),
        features.access(origin, FeatureId.Calls),
    ) { search, access, calls ->
        KeypadState(search.digits, search.matches, search.exact, access, calls)
    }.asState(KeypadState())

    private fun exactly(keys: String): Flow<ExactMatch> = flow {
        val person = contacts.lookup(PhoneNumber(keys))
        if (person == null) {
            emit(ExactMatch(keys, null))
        } else {
            emitAll(prefs.prefs(person.id).map { ExactMatch(keys, person.id, it.sim) })
        }
    }.orElse(ExactMatch(keys, null))
        // The matches are not kept waiting for it.
        .onStart { emit(ExactMatch(keys, null)) }

    /** The number shown is the one that has the typed digits, else the first. */
    private fun Contact.match(keys: String): DialMatch {
        val having = numbers.firstOrNull { keys in it.number.raw.filter(Char::isDigit) }
        return DialMatch(id, name, (having ?: primaryNumber)?.number)
    }

    fun type(key: Char) = digits.update { if (it.length < MAX_DIGITS) it + key else it }

    fun erase() = digits.update { it.dropLast(1) }

    /**
     * Puts a number another app asked to dial on the keypad. It never calls. [token] is what
     * brought the request, or null when nothing new did: the same [number] again is taken only with
     * a new token, as an old request can come back with the page.
     */
    fun takeRequest(number: PhoneNumber, token: Any?) {
        val last = taken
        if (last != null && last.first == number && (token == null || token === last.second)) return
        taken = number to token
        digits.value = number.raw.filter { it in DIALABLE }.take(MAX_DIGITS)
    }

    /** Calls the number as it is now. [dialer] is used by the sample keypad only. */
    fun call(dialer: KeypadDialer) {
        val number = digits.value
        if (number.isEmpty()) return
        val exact = state.value.exact?.takeIf { it.digits == number }
        val person = exact?.person ?: PersonId.ofNumber(PhoneNumber(number))
        if (origin == DataOrigin.Sample) {
            when (val answer = dialer.call(number)) {
                DialAnswer.Placed -> digits.value = ""

                is DialAnswer.Stayed -> say(answer.message)

                is DialAnswer.Preview -> {
                    emit(PageEvent.Say(R.string.everyday_keypad_preview, answer.reason))
                    viewModelScope.launch {
                        caller.call(PhoneNumber(number), exact?.sim, person).event?.let(::emit)
                    }
                }
            }
        } else {
            viewModelScope.launch {
                val outcome = caller.call(PhoneNumber(number), exact?.sim, person)
                // Digits typed while the call was being placed stay.
                if (outcome.placed) digits.compareAndSet(number, "")
                outcome.event?.let(::emit)
            }
        }
    }

    /** Calls voicemail. [dialer] is used by the sample keypad only. */
    fun voicemail(dialer: KeypadDialer) {
        if (origin == DataOrigin.Sample) {
            when (val answer = dialer.voicemail()) {
                DialAnswer.Placed -> Unit

                is DialAnswer.Stayed -> say(answer.message)

                is DialAnswer.Preview ->
                    emit(PageEvent.Say(R.string.everyday_keypad_no_voicemail, answer.reason))
            }
            return
        }
        viewModelScope.launch {
            val failure = try {
                when (val result = telecom.callVoicemail()) {
                    VoicemailResult.Calling -> null

                    is VoicemailResult.NotSetUp -> if (result.settingsOpened) {
                        R.string.everyday_voicemail_not_set
                    } else {
                        R.string.everyday_voicemail_failed
                    }

                    is VoicemailResult.NotAllowed -> when (result.blocker) {
                        PlaceBlocker.NotDefaultDialer -> R.string.everyday_call_not_default
                        PlaceBlocker.NoPhonePermission -> R.string.everyday_call_no_permission
                    }

                    VoicemailResult.Failed -> R.string.everyday_voicemail_failed
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failed: RuntimeException) {
                R.string.everyday_voicemail_failed
            }
            failure?.let { emit(PageEvent.Say(it)) }
        }
    }

    /** What to do with a number no contact matches. */
    fun addToContacts() {
        val number = PhoneNumber(digits.value)
        emit(
            if (origin == DataOrigin.Sample) {
                PageEvent.Open(Destination.Contact(PersonId.ofNumber(number)))
            } else {
                PageEvent.External(ExternalRequest.AddToContact(number))
            },
        )
    }

    private fun say(message: String?) {
        if (message != null) emit(PageEvent.Say(R.string.everyday_text, message))
    }
}
