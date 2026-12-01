// Giving what a file says about people to this phone's contacts, and the layouts of the records
// that only the export file has.

package dev.smartdialer.storage.export

import dev.smartdialer.domain.export.ContactIdentity
import dev.smartdialer.domain.export.ContactIndex
import dev.smartdialer.domain.export.HistoryCall
import dev.smartdialer.domain.export.HistoryKind
import dev.smartdialer.domain.export.HistoryLine
import dev.smartdialer.domain.export.HistoryPresentation
import dev.smartdialer.domain.export.Placement
import dev.smartdialer.domain.export.UnplacedPerson
import dev.smartdialer.domain.export.isContactKey
import dev.smartdialer.domain.export.mergePrefs
import dev.smartdialer.domain.export.placement
import dev.smartdialer.model.Contact
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RecordingRuleSettings
import dev.smartdialer.model.RecordingSettings
import dev.smartdialer.storage.db.Layout
import dev.smartdialer.storage.db.childOrNull
import dev.smartdialer.storage.db.choice
import dev.smartdialer.storage.db.long
import dev.smartdialer.storage.db.text
import dev.smartdialer.storage.db.texts
import java.time.Duration
import java.time.Instant

internal val identityLayout = Layout<ContactIdentity>(
    { mapOf("person" to it.person.value, "name" to it.name, "numbers" to it.numbers.map { number -> number.raw }) },
    { ContactIdentity(PersonId(it.text("person")), it.text("name"), it.texts("numbers").map(::PhoneNumber)) },
)

private val lineWords = Layout<HistoryLine>(
    {
        mapOf(
            "component" to it.component,
            "account" to it.accountId,
            "number" to it.number,
            "label" to it.label,
            "slot" to it.slot?.toLong(),
        )
    },
    {
        HistoryLine(
            it.text("component"),
            it.text("account"),
            it.text("number"),
            it.text("label"),
            (it.getValue("slot") as Long?)?.let(Math::toIntExact),
        )
    },
)

internal val historyLayout = Layout<HistoryCall>(
    {
        mapOf(
            "number" to it.number,
            "presentation" to it.presentation.name,
            "kind" to it.kind.name,
            "startedAt" to it.startedAt.toEpochMilli(),
            "seconds" to it.duration.seconds,
            "line" to it.line?.let(lineWords.write),
        )
    },
    {
        HistoryCall(
            it.text("number"),
            it.choice<HistoryPresentation>("presentation"),
            it.choice<HistoryKind>("kind"),
            Instant.ofEpochMilli(it.long("startedAt")),
            Duration.ofSeconds(it.long("seconds")),
            // Files before version 3 say nothing about lines.
            if ("line" in it) it.childOrNull("line", lineWords.read) else null,
        )
    },
)

/** The ids of those with choices of their own: what is about them, beyond records of calls. */
internal fun Bundle.chosenPeople(): Set<PersonId> = (
    prefs.map { it.person } + portraits.map { it.person } +
        settings.mapNotNull { it.value as? RecordingSettings }.flatMap { it.selectedPeople }
    ).toSet()

/** Every id this names a person by. */
internal fun Bundle.namedPeople(): Set<PersonId> {
    val parties = notes.map { it.call.party } + recordings.map { it.saved.party } + messages.map { it.message.party }
    return chosenPeople() + parties.mapNotNull { (it as? Party.Known)?.person }
}

/** A file's data with each person given to this phone's contacts, as far as that can be told. */
internal class Rehomed(
    val bundle: Bundle,
    val unplaced: List<UnplacedPerson>,
    val contactsUnread: Boolean,
    /** Choices about people that gave way to another entry for the same person here. */
    val combined: Int,
)

/**
 * This with its people looked up among [contacts], or as written where they cannot be read.
 *
 * Choices of someone matched move to that contact. Those of someone who cannot be placed stay under
 * the file's id, unless a contact here has that id, since they would then be that contact's. Their
 * recording region, which only restricts, also goes to everyone they may be. Where no contact here
 * has their number, the choices go to the number too, so that they hold for calls with it.
 *
 * @param rules the resulting recording choices, which say which of two regions is stricter
 */
