/*
 * The choices the user saved for whoever has a number, and the speed dial keys kept with them.
 */
package dev.smartdialer.domain.data

import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.SPEED_DIAL_KEYS
import kotlinx.coroutines.flow.first

/**
 * What is saved for whoever has [number]: for the contact with it, and otherwise under the number
 * itself, however it was written when saved. Someone with nothing saved has default choices.
 */
suspend fun choicesFor(number: PhoneNumber, contacts: ContactRepository, prefs: PersonPrefsRepository): PersonPrefs {
    val contact = contacts.lookup(number)?.id
    if (contact != null) return prefs.prefs(contact).first()
    val id = PersonId.ofNumber(number)
    val exact = prefs.prefs(id).first()
    if (exact != PersonPrefs(id)) return exact
    // Saved from a call that wrote the number another way. Only ids that are numbers can match.
    return prefs.changed().first().values
        .filter { saved -> saved.person.value.all { it.isDigit() || it in "+*#" } }
        .sortedBy { it.person.value }
        .firstOrNull { samePhone(PhoneNumber(it.person.value), number) }
        ?: exact
}

/** What one speed dial key calls. */
data class SpeedDialEntry(val key: Int, val person: PersonId, val number: PhoneNumber)

/**
 * The speed dial keys that [everyone]'s choices give. Should two people hold one key, as after a
 * merging import, the first by id keeps it.
 */
fun speedDialOf(everyone: Collection<PersonPrefs>): Map<Int, SpeedDialEntry> = everyone
    .sortedBy { it.person.value }
    .flatMap { saved -> saved.speedDial.map { (key, number) -> SpeedDialEntry(key, saved.person, number) } }
    .distinctBy { it.key }
    .associateBy { it.key }

/** Makes [key] call [number] of [person], taking the key from whoever had it. */
suspend fun PersonPrefsRepository.assignSpeedDial(key: Int, person: PersonId, number: PhoneNumber) {
    require(key in SPEED_DIAL_KEYS) { "Not a speed dial key." }
    // The new holder first: should the rest fail, the key is never left calling nobody.
    update(person) { it.copy(speedDial = it.speedDial + (key to number)) }
    release(key, keep = person)
}

/** Leaves [key] calling nobody. */
suspend fun PersonPrefsRepository.clearSpeedDial(key: Int) = release(key, keep = null)

private suspend fun PersonPrefsRepository.release(key: Int, keep: PersonId?) {
    val holders = changed().first().values.filter { key in it.speedDial && it.person != keep }
    holders.forEach { holder -> update(holder.person) { it.copy(speedDial = it.speedDial - key) } }
}
