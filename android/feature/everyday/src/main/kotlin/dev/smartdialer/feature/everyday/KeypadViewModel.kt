package dev.smartdialer.feature.everyday

import androidx.compose.runtime.Immutable
import androidx.lifecycle.viewModelScope
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.capability.FeatureRegistry
import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.domain.data.CallFilter
import dev.smartdialer.domain.data.CallLogRepository
import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.PersonPrefsRepository
import dev.smartdialer.domain.data.assignSpeedDial
import dev.smartdialer.domain.data.choicesFor
import dev.smartdialer.domain.data.clearSpeedDial
import dev.smartdialer.domain.data.speedDialOf
import dev.smartdialer.domain.telecom.PlaceBlocker
import dev.smartdialer.domain.telecom.TelecomGateway
import dev.smartdialer.domain.telecom.VoicemailResult
import dev.smartdialer.domain.telecom.boundedSimLookup
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.Contact
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.SimId
import dev.smartdialer.ui.nav.Destination
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The characters the keypad takes. */
private const val DIALABLE = "0123456789*#+"

/** The most characters kept; longer than any number that can be dialed. */
internal const val MAX_DIGITS = 64

private const val SHOWN_MATCHES = 3
private const val RECENT_CALL_LOOKBACK = 25
private const val MAX_INCOMING_QUICK_HITS = 2

/** A contact the typed keys find, with the number to show under the name. */
internal data class DialMatch(val id: PersonId, val name: String, val number: PhoneNumber?)

/** A suggested quick-hit call shown on the keypad when no digits are typed yet. */
internal data class QuickHit(
    val person: PersonId?,
    val name: String?,
    val number: PhoneNumber,
    val kind: CallKind,
)

/** What holding a key calls. [name] is null when the contacts do not know the person. */
internal data class SpeedDial(val key: Int, val person: PersonId, val number: PhoneNumber, val name: String?)

@Immutable
internal data class KeypadState(
    /** The keys that [matches] belong to. */
    val digits: String = "",
    /** Null until the contacts have been searched. */
    val matches: List<DialMatch>? = null,
    val access: CapabilityState = CapabilityState.Paused(PauseReason.Unknown),
    /** Whether real calls can be made. It never stops the Call button, as emergency calls go through. */
    val calls: CapabilityState = CapabilityState.Available,
    /** The speed dial keys that call someone. */
    val speedDial: Map<Int, SpeedDial> = emptyMap(),
    /** Last outgoing call + recent incoming calls for 1-tap redial/callback when keypad is empty. */
    val quickHits: List<QuickHit> = emptyList(),
)

/** Picks the most recent outgoing call plus up to [MAX_INCOMING_QUICK_HITS] distinct recent incoming calls. */
internal fun selectQuickHits(calls: List<CallEntry>, names: Map<PersonId, String?> = emptyMap()): List<QuickHit> {
    val out = mutableListOf<QuickHit>()
    val seenNumbers = hashSetOf<String>()

    fun toHit(entry: CallEntry): QuickHit? {
        val known = entry.party as? Party.Known ?: return null
        val key = known.number.raw.filter(Char::isDigit).ifEmpty { known.number.raw }
        if (!seenNumbers.add(key)) return null
        val person = known.person
        val resolvedName = person?.let { names[it] }
        return QuickHit(person = person, name = resolvedName, number = known.number, kind = entry.kind)
    }

    calls.firstOrNull { it.kind == CallKind.Outgoing && it.party is Party.Known }?.let { entry ->
        toHit(entry)?.let(out::add)
    }
    val incomingKinds = setOf(CallKind.Incoming, CallKind.Missed, CallKind.Screened, CallKind.Rejected)
    for (entry in calls) {
        if (out.count { it.kind != CallKind.Outgoing } >= MAX_INCOMING_QUICK_HITS) break
        if (entry.kind in incomingKinds) {
            toHit(entry)?.let(out::add)
        }
    }
    return out
}

