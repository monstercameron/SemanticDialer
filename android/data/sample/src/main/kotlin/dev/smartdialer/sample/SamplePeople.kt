package dev.smartdialer.sample

import androidx.compose.runtime.mutableStateMapOf
import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.PersonPrefsRepository
import dev.smartdialer.domain.data.PortraitRepository
import dev.smartdialer.domain.data.defaultPortrait
import dev.smartdialer.domain.data.matchesDialed
import dev.smartdialer.domain.data.matchesText
import dev.smartdialer.domain.data.samePhone
import dev.smartdialer.model.Contact
import dev.smartdialer.model.LetterStyle
import dev.smartdialer.model.Person
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.PersonScreening
import dev.smartdialer.model.PersonSound
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.PortraitType
import dev.smartdialer.model.PresetArt
import dev.smartdialer.model.RegionCode
import dev.smartdialer.model.RingMode
import dev.smartdialer.model.TypeLayout
import dev.smartdialer.model.UnsavedPerson
import kotlinx.coroutines.flow.Flow
import dev.smartdialer.ui.data.PersonSound as UiPersonSound
import dev.smartdialer.ui.data.PortraitCard as UiPortraitCard
import dev.smartdialer.ui.data.PortraitType as UiPortraitType
import dev.smartdialer.ui.data.PresetArt as UiPresetArt
import dev.smartdialer.ui.data.RingMode as UiRingMode
import dev.smartdialer.ui.data.TypeLayout as UiTypeLayout

/** The seed's people, with AppState's favorite marks. */
internal class SampleContacts(private val context: SampleContext) : ContactRepository {
    private val people = mutableStateMapOf<PersonId, Person>().apply {
        putAll(context.seed.people.associateBy { it.id })
    }

    /** Adds a person, or replaces the one with the same id, as the phone would. */
    fun put(person: Person) {
        people[person.id] = person
    }

    private fun marked(person: Person): Person = if (person is Contact) {
        person.copy(favorite = context.app.people.favorites[person.name] ?: person.favorite)
    } else {
        person
    }

    private fun sorted(): List<Contact> = people.values.map(::marked).filterIsInstance<Contact>()
        .sortedBy { it.name.lowercase() }

    fun numberOf(id: PersonId): PhoneNumber? = people[id]?.numbers?.firstOrNull()?.number

    fun find(number: PhoneNumber): Person? {
        val matches = people.values.filter { person -> person.numbers.any { samePhone(it.number, number) } }
        val found = matches.firstOrNull { it is Contact } ?: matches.firstOrNull { it is UnsavedPerson }
        return found?.let(::marked)
    }

    /** Whether the person with this id or number is a contact. */
    fun isContact(id: PersonId?, number: PhoneNumber?): Boolean =
        people[id] is Contact || (number != null && find(number) is Contact)

    override fun contacts(query: String, limit: Int): Flow<List<Contact>> =
        context.watch { sorted().filter { it.matchesText(query) }.take(limit) }

    override fun favorites(): Flow<List<Contact>> = context.watch { sorted().filter { it.favorite } }

    override fun dialMatches(digits: String, limit: Int): Flow<List<Contact>> =
        context.watch { sorted().filter { it.matchesDialed(digits) }.take(limit) }

    override fun person(id: PersonId): Flow<Person?> = context.watch { people[id]?.let(::marked) }

    override fun people(ids: Set<PersonId>): Flow<Map<PersonId, Person>> =
        context.watch { ids.mapNotNull { id -> people[id]?.let { id to marked(it) } }.toMap() }

    override suspend fun lookup(number: PhoneNumber): Person? = context.read { find(number) }

    override suspend fun setFavorite(id: PersonId, favorite: Boolean) = context.write {
        val contact = people[id] as? Contact
        if (contact != null) context.app.people.favorites[contact.name] = favorite
    }
}

/**
 * Notes, SIMs, regions and sounds from AppState's maps. "Ring through silent", screening and speed
 * dial have no place there and are kept in memory.
 */
internal class SamplePersonPrefs(private val context: SampleContext) : PersonPrefsRepository {
    private val app = context.app
    private val ringThrough = mutableStateMapOf<String, Boolean>()
    private val screening = mutableStateMapOf<String, PersonScreening>()
    private val speedDial = mutableStateMapOf<String, Map<Int, PhoneNumber>>()

    private fun read(id: PersonId): PersonPrefs {
        val name = context.personKey(id)
        val sound = app.sounds.people[name]
        return PersonPrefs(
            person = id,
            note = app.people.notes[name] ?: context.seed.notes[name].orEmpty(),
            sim = app.people.sims[name]?.let(context::simId),
            region = app.places.contactRegion[name]?.let(::RegionCode),
            sound = PersonSound(
                mode = sound?.mode?.let { RingMode.valueOf(it.name) },
                tone = sound?.toneId?.let(context::toneId),
                pattern = sound?.patternId?.let(context::patternId),
                ringThroughSilent = ringThrough[name] == true,
            ),
            screening = screening[name],
            speedDial = speedDial[name].orEmpty(),
        )
    }

