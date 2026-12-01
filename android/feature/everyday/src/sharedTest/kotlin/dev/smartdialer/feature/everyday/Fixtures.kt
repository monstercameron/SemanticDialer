// Invented people and calls. Numbers use the fictional 555-01xx range.

package dev.smartdialer.feature.everyday

import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.CallNotes
import dev.smartdialer.model.ConsentRecord
import dev.smartdialer.model.Contact
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.MessageOrigin
import dev.smartdialer.model.NumberKind
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonNumber
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Recording
import dev.smartdialer.model.RecordingId
import dev.smartdialer.model.SavedCall
import dev.smartdialer.model.VoiceMessage
import dev.smartdialer.testing.capability.FakeFeatureRegistry
import dev.smartdialer.testing.data.FakeRepositories
import java.time.Duration
import java.time.Instant

/** Noon UTC on a Tuesday. */
val NOW: Instant = Instant.parse("2026-12-01T12:00:00Z")

fun contact(key: String, name: String, number: String, favorite: Boolean = false, prefix: String = "") = Contact(
    PersonId(prefix + key),
    name,
    listOf(PersonNumber(PhoneNumber(number), NumberKind.Mobile)),
    favorite,
)

val ADA = contact("ada", "Ada Okafor", "(415) 555-0112", favorite = true)
val BEN = contact("ben", "Ben Alvarez", "(415) 555-0134")

fun call(id: String, person: Contact, kind: CallKind, ago: Duration, duration: Duration = Duration.ofSeconds(63)) =
    CallEntry(
        CallId(id),
        Party.Known(person.numbers.first().number, person.id),
        kind,
        NOW.minus(ago),
        duration,
    )

fun recording(call: CallEntry, length: Duration = Duration.ofSeconds(252)) = Recording(
    RecordingId("recording-${call.id.value}"),
    call.id,
    call.startedAt,
    length,
    FileRef("audio-${call.id.value}"),
    ConsentRecord.NoNotice(Duration.ZERO),
)

fun notes(call: CallEntry, summary: List<String> = emptyList(), note: String = "") = CallNotes(
    call.id,
    SavedCall(call.party, call.startedAt, call.duration),
    summary = summary,
    note = note,
)

fun message(id: String, call: CallEntry, text: String) = VoiceMessage(
    MessageId(id),
    call.party,
    call.startedAt,
    Duration.ofSeconds(38),
    MessageOrigin.TakenHere,
    transcript = text,
)

/** Every feature a page asks about, available. */
fun allAvailable() = FakeFeatureRegistry(FeatureId.entries.associateWith { CapabilityState.Available })

/**
 * Two contacts, a recorded call today, a missed call with a message yesterday and an older call.
 */
suspend fun filledRepositories(origin: DataOrigin = DataOrigin.Real): FakeRepositories {
    val fakes = FakeRepositories(origin, now = { NOW })
    fakes.contacts.put(ADA)
    fakes.contacts.put(BEN)
    val recorded = call("recorded", ADA, CallKind.Incoming, Duration.ofHours(2))
    val missed = call("missed", BEN, CallKind.Missed, Duration.ofDays(1))
    val older = call("older", BEN, CallKind.Outgoing, Duration.ofDays(4))
    listOf(recorded, missed, older).forEach(fakes.callLog::put)
    fakes.recordings.put(recording(recorded))
    fakes.notes.create(recorded.id, SavedCall(recorded.party, recorded.startedAt, recorded.duration, "Ada Okafor"))
    fakes.messages.put(message("message", missed, "Please call us back."))
    return fakes
}