/**
 * The keypad: typing, T9 matches, speed dial and calling. Every call and voicemail goes to the
 * telecom gateway of the page's own data, so a sample keypad cannot reach the phone.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class KeypadViewModel(
    private val origin: DataOrigin,
    private val contacts: ContactRepository,
    private val prefs: PersonPrefsRepository,
    private val telecom: TelecomGateway,
    features: FeatureRegistry,
    callLog: CallLogRepository? = null,
) : PageViewModel() {
    private val caller = Caller(origin, telecom)
    private val digits = MutableStateFlow("")
    private var taken: Pair<PhoneNumber, Any?>? = null

    /** The look-up before a call. Nothing has been asked of the phone while it runs. */
    private var lookup: Job? = null

    /** The number on the keypad. */
    val typed: StateFlow<String> = digits.asStateFlow()

    private data class Found(val digits: String, val matches: List<DialMatch>?)

    private val found: Flow<Found> = digits.flatMapLatest { keys ->
        if (keys.isEmpty()) {
            flowOf(Found(keys, null))
        } else {
            contacts.dialMatches(keys, SHOWN_MATCHES).orElse(emptyList())
                .map { matching -> Found(keys, matching.map { it.match(keys) }) }
        }
    }

    private val speedDials: Flow<Map<Int, SpeedDial>> = prefs.changed()
        .map { speedDialOf(it.values) }
        .flatMapLatest { saved ->
            contacts.people(saved.values.map { it.person }.toSet())
                .orElse(emptyMap())
                .map { people ->
                    saved.mapValues { (key, entry) ->
                        SpeedDial(key, entry.person, entry.number, people[entry.person]?.name)
                    }
                }
        }
        .orElse(emptyMap())
        // The keypad is not kept waiting for it.
        .onStart { emit(emptyMap()) }

    private val quickHits: Flow<List<QuickHit>> = if (callLog == null) {
        flowOf(emptyList())
    } else {
        callLog.calls(CallFilter(), RECENT_CALL_LOOKBACK)
            .flatMapLatest { recent ->
                val peopleIds = recent.mapNotNull { (it.party as? Party.Known)?.person }.toSet()
                if (peopleIds.isEmpty()) {
                    flowOf(selectQuickHits(recent))
                } else {
                    contacts.people(peopleIds)
                        .orElse(emptyMap())
                        .map { people -> selectQuickHits(recent, people.mapValues { it.value.name }) }
                }
            }
            .orElse(emptyList())
            .onStart { emit(emptyList()) }
    }

    val state: StateFlow<KeypadState> = combine(
        found,
        features.access(origin, FeatureId.Recents),
        features.access(origin, FeatureId.Calls),
        speedDials,
        quickHits,
    ) { search, access, calls, dials, hits ->
        KeypadState(search.digits, search.matches, access, calls, dials, hits)
    }.asState(KeypadState())

    private val rttChecks = MutableStateFlow(0)

    /**
     * The typed number while it can be called with real-time text, else null. It is never offered
     * for a number that may be an emergency number: Call is the way to those.
     */
    val textCallFor: StateFlow<String?> = combine(
        digits,
        telecom.sims,
        prefs.changed().map { }.orElse(Unit).onStart { emit(Unit) },
        rttChecks,
    ) { keys, _, _, check -> keys to check }
        .mapLatest { (keys, _) -> keys.takeIf { it.isNotEmpty() && offersText(PhoneNumber(it)) } }
        .asState(null)

    private suspend fun offersText(number: PhoneNumber): Boolean =
        !telecom.mayBeEmergency(number) && telecom.offersRtt(number, quietlySaved(number)?.sim)

    /** Looks again at whether real-time text is offered: the network and settings may have changed. */
    fun checkRtt() = rttChecks.update { it + 1 }

    /** Calls the number as it is now with real-time text from the start, with its saved SIM. */
    fun callWithText() {
        val typed = digits.value
        if (typed.isEmpty() || lookup?.isActive == true) return
        val number = PhoneNumber(typed)
        lookup = viewModelScope.launch {
            val sim = if (telecom.mayBeEmergency(number)) null else savedFor(number, null).sim
            // Apart from the look-up, so that giving that up never cuts a request off.
            viewModelScope.launch {
                val outcome = telecom.callWithRtt(number, sim)
                if (outcome.placed && origin == DataOrigin.Real) digits.compareAndSet(typed, "")
                outcome.event?.let(::emit)
            }
        }
    }

    private val assigning = MutableStateFlow<Int?>(null)

    /** The speed dial key a person is being chosen for, or null. */
    val picking: StateFlow<Int?> = assigning.asStateFlow()

    /** The contacts to choose from while [picking]. */
    val choices: Flow<List<Contact>> = assigning.flatMapLatest { key ->
        if (key == null) flowOf(emptyList()) else contacts.contacts().orElse(emptyList())
    }

    /** The number shown is the one that has the typed digits, else the first. */
    private fun Contact.match(keys: String): DialMatch {
        val having = numbers.firstOrNull { keys in it.number.raw.filter(Char::isDigit) }
        return DialMatch(id, name, (having ?: primaryNumber)?.number)
    }

    fun type(key: Char) = digits.update { if (it.length < MAX_DIGITS) it + key else it }

    fun erase() {
        // Changing the number takes back a call that has not been asked for yet.
        lookup?.cancel()
        digits.update { it.dropLast(1) }
    }

    fun clear() {
        lookup?.cancel()
        digits.value = ""
    }

    /** Fills the keypad with [number] from a quick-hit suggestion so the user can edit or dial. */
    fun fill(number: PhoneNumber) {
        lookup?.cancel()
        digits.value = number.raw.filter { it in DIALABLE }.take(MAX_DIGITS)
    }

    /** Immediately calls a quick-hit suggestion using its saved SIM. */
    fun callQuickHit(hit: QuickHit) {
        if (origin == DataOrigin.Sample) emit(PageEvent.Say(R.string.everyday_keypad_preview))
        place(hit.number, hit.person)
    }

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

    /** Calls the number as it is now, with the SIM saved for whoever has it. */
    fun call() {
        val number = digits.value
        if (number.isEmpty()) return
        if (origin == DataOrigin.Sample) emit(PageEvent.Say(R.string.everyday_keypad_preview))
        place(PhoneNumber(number), person = null) { outcome ->
            // Digits typed while the call was being placed stay.
            if (outcome.placed && origin == DataOrigin.Real) digits.compareAndSet(number, "")
        }
    }

    /** What holding [key] does: calls the number saved for it, or asks who it should call. */
    fun holdSpeedDial(key: Int) {
        viewModelScope.launch {
            val saved = try {
                speedDialOf(prefs.changed().first().values)[key]
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emit(PageEvent.Say(R.string.everyday_speed_unreadable))
                return@launch
            }
            if (saved == null) assigning.value = key else place(saved.number, saved.person)
        }
    }

    /** Starts choosing who [key] calls. */
    fun pickSpeedDial(key: Int) {
        assigning.value = key
    }

    fun stopPicking() {
        assigning.value = null
    }

    fun assignSpeedDial(key: Int, person: PersonId, number: PhoneNumber) {
        stopPicking()
        save { prefs.assignSpeedDial(key, person, number) }
    }

    fun clearSpeedDial(key: Int) {
        stopPicking()
        save { prefs.clearSpeedDial(key) }
    }

    /** Who a call is for, and the SIM saved for them. */
    private data class Saved(val person: PersonId, val sim: SimId?)

    /**
     * Calls [number] for [person], or for whoever has it when null, once their saved SIM is known.
     * A number that may be an emergency number is passed on at once: nothing is looked up, and a
     * look-up still running for another number is given up.
     */
    private fun place(number: PhoneNumber, person: PersonId?, done: (CallOutcome) -> Unit = {}) {
        suspend fun ask(saved: Saved) {
            val outcome = caller.call(number, saved.sim, saved.person)
            done(outcome)
            outcome.event?.let(::emit)
        }
        if (telecom.mayBeEmergency(number)) {
            lookup?.cancel()
            viewModelScope.launch { ask(Saved(person ?: PersonId.ofNumber(number), null)) }
            return
        }
        // A second tap while the first is still looking places nothing more.
        if (lookup?.isActive == true) return
        lookup = viewModelScope.launch {
            val saved = savedFor(number, person)
            // Apart from the look-up, so that giving that up never cuts a request off.
            viewModelScope.launch { ask(saved) }
        }
    }

    private suspend fun savedFor(number: PhoneNumber, person: PersonId?): Saved {
        val saved = quietlySaved(number, person)
        if (saved != null) return saved
        emit(PageEvent.Say(R.string.everyday_keypad_sim_unknown))
        return Saved(person ?: PersonId.ofNumber(number), null)
    }

    /** What is saved for [number], or null when it cannot be learned in time. */
    private suspend fun quietlySaved(number: PhoneNumber, person: PersonId? = null): Saved? = boundedSimLookup {
        val own = if (person != null) {
            prefs.prefs(person).first()
        } else {
            choicesFor(number, contacts, prefs)
        }
        Saved(own.person, own.sim)
    }

    fun voicemail() {
        // The sample's voicemail is only words: nothing is called.
        if (origin == DataOrigin.Sample) {
            emit(PageEvent.Say(R.string.everyday_keypad_no_voicemail))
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
}
