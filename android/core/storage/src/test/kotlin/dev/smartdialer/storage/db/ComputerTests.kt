package dev.smartdialer.storage.db

import dev.smartdialer.model.FileRef
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.PortraitMedia
import dev.smartdialer.model.PortraitType
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

// The shared tests, against the database kept in memory.

class MemoryContractTest : ContractTests() {
    override fun newEnvironment(): Environment = MemoryEnvironment()
}

class MemoryConsentTest : ConsentTests() {
    override fun newEnvironment(): Environment = MemoryEnvironment()
}

class MemorySavingTest : SavingTests() {
    override fun newEnvironment(): Environment = MemoryEnvironment()
}

class SqlTextTest {
    @Test
    fun noUpgradeCanDropOrRewriteData() {
        val statements = MIGRATIONS.flatMap { it.steps }.map(SqlText::schema)

        assertTrue(statements.all { it.startsWith("CREATE ") || it.startsWith("ALTER TABLE ") })
        assertFalse(statements.any { Regex("\\b(DROP|DELETE|UPDATE|RENAME)\\b").containsMatchIn(it) })
        assertEquals(MIGRATIONS.indices.map { it + 1 }, MIGRATIONS.map { it.version })
    }

    /** A new column must be sealed or added to "Readable in the real database" in DECISIONS.md. */
    @Test
    fun onlyTheDocumentedColumnsExist() {
        val columns = MIGRATIONS.flatMap { it.steps }.flatMap {
            when (it) {
                is SchemaStep.CreateTable -> it.columns
                is SchemaStep.AddColumn -> listOf(it.column)
                is SchemaStep.CreateIndex -> emptyList()
            }
        }.map { it.name }.toSet()
        val sealed = setOf("body", "wrapped")
        val hashes = setOf("item", "call_key", "person_key", "file_key")
        val readable = setOf("live", "table_name", "row_id", "time", "consent_id", "origin", "position", "kind")

        assertEquals(sealed + hashes + readable, columns)
    }

    @Test
    fun theSchemaIsWrittenAsSqliteReadsIt() {
        assertEquals(
            "CREATE TABLE recording (id INTEGER PRIMARY KEY AUTOINCREMENT, item BLOB NOT NULL, " +
                "live INTEGER NOT NULL, call_key BLOB NOT NULL, time INTEGER NOT NULL, " +
                "consent_id INTEGER NOT NULL REFERENCES consent(id), file_key BLOB NOT NULL, body BLOB NOT NULL)",
            MIGRATIONS.first().steps
                .filterIsInstance<SchemaStep.CreateTable>()
                .single { it.table == Tables.RECORDING }
                .let(SqlText::schema),
        )
        assertEquals(
            "CREATE UNIQUE INDEX notes_one ON notes (item) WHERE live = 1",
            SqlText.schema(SchemaStep.CreateIndex("notes_one", "notes", listOf("item"), true, true)),
        )
        assertEquals(
            "ALTER TABLE notes ADD COLUMN added INTEGER NOT NULL DEFAULT 4",
            SqlText.schema(SchemaStep.AddColumn("notes", Column("added", ColumnType.Integer, default = 4))),
        )
    }

    @Test
    fun spansOfTimeAndPagesAreWrittenSoThatAnIndexCanBeSearched() {
        val spans = SqlText.select(
            "notes",
            mapOf("time" to Within(listOf(1L..2L, 5L..9L)), "live" to 1L),
            listOf(Order("time")),
            limit = null,
            offset = 0,
        )

        assertEquals(
            "SELECT * FROM notes WHERE time BETWEEN ? AND ? AND (time BETWEEN ? AND ? OR time BETWEEN ? AND ?) " +
                "AND live = ? ORDER BY time ASC",
            spans.sql,
        )
        assertEquals(listOf<Any?>(1L, 9L, 1L, 2L, 5L, 9L, 1L), spans.args)
        val one = SqlText.select("line", mapOf("id" to Within(listOf(3L..4L))), emptyList(), 7, 0)
        assertEquals("SELECT * FROM line WHERE id BETWEEN ? AND ? LIMIT 7 OFFSET 0", one.sql)
        assertEquals(
            "SELECT * FROM line WHERE 0",
            SqlText.select("line", mapOf("id" to Within(emptyList())), emptyList(), null, 0).sql,
        )
        val next = SqlText.select("notes", mapOf("time" to Before(8, 3)), emptyList(), null, 0)
        assertEquals("SELECT * FROM notes WHERE time <= ? AND (time < ? OR id < ?)", next.sql)
        assertEquals(listOf<Any?>(8L, 8L, 3L), next.args)
    }

