package dev.smartdialer.feature.everyday

import androidx.lifecycle.viewModelScope
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.capability.FeatureRegistry
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.recording.RecordingRegions
import dev.smartdialer.domain.telecom.TelecomGateway
import dev.smartdialer.model.Contact
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RegionCode
import dev.smartdialer.model.SimId
import dev.smartdialer.model.SoundCatalog
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.Page
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/**
 * The page about one person, [id], or about nobody when null. [deviceRegion] is the country the
 * phone is in, used to read their number when no place says where the user is.
 */
internal class ContactViewModel(
    private val id: PersonId?,
    private val data: Repositories,
    telecom: TelecomGateway,
    private val features: FeatureRegistry,
    private val deviceRegion: RegionCode?,
    spam: StateFlow<Set<PhoneNumber>> = MutableStateFlow(emptySet()),
) : PageViewModel() {
    private val origin = data.origin
    private val caller = Caller(origin, telecom)
    private val retry = Retry()
    private val noteEdited = MutableStateFlow(false)

    private val person = retry.load { if (id == null) flowOf(null) else data.contacts.personOrNumber(id) }

    private val prefs: Flow<PersonPrefs?> =
        if (id == null) flowOf(null) else data.personPrefs.prefs(id).orElse(PersonPrefs(id))

    private data class Choices(
        val prefs: PersonPrefs?,
        val customPortrait: Boolean,
        val sound: SoundSummary,
        val noteEdited: Boolean,
    )

    private val choices: Flow<Choices> = combine(
        prefs,
        data.portraits.saved().orElse(emptyMap()),
        data.sounds.catalog().orElse(SoundCatalog()),
        data.settings.ring.value,
        noteEdited,
    ) { own, portraits, catalog, ring, edited ->
        val sound = if (own == null) SoundSummary() else soundSummary(ring, own, catalog)
        Choices(own, id in portraits, sound, edited)
    }

    private data class Policy(
        val alwaysRecord: Boolean,
        val unknownCallers: dev.smartdialer.model.UnknownCallerAction,
        /** Where the user is, as far as a place says. */
        val region: RegionCode?,
    )

    private val policy: Flow<Policy> = combine(
        data.settings.recording.value,
        data.settings.screening.value,
        data.settings.places.value,
        data.places.places().orElse(emptyList()),
    ) { recording, screening, places, saved ->
        val here = saved.firstOrNull { it.id == places.chosenPlace }
        // A chosen place of unknown region leaves where the user is unknown.
        val region = if (here != null) here.region else deviceRegion
        Policy(id in recording.selectedPeople, screening.unknownCallers, region)
    }

    private data class Phone(
        val access: CapabilityState,
        val calls: CapabilityState,
        val features: Map<FeatureId, CapabilityState>,
    )

    private val phone: Flow<Phone> = combine(
        features.access(origin, FeatureId.Recents),
        features.access(origin, FeatureId.Calls),
        combine(contactFeatures.map { features.access(origin, it) }) { contactFeatures.zip(it).toMap() },
        ::Phone,
    )

    val state: StateFlow<ContactState> = combine(
        person,
        choices,
        policy,
        phone,
        telecom.sims,
    ) { shown, own, rules, device, sims ->
        val number = (shown as? Load.Ready)?.value?.primaryNumber?.number
        ContactState(
            person = shown,
            prefs = own.prefs,
            sims = sims,
            // The sample phone calls with its first SIM unless another is chosen.
            sim = own.prefs?.sim ?: if (origin == DataOrigin.Sample) sims.firstOrNull()?.id else null,
            customPortrait = own.customPortrait,
            sound = own.sound,
            guess = number?.let { RecordingRegions.guessFromNumber(it.raw, listOf(rules.region)) },
            noteEdited = own.noteEdited,
            alwaysRecord = rules.alwaysRecord,
            unknownCallers = rules.unknownCallers,
            features = device.features,
            access = device.access,
            calls = device.calls,
        )
    }.combine(spam) { page, marked ->
        val shown = (page.person as? Load.Ready)?.value
        page.copy(spam = shown?.numbers.orEmpty().any { likelySpam(shown, it.number, marked) })
    }.asState(ContactState())

    fun retry() = retry.again()

    fun call(number: PhoneNumber) {
        val person = id ?: return
        // Never waits for anything: the choice of SIM is the one already on the page.
        val sim = state.value.prefs?.sim
        viewModelScope.launch { caller.call(number, sim, person).event?.let(::emit) }
    }

    fun message(number: PhoneNumber) = onThePhone(ExternalRequest.SendText(number))

    fun video() = emit(PageEvent.Say(R.string.everyday_not_enabled))

    /** Opens the contact in the contacts app, or offers to add a number that is not a contact. */
    fun edit() {
        val shown = (state.value.person as? Load.Ready)?.value ?: return
        if (shown is Contact) {
            onThePhone(ExternalRequest.EditContact(shown.id))
        } else {
            shown.primaryNumber?.let { onThePhone(ExternalRequest.AddToContact(it.number)) }
        }
    }

    // A sample page does nothing with the phone's own apps.
    private fun onThePhone(request: ExternalRequest) = emit(
        if (origin == DataOrigin.Sample) {
            PageEvent.Say(R.string.everyday_not_enabled)
        } else {
            PageEvent.External(request)
        },
    )

    fun setFavorite(favorite: Boolean) {
        val person = id ?: return
        save(R.string.everyday_contact_favorite_failed) {
            data.contacts.setFavorite(person, favorite)
            // The phone may refuse without saying so, such as without the permission to write.
            val now = data.contacts.person(person).first() as? Contact
            if (now != null && now.favorite != favorite) {
                emit(PageEvent.Say(R.string.everyday_contact_favorite_failed))
            }
        }
    }

    private fun update(change: (PersonPrefs) -> PersonPrefs, done: () -> Unit = {}) {
        val person = id ?: return
        save {
            data.personPrefs.update(person, change)
            done()
        }
    }

    fun chooseSim(sim: SimId?) = update({ it.copy(sim = sim) })

    fun chooseRegion(region: RegionCode?) = update({ it.copy(region = region) })

    fun setNote(text: String) = update({ it.copy(note = text.trim()) }) { noteEdited.value = true }

    /** Whether blocking a number does anything: on the sample, or once blocking is enabled. */
    fun canBlock(): Boolean = origin == DataOrigin.Sample ||
        features.state(FeatureId.Blocking).value == CapabilityState.Available

    /** Adds [number] to the blocked numbers and shows them. */
    fun block(number: PhoneNumber) {
        if (!canBlock()) {
            emit(PageEvent.Say(R.string.everyday_not_enabled))
            return
        }
        save {
            data.rules.update { config ->
                if (number in config.blockedNumbers) {
                    config
                } else {
                    config.copy(blockedNumbers = config.blockedNumbers + number)
                }
            }
            emit(PageEvent.Open(Destination.of(Page.Blocking)))
        }
    }
}
