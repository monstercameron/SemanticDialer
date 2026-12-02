package dev.smartdialer.storage.db

/*
 * The tables of the real database.
 *
 * `body` holds a whole item, sealed except for the appearance, ring, gesture and backup settings.
 * `item`, `*_key` are keyed hashes of ids and numbers, so rows can be found without storing them.
 * Readable by anyone with the file: which table a row is in, row counts, `time`, `origin`, `kind`,
 * `position`, the names of settings groups and which rows belong together.
 *
 * `live` is 0 on a row that could not be read and was replaced by a newer one. It is kept as it was.
 */

internal object Tables {
    const val DATA_KEY = "data_key"
    const val ACK = "ack"
    const val SETTING = "setting"
    const val CONSENT = "consent"
    const val NOTES = "notes"
    const val LINE = "line"
    const val RECORDING = "recording"
    const val MESSAGE = "message"
    const val PERSON_PREF = "person_pref"
    const val PORTRAIT = "portrait"
    const val PLACE = "place"
    const val BLOCKING = "blocking"
    const val NUMBER_LIST = "number_list"
    const val NUMBER_ENTRY = "number_entry"
    const val TONE = "tone"
    const val PATTERN = "pattern"
    const val FILE_DELETE = "file_delete"
    const val CALL_PLACE = "call_place"
    const val VOICEMAIL_TEXT = "voicemail_text"
    const val CONTACT_PICTURE = "contact_picture"
    const val CONTACT_PICTURE_INTENT = "contact_picture_intent"
}

private fun integer(name: String) = Column(name, ColumnType.Integer)

private fun blob(name: String, nullable: Boolean = false) = Column(name, ColumnType.Blob, nullable)

/** A table of items, one live row for each, found by `item`. */
private fun items(table: String, vararg more: Column): List<SchemaStep> = listOf(
    SchemaStep.CreateTable(table, listOf(blob("item"), integer("live")) + more + blob("body")),
    SchemaStep.CreateIndex("${table}_item", table, listOf("item")),
    SchemaStep.CreateIndex("${table}_one", table, listOf("item"), unique = true, liveOnly = true),
)

private fun index(table: String, vararg columns: String) =
    SchemaStep.CreateIndex("${table}_by_${columns.joinToString("_")}", table, columns.toList())

private val version1: List<SchemaStep> = buildList {
    add(SchemaStep.CreateTable(Tables.DATA_KEY, listOf(blob("wrapped"))))
    add(SchemaStep.CreateTable(Tables.ACK, listOf(Column("table_name", ColumnType.Text), integer("row_id"))))
    add(SchemaStep.CreateIndex("ack_one", Tables.ACK, listOf("table_name", "row_id"), unique = true))

    addAll(items(Tables.SETTING))

    addAll(items(Tables.CONSENT, blob("call_key")))
    add(index(Tables.CONSENT, "call_key"))

    addAll(items(Tables.NOTES, blob("person_key", nullable = true), integer("time")))
    add(index(Tables.NOTES, "live", "time"))
    add(index(Tables.NOTES, "person_key", "live", "time"))

    addAll(items(Tables.LINE, blob("call_key")))
    add(index(Tables.LINE, "call_key", "live"))

    // A recording cannot be stored without a consent record.
    val consent = Column("consent_id", ColumnType.Integer, references = Tables.CONSENT)
    addAll(items(Tables.RECORDING, blob("call_key"), integer("time"), consent, blob("file_key")))
    add(index(Tables.RECORDING, "live", "time"))
    add(index(Tables.RECORDING, "call_key", "live", "time"))
    add(index(Tables.RECORDING, "consent_id"))
    add(index(Tables.RECORDING, "file_key"))

    addAll(
        items(
            Tables.MESSAGE,
            blob("call_key", nullable = true),
            blob("person_key", nullable = true),
            integer("origin"),
            integer("time"),
            consent.copy(nullable = true),
            blob("file_key", nullable = true),
        ),
    )
    add(index(Tables.MESSAGE, "live", "time"))
    add(index(Tables.MESSAGE, "person_key", "live", "time"))
    add(index(Tables.MESSAGE, "origin", "live", "time"))
    add(index(Tables.MESSAGE, "call_key"))
    add(index(Tables.MESSAGE, "consent_id"))
    add(index(Tables.MESSAGE, "file_key"))

    addAll(items(Tables.PERSON_PREF))
    addAll(items(Tables.PORTRAIT))
    addAll(items(Tables.PLACE, integer("position")))
    add(index(Tables.PLACE, "live", "position"))
    addAll(items(Tables.BLOCKING))

    addAll(items(Tables.NUMBER_LIST))
    add(SchemaStep.CreateTable(Tables.NUMBER_ENTRY, listOf(integer("kind"), blob("item"), blob("body"))))
    add(index(Tables.NUMBER_ENTRY, "kind", "item"))

    addAll(items(Tables.TONE, blob("file_key")))
    add(index(Tables.TONE, "file_key"))
    addAll(items(Tables.PATTERN))
    addAll(items(Tables.FILE_DELETE))
}

/** The place each call in the history was tagged with. `time` is when the call began. */
private val version2: List<SchemaStep> =
    items(Tables.CALL_PLACE, integer("time")) + index(Tables.CALL_PLACE, "live", "time")

/** The words written down on this phone for voicemail that came without any. */
private val version3: List<SchemaStep> = items(Tables.VOICEMAIL_TEXT)

/** Device-local ownership of portrait photos in the Android contacts provider. */
private val version4: List<SchemaStep> = items(Tables.CONTACT_PICTURE)

/** Contact picture edits waiting for both stores to commit. */
private val version5: List<SchemaStep> = items(Tables.CONTACT_PICTURE_INTENT)

/**
 * Every version of the database, oldest first. A released version is never edited: a later one is
 * added after it.
 */
internal val MIGRATIONS = listOf(
    Migration(1, version1),
    Migration(2, version2),
    Migration(3, version3),
    Migration(4, version4),
    Migration(5, version5),
)
