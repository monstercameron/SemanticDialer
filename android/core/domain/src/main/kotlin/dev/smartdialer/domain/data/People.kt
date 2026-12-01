package dev.smartdialer.domain.data

import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.TypeLayout
import kotlinx.coroutines.flow.Flow

/** What the app keeps about people. Someone with nothing of their own has default [PersonPrefs]. */
interface PersonPrefsRepository {
    /** One person's choices. */
    fun prefs(id: PersonId): Flow<PersonPrefs>

    /** Everyone whose choices differ from the default. */
    fun changed(): Flow<Map<PersonId, PersonPrefs>>

    /**
     * Saves what [change] makes of one person's choices, without losing a change made at the same
     * time. [change] has no side effects and must keep the person. If it throws, nothing is saved.
     */
    suspend fun update(id: PersonId, change: (PersonPrefs) -> PersonPrefs)

    /** The people whose note contains [text], ignoring case and outer spaces; none for blank text. */
    suspend fun searchNotes(text: String, limit: Int): List<PersonPrefs>
}

/** The portraits shown for people's calls. */
interface PortraitRepository {
    /** One person's portrait: the saved one, or [defaultPortrait]. */
    fun portrait(id: PersonId): Flow<Portrait>

    /** The portraits the user chose, by person. */
    fun saved(): Flow<Map<PersonId, Portrait>>

    /** Saves a person's portrait. */
    suspend fun save(portrait: Portrait)

    /** Goes back to the default portrait. */
    suspend fun reset(id: PersonId)
}

private val portraitColors = listOf(0xFF4285F4, 0xFF34A853, 0xFF8E5BD9, 0xFFE8710A, 0xFFD93A6A)

/** The portrait of someone who has not been given one: a layout and color that stay theirs. */
fun defaultPortrait(person: PersonId): Portrait {
    fun pick(text: String, size: Int) = (text.hashCode() and Int.MAX_VALUE) % size
    return Portrait(
        person = person,
        layout = TypeLayout.entries[pick(person.value, TypeLayout.entries.size)],
        seedColor = portraitColors[pick("${person.value} color", portraitColors.size)],
    )
}
