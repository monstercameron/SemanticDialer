package dev.smartdialer.storage.db

import dev.smartdialer.domain.data.ContactPictureIntent
import dev.smartdialer.domain.data.ContactPictureJournal
import dev.smartdialer.domain.data.defaultPortrait
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.Portrait
import java.util.Base64

private val intentLayout = Layout<ContactPictureIntent>(
    {
        mapOf(
            "operation" to it.operation,
            "person" to it.person.value,
            "portrait" to it.portrait?.let(portraitLayout.write),
            "picture" to it.picture?.let(Base64.getEncoder()::encodeToString),
            "onlyIfOwned" to it.onlyIfOwned,
        )
    },
    {
        ContactPictureIntent(
            it.text("operation"),
            PersonId(it.text("person")),
            it.childOrNull("portrait", portraitLayout.read),
            it.textOrNull("picture")?.let(Base64.getDecoder()::decode),
            it.flag("onlyIfOwned"),
        )
    },
)

internal class ContactPictureIntents(private val core: Core, private val tables: ChoiceTables) : ContactPictureJournal {
    private val saved = Table(core, Tables.CONTACT_PICTURE_INTENT, intentLayout, { tables.personKey(it.person) })

    private fun item(person: PersonId) = mapOf("item" to tables.personKey(person))

    private fun current(person: PersonId): ContactPictureIntent? {
        val row = core.db.select(Tables.CONTACT_PICTURE_INTENT, item(person) + ("live" to 1L)).singleOrNull()
            ?: return null
        return checkNotNull(saved.read(row)) { "Could not read the contact picture edit." }
    }

    override suspend fun pending(): List<PersonId> = core.read {
        core.db.select(Tables.CONTACT_PICTURE_INTENT, mapOf("live" to 1L))
            .map { checkNotNull(saved.read(it)) { "Could not read the contact picture edit." }.person }
    }

    override suspend fun read(person: PersonId): ContactPictureIntent? = core.read { current(person) }

    override suspend fun begin(intent: ContactPictureIntent, expected: Portrait): Unit = core.write {
        val person = intent.person
        require(expected.person == person)
        intent.portrait?.let { require(it.person == person) }
        require((intent.picture != null) == (intent.portrait?.useAsContactPicture == true))
        require(!intent.onlyIfOwned || intent.picture != null)
        check(current(person) == null)
        check((tables.portraits.find(tables.personKey(person)) ?: defaultPortrait(person)) == expected)
        saved.put(intent)
        Unit
    }

    override suspend fun finish(intent: ContactPictureIntent) = core.write {
        check(current(intent.person)?.operation == intent.operation)
        val portrait = intent.portrait
        if (portrait == null) {
            tables.portraits.erase(item(intent.person))
        } else {
            tables.portraits.put(portrait)
        }
        saved.removeReadable(item(intent.person))
    }

    override suspend fun discard(intent: ContactPictureIntent) = core.write {
        check(current(intent.person)?.operation == intent.operation)
        saved.removeReadable(item(intent.person))
    }
}