internal fun Bundle.rehomed(contacts: List<Contact>?, rules: RecordingRuleSettings): Rehomed {
    val identities = identities.associateBy { it.person }
    val chosen = chosenPeople()
    val index = contacts?.let(::ContactIndex)
    val places: Map<PersonId, Placement> = if (index == null) {
        emptyMap()
    } else {
        namedPeople().associateWith { placement(it, identities[it], index) }
    }

    fun moved(person: PersonId): PersonId = (places[person] as? Placement.Matched)?.person ?: person

    // Not placed, though a contact here has the id: nothing may be given to it under that id.
    val withheld = places.keys.filter { it.isContactKey && index?.contact(it) != null }
        .filter { places[it] !is Placement.Matched }
        .toSet()

    fun numbersOf(person: PersonId): List<PersonId> = when (val place = places[person]) {
        is Placement.Unmatched -> place.numbers

        is Placement.Ambiguous -> place.numbers

        // Without the contacts, only a restriction is spread, below.
        else -> emptyList()
    }

    // Contacts' own entries come first, so they win over what moves in from a number.
    val ordered = prefs.sortedByDescending { it.person.isContactKey }
    val placed = ordered.flatMap { entry ->
        val free = numbersOf(entry.person)
        // A speed dial key has one holder. It goes with the number it calls where nobody here has
        // that number, and otherwise stays with the person.
        val dialled = free.associateWith { number ->
            entry.speedDial.filterValues { PersonId.ofNumber(it) == number }
        }
        val handedOn = dialled.values.flatMap { it.keys }.toSet()
        val own = listOfNotNull(
            entry.copy(person = moved(entry.person), speedDial = entry.speedDial - handedOn)
                .takeUnless { entry.person in withheld },
        )
        val numbered = free.map { entry.copy(person = it, speedDial = dialled.getValue(it)) }
        val restricted = entry.region?.let { region ->
            val possible = (places[entry.person] as? Placement.Ambiguous)?.candidates.orEmpty()
            val unread = if (index == null) identities[entry.person]?.numbers.orEmpty() else emptyList()
            (possible + unread.map(PersonId::ofNumber)).map { PersonPrefs(it, region = region) }
        }.orEmpty()
        own + numbered + restricted
    }
    val combinedPrefs = placed.groupBy { it.person }
        .map { (_, same) -> same.reduce { first, next -> mergePrefs(first, next, rules) } }

    val placeable = portraits.filterNot { it.person in withheld }
    val movedPortraits = placeable.sortedByDescending { it.person.isContactKey }
        .map { it.copy(person = moved(it.person)) }
        .distinctBy { it.person }

    // A record of a call keeps its number; an id that is nobody here would hide it from that number.
    fun party(party: Party): Party {
        if (party !is Party.Known) return party
        val person = party.person ?: return party
        return when (places[person]) {
            is Placement.Matched -> party.copy(person = moved(person))

            is Placement.Unmatched, is Placement.Ambiguous -> {
                val numbered = identities[person]?.numbers?.isNotEmpty() == true
                if (numbered || person in withheld) party.copy(person = null) else party
            }

            Placement.SameNumber, null -> party
        }
    }

    val unplaced = chosen.mapNotNull { person ->
        val place = places[person]
        if (place !is Placement.Unmatched && place !is Placement.Ambiguous) return@mapNotNull null
        val name = identities[person]?.name ?: person.value.takeUnless { person.isContactKey }
        UnplacedPerson(name, place is Placement.Ambiguous)
    }.sortedBy { it.name.orEmpty().lowercase() }

    val result = copy(
        settings = settings.map { setting ->
            setting.changedIfRecording { choices ->
                choices.copy(selectedPeople = choices.selectedPeople.filterNot { it in withheld }.map(::moved).toSet())
            }
        },
        notes = notes.map { it.copy(call = it.call.copy(party = party(it.call.party))) },
        recordings = recordings.map { it.copy(saved = it.saved.copy(party = party(it.saved.party))) },
        messages = messages.map { it.copy(message = it.message.copy(party = party(it.message.party))) },
        prefs = combinedPrefs,
        portraits = movedPortraits,
    )
    return Rehomed(
        result,
        unplaced,
        contactsUnread = contacts == null && chosen.isNotEmpty(),
        combined = placeable.size - movedPortraits.size,
    )
}

/**
 * [local] naming the contact that [imported] does, where the same record here knows only the number:
 * so that importing a file again, once the contacts have arrived, joins its calls to them. Null when
 * there is nothing to join.
 */
internal fun joined(local: Party, imported: Party, contacts: ContactIndex?): Party? {
    if (contacts == null || local !is Party.Known || imported !is Party.Known) return null
    val person = imported.person ?: return null
    val known = local.person?.let(contacts::contact) != null
    if (known || contacts.contact(person) == null) return null
    if (contacts.having(local.number).none { it.id == person }) return null
    return local.copy(person = person)
}
