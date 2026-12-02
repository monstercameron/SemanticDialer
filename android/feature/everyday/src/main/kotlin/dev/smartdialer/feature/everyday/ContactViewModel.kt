package dev.smartdialer.feature.everyday

import androidx.annotation.StringRes
import androidx.lifecycle.viewModelScope
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.capability.FeatureRegistry
import dev.smartdialer.domain.data.ContactDraft
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.EditableNumber
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.data.followMerge
import dev.smartdialer.domain.recording.RecordingRegions
import dev.smartdialer.domain.telecom.TelecomGateway
import dev.smartdialer.domain.telecom.VideoBlocker
import dev.smartdialer.domain.telecom.VideoResult
import dev.smartdialer.model.Contact
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.PersonScreening
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RegionCode
import dev.smartdialer.model.SimId
import dev.smartdialer.model.SoundCatalog
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.Page
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Why a video call cannot be made, in words. */
@get:StringRes
internal val VideoBlocker.words: Int
    get() = when (this) {
        VideoBlocker.NotDefaultDialer -> R.string.everyday_video_not_default
        VideoBlocker.NoPhonePermission -> R.string.everyday_video_no_permission
        VideoBlocker.EmergencyNumber -> R.string.everyday_video_emergency
        VideoBlocker.NoVideoAccount -> R.string.everyday_video_no_account
        VideoBlocker.SimWithoutVideo -> R.string.everyday_video_sim
        VideoBlocker.NotSupported -> R.string.everyday_video_unsupported
    }

