// What the page about one person shows, as data.

package dev.smartdialer.feature.everyday

import androidx.compose.runtime.Immutable
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.model.Person
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.RegionCode
import dev.smartdialer.model.RingMode
import dev.smartdialer.model.RingSettings
import dev.smartdialer.model.Sim
import dev.smartdialer.model.SimId
import dev.smartdialer.model.SoundCatalog
import dev.smartdialer.model.UnknownCallerAction

/** How one person's calls ring: the mode and the names of the tone and vibration, where known. */
internal data class SoundSummary(
    val mode: RingMode = RingMode.Both,
    val tone: String? = null,
    val vibration: String? = null,
)

/** The summary of [prefs] over the choices for everyone. */
internal fun soundSummary(everyone: RingSettings, prefs: PersonPrefs, catalog: SoundCatalog): SoundSummary {
    val ring = everyone.withChoicesOf(prefs.sound)
    val mode = ring.mode
    return SoundSummary(
        mode = mode,
        tone = catalog.tones.firstOrNull { it.id == ring.tone }?.name
            .takeIf { mode == RingMode.Both || mode == RingMode.Ring },
        vibration = catalog.patterns.firstOrNull { it.id == ring.pattern }?.name
            .takeIf { mode == RingMode.Both || mode == RingMode.Vibrate },
    )
}

/** The settings pages reached from a contact, each with the feature it belongs to. */
internal val contactFeatures = listOf(
    FeatureId.Portraits,
    FeatureId.Ringtones,
    FeatureId.Recording,
    FeatureId.ManualScreening,
)

@Immutable
internal data class ContactState(
    /** The person, or a ready null when there is nobody to show. */
    val person: Load<Person?> = Load.Loading,
    val prefs: PersonPrefs? = null,
    val sims: List<Sim> = emptyList(),
    /** The SIM calls to them will use, or null for the phone's own choice. */
    val sim: SimId? = null,
    val customPortrait: Boolean = false,
    val sound: SoundSummary = SoundSummary(),
    /** A guess of where they are, from their number. */
    val guess: RegionCode? = null,
    /** The note was changed on this page since the app started. */
    val noteEdited: Boolean = false,
    val alwaysRecord: Boolean = false,
    val unknownCallers: UnknownCallerAction = UnknownCallerAction.Ask,
    /** The state of each of [contactFeatures]; sample pages have them all. */
    val features: Map<FeatureId, CapabilityState> = emptyMap(),
    val access: CapabilityState = CapabilityState.Paused(PauseReason.Unknown),
    val calls: CapabilityState = CapabilityState.Available,
    /** One of their numbers is marked as likely spam, and they are not a contact. */
    val spam: Boolean = false,
    /** Their number can be called with real-time text from the start. */
    val rtt: Boolean = false,
)
