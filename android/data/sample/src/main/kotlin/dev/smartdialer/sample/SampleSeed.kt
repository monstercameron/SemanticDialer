/*
 * The invented data that AppState does not hold: contacts, the call history and messages, read
 * from SampleData and turned into model types.
 */
package dev.smartdialer.sample

import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.Contact
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.MessageOrigin
import dev.smartdialer.model.NumberKind
import dev.smartdialer.model.NumberList
import dev.smartdialer.model.NumberListKind
import dev.smartdialer.model.Party
import dev.smartdialer.model.Person
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonNumber
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.SAMPLE_ID_PREFIX
import dev.smartdialer.model.UnsavedPerson
import dev.smartdialer.model.VoiceMessage
import dev.smartdialer.ui.data.CallStore
import dev.smartdialer.ui.data.CallType
import dev.smartdialer.ui.data.PlaceStore
import dev.smartdialer.ui.data.SampleData
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** A call in the history. [place] is a place key; its name is looked up when the call is read. */
internal data class SeedCall(val entry: CallEntry, val place: String? = null)

/** A message, with the sender's key under which AppState notes that it was deleted. */
internal data class SeedMessage(val sender: String, val message: VoiceMessage)

/** The sample data kept outside AppState. The default is none. */
internal data class SampleSeed(
    val people: List<Person> = emptyList(),
    val calls: List<SeedCall> = emptyList(),
    val messages: List<SeedMessage> = emptyList(),
    /** Contact notes shown until the user writes their own, by person key. */
    val notes: Map<String, String> = emptyMap(),
    val numberLists: List<NumberList> = emptyList(),
    /** The names of the places AppState starts with, by place key. */
    val placeNames: Map<String, String> = emptyMap(),
)

private val clockFormat = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
private const val EARLIER_DAYS = 14L

/** Turns the sample texts, such as "Yesterday" and "3:05 PM", into times before now. */
internal class SampleDays(private val time: TimeSource) {
    private val today = time.now().atZone(time.zone()).toLocalDate()

    /** [day] is "Today", "Yesterday" or a short weekday; [clock] is like "2:14 PM", or noon. */
    fun at(day: String, clock: String = ""): Instant {
        val ago = when (day) {
            "Today" -> 0L

            "Yesterday" -> 1L

            else -> (2L..8L).firstOrNull {
                today.minusDays(it).dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.US) == day
            } ?: EARLIER_DAYS
        }
        val local = runCatching { LocalTime.parse(clock, clockFormat) }.getOrDefault(LocalTime.NOON)
        return today.minusDays(ago).atTime(local).atZone(time.zone()).toInstant()
    }

    /** A call record's text, such as "Fri, 10:20 AM". */
    fun parse(whenText: String): Instant = at(whenText.substringBefore(", "), whenText.substringAfter(", ", ""))
}

private val kinds = mapOf(
    CallType.Incoming to CallKind.Incoming,
    CallType.Outgoing to CallKind.Outgoing,
    CallType.Missed to CallKind.Missed,
    CallType.Screened to CallKind.Screened,
    CallType.Blocked to CallKind.Blocked,
)

/** How long an answered sample call without a record lasted. */
private val answered: Duration = Duration.ofSeconds(63)

private fun sampleId(key: String) = SAMPLE_ID_PREFIX + key

internal fun sampleSeed(time: TimeSource): SampleSeed {
    val days = SampleDays(time)
    val records = CallStore().calls
    val contacts = SampleData.contacts.map {
        Contact(
            PersonId(sampleId(it.name)),
            it.name,
            listOf(PersonNumber(PhoneNumber(it.number), NumberKind.Mobile)),
            it.favorite,
        )
    }

    // A blocked call keeps its number in the note.
    fun numberOf(name: String): String = SampleData.recents.firstOrNull { it.name == name }?.note
        ?.takeIf { it.startsWith("Blocked ") }?.removePrefix("Blocked ")
        ?: SampleData.numberOf(name)

    val named = SampleData.recents.map { it.name } + SampleData.messages.map { it.name } + records.map { it.name }
    val others = (named.distinct() - SampleData.contacts.map { it.name }.toSet()).map { name ->
        val number = numberOf(name)
        UnsavedPerson(
            PersonId(sampleId(name)),
            listOf(PersonNumber(PhoneNumber(number))),
            name.takeIf { it != number },
        )
    }

    fun party(name: String) = Party.Known(PhoneNumber(numberOf(name)), PersonId(sampleId(name)))

    val calls = SampleData.recents.flatMapIndexed { index, recent ->
        val record = records.firstOrNull { recent.note == "Recorded" && it.name == recent.name }
        val kind = kinds.getValue(recent.type)
        // An "Older" entry gives its weekday where the others give a time.
        val startedAt = when {
            record != null -> days.parse(record.whenText)
            recent.day == "Older" -> days.at(recent.time)
            else -> days.at(recent.day, recent.time)
        }
        val duration = when {
            record != null -> Duration.ofSeconds(record.seconds.toLong())
            kind == CallKind.Incoming || kind == CallKind.Outgoing -> answered
            else -> Duration.ZERO
        }
        List(recent.count) { repeat ->
            val key = record?.id ?: ("recent-$index" + if (repeat > 0) "-$repeat" else "")
            SeedCall(
                CallEntry(
                    CallId(sampleId(key)),
                    party(recent.name),
                    kind,
                    startedAt.minusSeconds(repeat * 180L),
                    duration,
                ),
                recent.placeId,
            )
        }
    }

    val messages = SampleData.messages.map { message ->
        // The history says when the same people called.
        val clock = SampleData.recents.firstOrNull { it.name == message.name && it.day == message.time }?.time
        val (minutes, seconds) = message.length.split(':').map(String::toLong)
        SeedMessage(
            message.name,
            VoiceMessage(
                id = MessageId(sampleId("message-${message.name}")),
                party = party(message.name),
                receivedAt = days.at(message.time, clock.orEmpty()),
                duration = Duration.ofMinutes(minutes).plusSeconds(seconds),
                origin = when (message.name) {
                    "Clinic Front Desk" -> MessageOrigin.TakenHere
                    "(707) 555-0190" -> MessageOrigin.Screened
                    else -> MessageOrigin.CarrierVoicemail
                },
                unread = message.unread,
                transcript = message.text,
            ),
        )
    }

    return SampleSeed(
        people = contacts + others,
        calls = calls,
        messages = messages,
        notes = mapOf("Ada Okafor" to "Prefers afternoons"),
        numberLists = listOf(
            NumberList(NumberListKind.Spam, "spam-list.csv", time.now().minus(Duration.ofDays(12)), 41_200),
        ),
        placeNames = PlaceStore().places.associate { it.id to it.name },
    )
}
