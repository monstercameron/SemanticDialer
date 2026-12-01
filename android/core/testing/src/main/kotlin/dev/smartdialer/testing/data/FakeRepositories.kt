package dev.smartdialer.testing.data

import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.data.SettingsStores
import dev.smartdialer.model.AppearanceSettings
import dev.smartdialer.model.BackupSettings
import dev.smartdialer.model.GestureSettings
import dev.smartdialer.model.PlaceSettings
import dev.smartdialer.model.RecordingRuleSettings
import dev.smartdialer.model.RecordingSettings
import dev.smartdialer.model.ReplySettings
import dev.smartdialer.model.RingSettings
import dev.smartdialer.model.ScreeningSettings
import dev.smartdialer.model.TakeMessageSettings
import java.time.Instant

/** Default settings kept in memory. */
fun fakeSettingsStores() = SettingsStores(
    appearance = FakeSettingsStore(AppearanceSettings()),
    ring = FakeSettingsStore(RingSettings()),
    gestures = FakeSettingsStore(GestureSettings()),
    screening = FakeSettingsStore(ScreeningSettings()),
    takeMessage = FakeSettingsStore(TakeMessageSettings()),
    replies = FakeSettingsStore(ReplySettings()),
    recording = FakeSettingsStore(RecordingSettings()),
    recordingRules = FakeSettingsStore(RecordingRuleSettings()),
    places = FakeSettingsStore(PlaceSettings()),
    backup = FakeSettingsStore(BackupSettings()),
)

/**
 * A complete set of empty fakes. Put data in through the fakes here, and give the code under test
 * [repositories], which for a real [origin] refuses sample ids. [now] dates imports.
 */
class FakeRepositories(val origin: DataOrigin = DataOrigin.Real, now: () -> Instant = { Instant.EPOCH }) {
    private val settings = fakeSettingsStores()
    val contacts = FakeContactRepository()
    val callLog = FakeCallLogRepository(contacts)
    val recordings = FakeRecordingRepository()
    val transcripts = FakeTranscriptRepository(recordings)
    val notes = FakeCallNotesRepository(transcripts)
    val messages = FakeMessageRepository()
    val personPrefs = FakePersonPrefsRepository()
    val rules = FakeRuleRepository(now)
    val places = FakePlaceRepository(settings.places)
    val portraits = FakePortraitRepository()
    val sounds = FakeSoundRepository(settings.ring, personPrefs)

    val repositories = Repositories(
        origin = origin,
        contacts = contacts,
        callLog = callLog,
        notes = notes,
        transcripts = transcripts,
        recordings = recordings,
        messages = messages,
        personPrefs = personPrefs,
        rules = rules,
        places = places,
        portraits = portraits,
        sounds = sounds,
        settings = settings,
    )
}
