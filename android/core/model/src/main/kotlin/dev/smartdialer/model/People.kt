package dev.smartdialer.model

/** The other end of a call or message. */
sealed interface Party {
    /** The number is shown. [person] is set once it is matched to someone. */
    data class Known(val number: PhoneNumber, val person: PersonId? = null) : Party

    /** The number is withheld, unavailable or unknown. */
    data object Hidden : Party
}

/** What kind of number a person's number is. */
enum class NumberKind { Mobile, Home, Work, Other }

/** One of a person's numbers. [customLabel] is the user's own name for its kind, if they gave one. */
data class PersonNumber(
    val number: PhoneNumber,
    val kind: NumberKind = NumberKind.Other,
    val customLabel: String? = null,
)

/** Someone who can be called: a saved [Contact] or an [UnsavedPerson]. */
sealed interface Person {
    val id: PersonId

    /** The name to know them by, or null when only a number is known. */
    val name: String?
    val numbers: List<PersonNumber>
}

/** Someone in the phone's contacts. */
data class Contact(
    override val id: PersonId,
    override val name: String,
    override val numbers: List<PersonNumber> = emptyList(),
    val favorite: Boolean = false,
    val photo: FileRef? = null,
) : Person

/** Someone who is not a contact. [name] is set only when an imported caller-name list has one. */
data class UnsavedPerson(
    override val id: PersonId,
    override val numbers: List<PersonNumber>,
    override val name: String? = null,
) : Person

/** What the app itself keeps about one person. A null choice means the app-wide default. */
data class PersonPrefs(
    val person: PersonId,
    val note: String = "",
    /** The SIM to call them with. It may no longer be in the phone. */
    val sim: SimId? = null,
    /** Where the user says they are. For recording rules it can only make the rule stricter. */
    val region: RegionCode? = null,
    val sound: PersonSound = PersonSound(),
)

/** A SIM or other account that calls can be placed with. */
data class Sim(
    val id: SimId,
    /** The physical position, counted from 0, when there is one. */
    val slot: Int? = null,
    /** The label the phone gives it. */
    val name: String? = null,
)