    @Test
    fun valuesAreAlwaysBound() {
        val select = SqlText.select(
            "message",
            mapOf("live" to 1L, "origin" to listOf(1L, 3L), "person_key" to null),
            listOf(Order("time", descending = true), Order("id")),
            limit = 5,
            offset = 10,
        )

        assertEquals(
            "SELECT * FROM message WHERE live = ? AND origin IN (?, ?) AND person_key IS NULL " +
                "ORDER BY time DESC, id ASC LIMIT 5 OFFSET 10",
            select.sql,
        )
        assertEquals(listOf<Any?>(1L, 1L, 3L), select.args)
        assertEquals(
            "UPDATE notes SET body = ? WHERE id = ?",
            SqlText.update("notes", mapOf("body" to "b"), mapOf("id" to 2L)).sql,
        )
        assertEquals("INSERT INTO ack (row_id) VALUES (?)", SqlText.insert("ack", mapOf("row_id" to 1L)).sql)
        assertEquals("DELETE FROM ack WHERE 0", SqlText.delete("ack", mapOf("id" to emptyList<Long>())).sql)
        assertThrows(IllegalArgumentException::class.java) { SqlText.delete("ack; --", emptyMap()) }
    }
}

class PortraitLayoutTest {
    private val portrait = Portrait(
        PersonId("ada"),
        PortraitType.Photo,
        media = PortraitMedia(FileRef("portrait/a"), showAll = true, fileName = "beach.jpg"),
    )

    @Test
    fun theFramingChoiceAndTheFileNameAreSaved() {
        val written = portraitLayout.write(portrait)

        assertEquals(portrait, portraitLayout.read(asFields(Codec.read(Codec.write(written)))))
    }

    @Test
    fun aPictureSavedBeforeThemFillsTheScreenAndHasNoName() {
        val written = portraitLayout.write(portrait)
        val old = written + ("media" to (asFields(written["media"]) - "showAll" - "fileName"))

        val read = portraitLayout.read(old).media

        assertEquals(PortraitMedia(FileRef("portrait/a")), read)
    }
}

class SealingTest {
    private val cipher = ColumnCipher(ByteArray(DATA_KEY_BYTES) { it.toByte() })
    private val context = "notes".toByteArray()

    @Test
    fun aSealedValueOpensOnlyUnchangedInItsPlaceAndWithItsKey() {
        val plain = "private".toByteArray()
        val sealed = cipher.seal(plain, context)

        assertArrayEquals(plain, cipher.open(sealed, context))
        assertFalse(sealed.contentEquals(cipher.seal(plain, context)))
        val changed = sealed.copyOf().also { it[it.lastIndex]++ }
        val other = ColumnCipher(ByteArray(DATA_KEY_BYTES))
        listOf<() -> Unit>(
            { cipher.open(changed, context) },
            { cipher.open(sealed, "place".toByteArray()) },
            { other.open(sealed, context) },
        ).forEach { assertThrows(Exception::class.java) { it() } }
    }

    @Test
    fun hashesDependOnTheKeyTheKindAndEveryPart() {
        val hash = cipher.hash("line", "ab", "c")

        assertArrayEquals(hash, cipher.hash("line", "ab", "c"))
        assertFalse(hash.contentEquals(cipher.hash("line", "a", "bc")))
        assertFalse(hash.contentEquals(cipher.hash("call", "ab", "c")))
        assertFalse(hash.contentEquals(ColumnCipher(ByteArray(DATA_KEY_BYTES)).hash("line", "ab", "c")))
    }

    @Test
    fun damagedOrUnknownBytesAreNotRead() {
        val fields = mapOf("a" to null, "b" to listOf(true, 2L, 1.5, "x"), "c" to mapOf("d" to false))
        val bytes = Codec.write(fields)

        assertEquals(fields, Codec.read(bytes))
        listOf(
            bytes.copyOf(bytes.size - 1),
            bytes + 0,
            bytes.copyOf().also { it[0] = 2 },
            byteArrayOf(1, 6, 127, 127, 127, 127),
        ).forEach { assertThrows(Exception::class.java) { Codec.read(it) } }
    }
}