/**
 * The page about one person, [id], or about nobody when null. [deviceRegion] is the country the
 * phone is in, used to read their number when no place says where the user is.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class ContactViewModel(
    private val id: PersonId?,
    private val data: Repositories,
    private val telecom: TelecomGateway,
    private val features: FeatureRegistry,
    private val deviceRegion: RegionCode?,
    spam: SpamCheck = SpamCheck.None,
) : PageViewModel() {
    private val origin = data.origin
    private val caller = Caller(origin, telecom)
    private val retry = Retry()
    private val noteEdited = MutableStateFlow(false)

    // A sample page changes nothing on the phone.
    private val manager = data.contacts.manager.takeIf { origin == DataOrigin.Real }

    val changes = ContactChanges(viewModelScope, manager, data::followMerge) { emit(PageEvent.Say(it)) }

    /** Whether this contact can be merged with another. */
    val canMerge: Boolean get() = manager != null

    /** The contacts this one could be merged with. */
    val others: Flow<List<Contact>> =
        data.contacts.contacts().orElse(emptyList()).map { all -> all.filter { it.id != id } }

    private val wantsVideo = MutableStateFlow<PhoneNumber?>(null)

    /** A video call that can be made once the camera may be used. */
    val videoWanted: StateFlow<PhoneNumber?> = wantsVideo.asStateFlow()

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

    private val rttChecks = MutableStateFlow(0)

    /** Whether the number the page calls can be called with real-time text now. */
    private val rttOffered: Flow<Boolean> = combine(person, prefs, telecom.sims, rttChecks) { shown, own, _, check ->
        Triple((shown as? Load.Ready)?.value?.primaryNumber?.number, own?.sim, check)
    }
        .mapLatest { (number, sim) -> number != null && telecom.offersRtt(number, sim) }
        .onStart { emit(false) }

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
    }
        .withSpam(spam) { page ->
            (page.person as? Load.Ready)?.value?.numbers.orEmpty().map { it.number }.toSet()
        }
        .map { (page, marked) ->
            val shown = (page.person as? Load.Ready)?.value
            page.copy(spam = shown?.numbers.orEmpty().any { likelySpam(shown, it.number, marked) })
        }
        .combine(rttOffered) { page, offered -> page.copy(rtt = offered) }
        .asState(ContactState())

    fun retry() = retry.again()

    fun call(number: PhoneNumber) {
        val person = id ?: return
        // A contact's call never waits: its choice of SIM is the one already on the page.
        val sim = state.value.prefs?.sim
        viewModelScope.launch {
            val chosen = caller.simFor(number, person, sim, data) {
                emit(PageEvent.Say(R.string.everyday_keypad_sim_unknown))
            }
            caller.call(number, chosen, person).event?.let(::emit)
        }
    }

    fun message(number: PhoneNumber) = onThePhone(ExternalRequest.SendText(number))

    fun email(address: String) = onThePhone(ExternalRequest.SendEmail(address))

    /** The SIM a call from this page goes out with, found as for an ordinary call. */
    private suspend fun outgoingSim(number: PhoneNumber, unknown: () -> Unit = {}): SimId? {
        val chosen = state.value.prefs?.sim
        val person = id ?: return chosen
        return caller.simFor(number, person, chosen, data, unknown)
    }

    /** Looks again at whether real-time text is offered: the network and settings may have changed. */
    fun checkRtt() = rttChecks.update { it + 1 }

    /** Calls [number] with real-time text from the start, or says why not. */
    fun callWithText(number: PhoneNumber) {
        viewModelScope.launch {
            val sim = outgoingSim(number) { emit(PageEvent.Say(R.string.everyday_keypad_sim_unknown)) }
            telecom.callWithRtt(number, sim).event?.let(::emit)
        }
    }

    /** Starts a video call with [number] where Telecom and the account allow it, or says why not. */
    fun video(number: PhoneNumber) {
        if (origin == DataOrigin.Sample) {
            emit(PageEvent.Say(R.string.everyday_video_sample))
            return
        }
        viewModelScope.launch {
            asking {
                val sim = outgoingSim(number) { emit(PageEvent.Say(R.string.everyday_keypad_sim_unknown)) }
                val blocker = telecom.videoBlocker(number, sim)
                if (blocker != null) emit(PageEvent.Say(blocker.words)) else wantsVideo.value = number
            }
        }
    }

    /** Goes on with the video call that was wanted, now that the camera question is answered. */
    fun startVideo(cameraAllowed: Boolean) {
        val number = wantsVideo.value ?: return
        wantsVideo.value = null
        if (!cameraAllowed) {
            emit(PageEvent.Say(R.string.everyday_video_no_camera))
            return
        }
        viewModelScope.launch {
            asking {
                when (val result = telecom.placeVideo(number, outgoingSim(number))) {
                    VideoResult.Placed -> Unit
                    is VideoResult.Refused -> emit(PageEvent.Say(result.blocker.words))
                    VideoResult.Failed -> emit(PageEvent.Say(R.string.everyday_video_failed))
                }
            }
        }
    }

    private suspend fun asking(request: suspend () -> Unit) {
        try {
            request()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failed: RuntimeException) {
            emit(PageEvent.Say(R.string.everyday_video_failed))
        }
    }

    /**
     * Opens the editor for the contact, or for a new one holding this number. Where this app cannot
     * write contacts, the contacts app is opened instead.
     */
    fun edit() {
        val shown = (state.value.person as? Load.Ready)?.value ?: return
        val manager = manager
        if (manager == null) {
            handOver()
        } else if (shown is Contact) {
            viewModelScope.launch {
                val draft = try {
                    manager.draft(shown.id)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
                if (draft == null) handOver() else changes.start(draft)
            }
        } else {
            val numbers = shown.numbers.map { EditableNumber(it.number.raw, it.kind) }
            changes.start(ContactDraft(name = shown.name.orEmpty(), numbers = numbers))
        }
    }

    /** Saves the editor's contact and shows it, whatever its id has become. */
    fun saveContact() = changes.save(::show)

    /** Joins this contact with [other] and shows the result. */
    fun mergeWith(other: PersonId) {
        val person = id ?: return
        changes.merge(listOf(person, other), ::show)
    }

    private fun show(saved: PersonId?) {
        if (saved != null && saved != id) emit(PageEvent.Replace(Destination.Contact(saved)))
    }

    /** Opens the contact in the contacts app, or offers to add a number that is not a contact. */
    fun handOver() {
        val shown = (state.value.person as? Load.Ready)?.value ?: return
        changes.cancel()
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

    fun chooseScreening(choice: PersonScreening?) = update({ it.copy(screening = choice) })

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
