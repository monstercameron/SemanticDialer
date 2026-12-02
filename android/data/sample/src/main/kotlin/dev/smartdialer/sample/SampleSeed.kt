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
import dev.smartdialer.ui.data.SampleDay
import dev.smartdialer.ui.data.SampleTime
import java.time.Duration
import java.time.Instant
import java.time.temporal.TemporalAdjusters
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

/** Turns the sample's days, such as yesterday, into times before now. */
internal class SampleDays(private val time: TimeSource) {
    private val today = time.now().atZone(time.zone()).toLocalDate()

    fun at(moment: SampleTime): Instant {
        val date = when (val day = moment.day) {
            is SampleDay.Ago -> today.minusDays(day.days.toLong())

            // One of the seven days from two days ago back is the wanted day of the week.
            is SampleDay.Last -> today.minusDays(2).with(TemporalAdjusters.previousOrSame(day.weekday))

            is SampleDay.On -> day.date
        }
        return date.atTime(moment.clock).atZone(time.zone()).toInstant()
    }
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
            emails = listOf("${it.name.substringBefore(' ').lowercase(Locale.ROOT)}@example.com"),
        )
    }

    // A blocked caller's number is not in the contacts.
    fun numberOf(name: String): String = SampleData.recents.firstOrNull { it.name == name }?.blockedNumber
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
        val record = records.firstOrNull { recent.recorded && it.name == recent.name }
        val kind = kinds.getValue(recent.type)
        val startedAt = days.at(record?.startedAt ?: recent.at)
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
        SeedMessage(
            message.name,
            VoiceMessage(
                id = MessageId(sampleId("message-${message.name}")),
                party = party(message.name),
                receivedAt = days.at(message.at),
                duration = Duration.ofSeconds(message.seconds.toLong()),
                origin = message.origin,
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