    private fun everyoneChanged(): Map<PersonId, PersonPrefs> {
        val names = app.people.notes.keys + context.seed.notes.keys + app.people.sims.keys +
            app.places.contactRegion.keys + app.sounds.people.keys + ringThrough.keys + screening.keys +
            speedDial.keys
        return names.map { read(context.personId(it)) }
            .filter { it != PersonPrefs(it.person) }
            .associateBy { it.person }
    }

    private fun save(old: PersonPrefs, next: PersonPrefs) {
        val name = context.personKey(next.person)
        if (next.note != old.note) {
            if (next.note == context.seed.notes[name].orEmpty()) {
                app.people.notes.remove(name)
            } else {
                app.people.notes[name] = next.note
            }
        }
        if (next.sim != old.sim) {
            val sim = next.sim
            if (sim == null) app.people.sims.remove(name) else app.people.sims[name] = context.simNumber(sim)
        }
        if (next.region != old.region) {
            val region = next.region
            if (region == null) {
                app.places.contactRegion.remove(name)
            } else {
                app.places.contactRegion[name] = region.value
            }
        }
        if (next.sound != old.sound) saveSound(name, next.sound)
        val choice = next.screening
        if (choice == null) screening.remove(name) else screening[name] = choice
        if (next.speedDial.isEmpty()) speedDial.remove(name) else speedDial[name] = next.speedDial
    }

    private fun saveSound(name: String, sound: PersonSound) {
        val saved = UiPersonSound(
            mode = sound.mode?.let { UiRingMode.valueOf(it.name) },
            toneId = sound.tone?.let(context::toneKey),
            patternId = sound.pattern?.let(context::patternKey),
        )
        if (saved == UiPersonSound()) app.sounds.people.remove(name) else app.sounds.people[name] = saved
        if (sound.ringThroughSilent) ringThrough[name] = true else ringThrough.remove(name)
    }

    private fun change(id: PersonId, how: (PersonPrefs) -> PersonPrefs) {
        val old = read(id)
        val next = how(old)
        require(next.person == id) { "A change must keep the person." }
        save(old, next)
    }

    /** Applies [how] to everyone who has choices of their own. Call it inside a write. */
    fun changeAll(how: (PersonPrefs) -> PersonPrefs) {
        everyoneChanged().keys.forEach { change(it, how) }
    }

    override fun prefs(id: PersonId): Flow<PersonPrefs> = context.watch { read(id) }

    override fun changed(): Flow<Map<PersonId, PersonPrefs>> = context.watch { everyoneChanged() }

    override suspend fun update(id: PersonId, change: (PersonPrefs) -> PersonPrefs) =
        context.write { change(id, change) }

    override suspend fun searchNotes(text: String, limit: Int): List<PersonPrefs> {
        val wanted = text.trim()
        if (wanted.isEmpty()) return emptyList()
        return context.read {
            everyoneChanged().values.filter { it.note.contains(wanted, ignoreCase = true) }.take(limit)
        }
    }
}

/**
 * Portraits from AppState's portrait cards. A card has no photo, GIF or video, so a portrait with
 * a file is saved as typography and the rest of it is kept in memory.
 */
internal class SamplePortraits(private val context: SampleContext) : PortraitRepository {
    private val store = context.app.portraits
    private val beyond = Overlay<String, UiPortraitCard, Portrait>()

    private fun read(card: UiPortraitCard): Portrait {
        val id = context.personId(card.name)
        return beyond.find(card.name, card)?.copy(person = id) ?: Portrait(
            person = id,
            type = PortraitType.valueOf(card.type.name),
            layout = TypeLayout.valueOf(card.layout.name),
            seedColor = card.seed,
            preset = PresetArt.valueOf(card.preset.name),
            letterStyle = LetterStyle.entries.getOrElse(card.letterStyle) { LetterStyle.Wide },
            nameAtBottom = card.nameAtBottom,
            matchColors = card.matchColors,
            keepDuringCall = card.keepDuringCall,
            fullScreen = card.fullScreen,
            useAsContactPicture = card.useAsContactPicture,
        )
    }

    override fun portrait(id: PersonId): Flow<Portrait> = context.watch {
        val name = context.personKey(id)
        if (store.isCustom(name)) read(store.cardFor(name)) else defaultPortrait(id)
    }

    override fun saved(): Flow<Map<PersonId, Portrait>> =
        context.watch { store.custom.map(::read).associateBy { it.person } }

    override suspend fun save(portrait: Portrait) = context.write {
        val name = context.personKey(portrait.person)
        val type = if (portrait.type.usesFile) PortraitType.Typography else portrait.type
        val card = UiPortraitCard(
            name = name,
            type = UiPortraitType.valueOf(type.name),
            layout = UiTypeLayout.valueOf(portrait.layout.name),
            seed = portrait.seedColor,
            preset = UiPresetArt.valueOf(portrait.preset.name),
            letterStyle = portrait.letterStyle.ordinal,
            nameAtBottom = portrait.nameAtBottom,
            matchColors = portrait.matchColors,
            keepDuringCall = portrait.keepDuringCall,
            fullScreen = portrait.fullScreen,
            useAsContactPicture = portrait.useAsContactPicture,
        )
        store.save(card)
        beyond.remember(name, card, portrait)
    }

    override suspend fun reset(id: PersonId) = context.write {
        val name = context.personKey(id)
        store.reset(name)
        beyond.forget(name)
    }
}
