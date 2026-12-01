// Every feature's switch, requirements and checks, in one place. "Needs" in BUILD-LIST.md gives
// the requirements. A switch is on only for a feature whose parts are wired to the real phone and
// real data; each still has its "done when" check to pass on a phone.

package dev.smartdialer.features

import android.Manifest
import dev.smartdialer.domain.capability.CapabilityProbe
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.capability.FeatureSpec

/** The permissions behind contacts and call history. Reading is needed; writing is asked with it. */
internal val DATA_READ_PERMISSIONS = setOf(Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALL_LOG)

internal val DATA_WRITE_PERMISSIONS = setOf(Manifest.permission.WRITE_CONTACTS, Manifest.permission.WRITE_CALL_LOG)

/** What placing calls needs besides the phone app role. */
internal val CALL_PERMISSIONS = setOf(Manifest.permission.CALL_PHONE, Manifest.permission.READ_PHONE_STATE)

/** One spec for each [FeatureId]. */
internal fun featureSpecs(probes: DeviceProbes): List<FeatureSpec> {
    fun on(id: FeatureId, vararg checks: CapabilityProbe, requires: Set<FeatureId> = emptySet()) =
        FeatureSpec(id, enabled = true, requires = requires, probes = checks.toList())

    fun off(id: FeatureId, vararg requires: FeatureId) = FeatureSpec(id, enabled = false, requires = requires.toSet())

    fun needing(vararg requires: FeatureId) = requires.toSet()

    return listOf(
        // Real calls, made and shown by `phone/`.
        on(FeatureId.Calls, probes.defaultDialer(), probes.permissions(CALL_PERMISSIONS)),
        // Nothing has proved what this phone allows with call audio.
        off(FeatureId.CallAudio, FeatureId.Calls),
        // The phone's contacts and call history. Reading them needs no phone app role, so this does
        // not require Calls, although the build order puts it after.
        on(FeatureId.Recents, probes.permissions(DATA_READ_PERMISSIONS, alsoAsk = DATA_WRITE_PERMISSIONS)),
        // Flip to silence, pocket protection and the appearance choices.
        on(FeatureId.Gestures, probes.savedData(), requires = needing(FeatureId.Calls)),
        on(FeatureId.Portraits, probes.savedData(), requires = needing(FeatureId.Recents)),
        // The app rings only while it is the phone app.
        on(FeatureId.Ringtones, probes.defaultDialer(), probes.savedData(), requires = needing(FeatureId.Recents)),
        on(FeatureId.Vibration, requires = needing(FeatureId.Ringtones)),
        // Contacts are never blocked, and telling that needs the contacts and the call history.
        on(
            FeatureId.Blocking,
            probes.permissions(DATA_READ_PERMISSIONS),
            probes.savedData(),
            requires = needing(FeatureId.Calls),
        ),
        on(FeatureId.SpamLists, requires = needing(FeatureId.Blocking)),
        // Saved places and where the user is. Location is asked for on the pages that use it.
        on(FeatureId.Places, probes.savedData(), requires = needing(FeatureId.Recents)),
        on(
            FeatureId.Backup,
            probes.savedData(),
            requires = needing(
                FeatureId.Portraits,
                FeatureId.Ringtones,
                FeatureId.Vibration,
                FeatureId.Blocking,
                FeatureId.SpamLists,
                FeatureId.Places,
            ),
        ),
        off(FeatureId.Recording, FeatureId.CallAudio, FeatureId.Places),
        off(FeatureId.Transcripts, FeatureId.Recording),
        off(FeatureId.Summaries, FeatureId.Transcripts),
        off(FeatureId.TakeMessage, FeatureId.Transcripts),
        off(FeatureId.ManualScreening, FeatureId.TakeMessage),
        off(FeatureId.AutoScreening, FeatureId.ManualScreening),
        off(FeatureId.TypeToSpeak, FeatureId.CallAudio),
        off(FeatureId.RecordingBackup, FeatureId.Backup, FeatureId.Summaries),
        off(FeatureId.WatchAndCar, FeatureId.Calls),
        // Names from an imported list, shown on the ringing screen with the list they come from.
        on(FeatureId.CallerNames, requires = needing(FeatureId.SpamLists)),
        off(FeatureId.VisualVoicemail, FeatureId.Recents),
        off(FeatureId.Translation, FeatureId.Transcripts, FeatureId.TypeToSpeak),
    )
}
