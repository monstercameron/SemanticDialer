// The facts recording depends on, apart from the calls themselves, and the plain decisions made
// from them. Whether a call may be recorded is decided only by core:domain's recording rules.

package dev.smartdialer.recording

import dev.smartdialer.domain.location.CurrentPlace
import dev.smartdialer.domain.location.LocationProblem
import dev.smartdialer.domain.location.PlaceFinding
import dev.smartdialer.domain.location.PlaceResolution
import dev.smartdialer.domain.recording.ConsentInput
import dev.smartdialer.domain.recording.Reading
import dev.smartdialer.feature.calls.captions.CaptionsUi
import dev.smartdialer.feature.calls.recording.RecordingPause
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.RecordingRuleSettings
import dev.smartdialer.model.RecordingSettings
import dev.smartdialer.model.RegionCode
import dev.smartdialer.model.VoiceId
import dev.smartdialer.platform.audio.CallOutput
import dev.smartdialer.platform.audio.shizuku.ShizukuState

/** The saved choices behind recording, as they are now. */
internal data class SavedFacts(
    /** False when the saved data cannot be used, so that there is nowhere to keep a recording. */
    val usable: Boolean,
    val rules: Reading<RecordingRuleSettings>,
    val settings: Reading<RecordingSettings>,
    val places: Reading<List<Place>>,
    /** The place the user says they are at. */
    val chosen: PlaceId? = null,
    /** Whether calls are tagged with the place they were made at. */
    val tagging: Boolean = true,
    /** The voice that speaks the notice. Null is the phone's own offline voice. */
    val voice: VoiceId? = null,
)

/** What is known about one of the other people. */
internal data class PartyFacts(
    val person: PersonId?,
    val contact: Boolean,
    val name: String?,
    val region: Reading<RegionCode?>,
) {
    companion object {
        /** Someone whose number is hidden: nobody the user knows, with no region set. */
        val Hidden = PartyFacts(person = null, contact = false, name = null, region = Reading.Value(null))
    }
}

/** What tests on this phone and the state of Shizuku allow with call audio now. */
internal data class PhoneAudioFacts(
    val shizuku: ShizukuState,
    /**
     * The outputs on which both sides of the calls there are now can be captured: proven for their
     * SIM, network and device, on this system and this Shizuku. Empty without a call.
     */
    val record: Set<CallOutput> = emptySet(),
    /** The outputs on which speech is known to reach the other people of the calls there are now. */
    val speak: Set<CallOutput> = emptySet(),
    /** The outputs on which the other people of the calls there are now can be captured. */
    val hear: Set<CallOutput> = emptySet(),
)

/** Why recording cannot be used on a call heard on [output], or null when it can. */
internal fun recordingPause(
    saved: SavedFacts,
    phone: PhoneAudioFacts,
    output: CallOutput,
    testing: Boolean,
): RecordingPause? = when {
    !saved.usable -> RecordingPause.SavedData
    phone.shizuku == ShizukuState.NoPermission -> RecordingPause.ShizukuNotAllowed
    phone.shizuku != ShizukuState.Ready -> RecordingPause.ShizukuNotRunning
    testing -> RecordingPause.Testing
    phone.record.isEmpty() -> RecordingPause.NotTested
    output !in phone.record -> RecordingPause.OutputNotTested
    else -> null
}

/**
 * What stands in the way of captions on a call heard on [output], or null when nothing does. Captions
 * need only to hear the other person, and a live transcription [model]; a null model is not yet known
 * of. Whether captions are allowed is decided, as for recording, by the recording rules.
 */
internal fun captionsPause(
    saved: SavedFacts,
    phone: PhoneAudioFacts,
    output: CallOutput,
    testing: Boolean,
    model: Boolean?,
): CaptionsUi? {
    val blocker = when {
        !saved.usable -> RecordingPause.SavedData
        phone.shizuku == ShizukuState.NoPermission -> RecordingPause.ShizukuNotAllowed
        phone.shizuku != ShizukuState.Ready -> RecordingPause.ShizukuNotRunning
        testing -> RecordingPause.Testing
        else -> null
    }
    if (blocker != null) return CaptionsUi.Paused(blocker)
    return when (model) {
        true -> null
        false -> CaptionsUi.NoModel
        null -> CaptionsUi.Waiting
    }
}

/**
 * Whether the user's choices ask for a call with [others] to be recorded without being asked.
 * Someone who is not a contact counts as an unknown number. Unreadable choices ask for nothing.
 */
internal fun recordsAutomatically(settings: Reading<RecordingSettings>, others: List<PartyFacts>): Boolean {
    val chosen = (settings as? Reading.Value)?.value ?: return false
    return others.any {
        (chosen.unknownNumbers && !it.contact) ||
            (chosen.allContacts && it.contact) ||
            (it.person != null && it.person in chosen.selectedPeople)
    }
}

/**
 * This input with the place the user says they are at counted as one more place they may be. It can
 * only make the rules stricter. A chosen place that cannot be found makes the whereabouts
 * unreadable, since it might be one where nothing may be recorded.
 */
internal fun ConsentInput.withChosenPlace(places: Reading<List<Place>>, chosen: PlaceId?): ConsentInput {
    val here = (whereabouts as? Reading.Value)?.value ?: return this
    if (chosen == null) return this
    val place = (places as? Reading.Value)?.value?.firstOrNull { it.id == chosen }
        ?: return copy(whereabouts = Reading.Unreadable)
    if (here.places.any { it.id == place.id }) return this
    return copy(whereabouts = Reading.Value(here.copy(places = here.places + place)))
}

/** What stands for the position when it could not be found in time. */
internal fun notFound(places: Reading<List<Place>>): PlaceFinding = PlaceFinding(
    when (places) {
        is Reading.Value -> PlaceResolution.Unavailable(LocationProblem.NoFix, places.value)
        Reading.Unreadable -> PlaceResolution.Unavailable(LocationProblem.PlacesUnreadable)
    },
)

/** Finds the places the user is at with [place], which keeps what it learned between questions. */
internal fun placeFinder(place: CurrentPlace): suspend (Reading<List<Place>>) -> PlaceFinding = { place.find(it) }
