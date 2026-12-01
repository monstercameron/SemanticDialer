// Every feature's switch, requirements and checks, in one place. "Needs" in BUILD-LIST.md gives
// the requirements. A switch is on only for a feature whose parts are wired to the real phone and
// real data; each still has its "done when" check to pass on a phone.

package dev.smartdialer.features

import android.Manifest
import dev.smartdialer.domain.capability.CapabilityProbe
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.capability.FeatureSpec
import dev.smartdialer.model.ModelKind

/** The permissions behind contacts and call history. Reading is needed; writing is asked with it. */
internal val DATA_READ_PERMISSIONS = setOf(Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALL_LOG)

internal val DATA_WRITE_PERMISSIONS = setOf(Manifest.permission.WRITE_CONTACTS, Manifest.permission.WRITE_CALL_LOG)

/** What placing calls needs besides the phone app role. */
internal val CALL_PERMISSIONS = setOf(Manifest.permission.CALL_PHONE, Manifest.permission.READ_PHONE_STATE)

/** What the assistant needs allowed besides the phone app role. */
internal val ASSISTANT_PERMISSIONS = DATA_READ_PERMISSIONS + Manifest.permission.POST_NOTIFICATIONS

/** One spec for each [FeatureId]. */
internal fun featureSpecs(probes: DeviceProbes): List<FeatureSpec> {
    fun on(id: FeatureId, vararg checks: CapabilityProbe, requires: Set<FeatureId> = emptySet()) =
        FeatureSpec(id, enabled = true, requires = requires, probes = checks.toList())

    fun off(id: FeatureId, vararg requires: FeatureId) = FeatureSpec(id, enabled = false, requires = requires.toSet())

    fun needing(vararg requires: FeatureId) = requires.toSet()

    return listOf(
        // Real calls, made and shown by `phone/`.
        on(FeatureId.Calls, probes.defaultDialer(), probes.permissions(CALL_PERMISSIONS)),
        // Shizuku, and a test on this phone that heard both sides of a call.
        on(FeatureId.CallAudio, probes.shizuku(), probes.callCapture(), requires = needing(FeatureId.Calls)),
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
        // Where a notice is needed, the call itself also needs the notice proven.
        on(FeatureId.Recording, probes.savedData(), requires = needing(FeatureId.CallAudio, FeatureId.Places)),
        on(FeatureId.Transcripts, probes.model(ModelKind.Transcription), requires = needing(FeatureId.Recording)),
        on(FeatureId.Summaries, probes.model(ModelKind.Summary), requires = needing(FeatureId.Transcripts)),
        // The assistant: tests on this phone that heard the caller and spoke to them, a voice and a
        // live transcription model, the contacts and call history that protect contacts and
        // emergency callbacks, and notifications to bring a call back to the user.
        on(
            FeatureId.TakeMessage,
            probes.speech(),
            probes.hearing(),
            probes.model(ModelKind.Voice),
            probes.model(ModelKind.LiveTranscription),
            probes.permissions(ASSISTANT_PERMISSIONS),
            probes.savedData(),
            requires = needing(FeatureId.Transcripts),
        ),
        on(FeatureId.ManualScreening, requires = needing(FeatureId.TakeMessage)),
        on(FeatureId.AutoScreening, requires = needing(FeatureId.ManualScreening)),
        // Typed words need only speech into the call and a voice. Not CallAudio, which asks for
        // capture of both sides: a phone that can speak into calls and not record them can type.
        // The speech check covers Shizuku.
        on(
            FeatureId.TypeToSpeak,
            probes.speech(),
            probes.model(ModelKind.Voice),
            requires = needing(FeatureId.Calls),
        ),
        // The export file carries recordings, transcripts and notes, whatever this phone can record.
        on(FeatureId.RecordingBackup, probes.savedData(), requires = needing(FeatureId.Backup)),
        // Answer, decline and hang up from a watch or a car, which reach the calls through Android.
        // There is no watch app and no car screen. Not yet tried with a watch or a car.
        on(FeatureId.WatchAndCar, requires = needing(FeatureId.Calls)),
        // Names from an imported list, shown on the ringing screen with the list they come from.
        on(FeatureId.CallerNames, requires = needing(FeatureId.SpamLists)),
        // The voicemail other apps put on the phone, which Android shows to the phone app. It needs
        // no contacts: without them callers are listed by number.
        on(FeatureId.VisualVoicemail, probes.defaultDialer()),
        // Captions that can hear the caller, translated by the language model. Typed replies are
        // spoken only where type-to-speak is available.
        on(
            FeatureId.Translation,
            probes.hearing(),
            probes.model(ModelKind.LiveTranscription),
            probes.model(ModelKind.Summary),
            requires = needing(FeatureId.Calls),
        ),
    )
}
