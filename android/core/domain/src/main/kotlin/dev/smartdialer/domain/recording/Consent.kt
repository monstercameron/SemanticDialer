/*
 * Recording consent: whether a call may be recorded, and the one way to get permission to do it
 * (DECISIONS.md, ARCHITECTURE.md section 3). Information only, not legal advice.
 *
 * When anything needed is missing or unreadable, the answer is no recording.
 */
package dev.smartdialer.domain.recording

import dev.smartdialer.model.ConsentAction
import dev.smartdialer.model.ConsentRule
import dev.smartdialer.model.ConsentSide
import dev.smartdialer.model.NoticeOccasion
import dev.smartdialer.model.Party
import dev.smartdialer.model.Place
import dev.smartdialer.model.RecordingRuleSettings
import dev.smartdialer.model.RegionCode

/**
 * What the app says before recording. Staying on the line afterwards is not a spoken yes. A greeting
 * may be added before it, never in place of it.
 */
const val RECORDING_NOTICE = "This call is about to be recorded. If you don’t agree, please hang up now."

/**
 * Countries where a call is not recorded even after a notice, whatever is set: the owner's choice.
 * Australia, including the codes of its external territories.
 */
val RECORDING_OFF_COUNTRIES: Set<String> = setOf("AU", "CC", "CX", "HM", "NF")

/** A saved value that was read, or could not be. Unreadable is never replaced by a default. */
sealed interface Reading<out T> {
    data class Value<T>(val value: T) : Reading<T>

    data object Unreadable : Reading<Nothing>
}

/** Where the user is. */
data class Whereabouts(
    /** Every saved place the user is at now. Places can overlap, and each one counts. */
    val places: List<Place> = emptyList(),
    /** The state or country the phone is in, if it is known some other way. */
    val region: RegionCode? = null,
)

/** One of the other people on a call. */
data class RemoteParty(
    val party: Party,
    /** The region the user set for them. It can only make the rule stricter. */
    val setRegion: Reading<RegionCode?>,
)

/** Everything the recording rules depend on. */
data class ConsentInput(
    /** Everyone else on the call. Empty counts as someone unknown. */
    val others: List<RemoteParty>,
    val whereabouts: Reading<Whereabouts>,
    val settings: Reading<RecordingRuleSettings>,
    /** An emergency call, or a callback after one. Never recorded. */
    val emergency: Boolean,
    /** True only after a test on this phone proved that speech reaches the other person. */
    val canSpeakNotice: Boolean = false,
    /** Screening and taking a message always give the notice, even where none would be needed. */
    val occasion: NoticeOccasion = NoticeOccasion.Recording,
)

/** Why the rules came out as they did. */
sealed interface ConsentReason {
    data object EveryoneOneParty : ConsentReason

    data object SomeoneUnknown : ConsentReason

    data object SomeoneNeedsEveryone : ConsentReason

    /** Not every side is one-party, and "do not record" was chosen for the one-party ones. */
    data object SomeoneOneParty : ConsentReason

    data object EmergencyCall : ConsentReason

    /** Settings, places or a contact's region could not be read. */
    data object Unreadable : ConsentReason

    data class NeverRecordPlace(val place: Place) : ConsentReason

    data class RecordingOffRegion(val region: RegionCode) : ConsentReason

    data object CannotSpeakNotice : ConsentReason
}

/** What may be done about recording a call. */
data class ConsentDecision(
    /** The strictest rule among [sides]. Disputed counts as everyone. */
    val level: ConsentRule,
    val sides: List<ConsentSide>,
    val action: ConsentAction,
    val reason: ConsentReason,
)

/** Applies the recording rules. Being allowed to record is not permission: see [RecordingGrant]. */
fun interface ConsentPolicy {
    fun evaluate(input: ConsentInput): ConsentDecision
}
