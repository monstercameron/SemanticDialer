// Every feature's switch, requirements and checks, in one place. "Needs" in BUILD-LIST.md gives
// the requirements. Turn a switch on only after the feature's "done when" check has passed, and
// give it its probes then.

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
    fun on(id: FeatureId, vararg checks: CapabilityProbe) = FeatureSpec(id, enabled = true, probes = checks.toList())

    fun off(id: FeatureId, vararg requires: FeatureId) = FeatureSpec(id, enabled = false, requires = requires.toSet())

    return listOf(
        // Real calls, made and shown by `phone/`.
        on(FeatureId.Calls, probes.defaultDialer(), probes.permissions(CALL_PERMISSIONS)),
        off(FeatureId.CallAudio, FeatureId.Calls),
        // The phone's contacts and call history. On, because the data is read for real; screens
        // show it as they move to the repositories. Reading it needs no phone app role, so this
        // does not require Calls, although the build order puts it after.
        on(FeatureId.Recents, probes.permissions(DATA_READ_PERMISSIONS, alsoAsk = DATA_WRITE_PERMISSIONS)),
        off(FeatureId.Gestures, FeatureId.Calls),
        off(FeatureId.Portraits, FeatureId.Recents),
        off(FeatureId.Ringtones, FeatureId.Recents),
        off(FeatureId.Vibration, FeatureId.Ringtones),
        off(FeatureId.Blocking, FeatureId.Calls),
        off(FeatureId.SpamLists, FeatureId.Blocking),
        off(FeatureId.Places, FeatureId.Recents),
        off(
            FeatureId.Backup,
            FeatureId.Portraits,
            FeatureId.Ringtones,
            FeatureId.Vibration,
            FeatureId.Blocking,
            FeatureId.SpamLists,
            FeatureId.Places,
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
        off(FeatureId.CallerNames, FeatureId.SpamLists),
        off(FeatureId.VisualVoicemail, FeatureId.Recents),
        off(FeatureId.Translation, FeatureId.Transcripts, FeatureId.TypeToSpeak),
    )
}
