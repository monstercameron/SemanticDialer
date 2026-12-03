package dev.smartdialer.androiddata.contacts

import dev.smartdialer.androiddata.UnavailableReason
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import kotlinx.coroutines.flow.Flow

/** Naming many numbers at once, as the call history does. */
internal interface ContactMatching {
    /** Gives a value now and after each change to the contacts. */
    fun changes(): Flow<Long>

    /** A matcher for the contacts as they are now. */
    suspend fun matcher(): ContactMatcher
}

/** Who has a number. Call it off the main thread. */
internal interface ContactMatcher {
    /** Why no number can be matched, or null when matching works. */
    val unavailable: UnavailableReason?

    /** The contact with [number], or null. */
    fun personFor(number: PhoneNumber): PersonId?

    /** Known phone numbers for [person], or null when not resolvable without scanning. */
    fun numbersFor(person: PersonId): List<PhoneNumber>? = null
}
