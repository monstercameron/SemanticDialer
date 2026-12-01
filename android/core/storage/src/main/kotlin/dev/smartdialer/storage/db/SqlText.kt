package dev.smartdialer.storage.db

/** One SQL statement and the values bound to its question marks, in order. */
internal class Statement(val sql: String, val args: List<Any?> = emptyList())

/** Writes the SQL. Values are always bound, never put into the text. */
internal object SqlText {
    private val name = Regex("[a-z_]+")

    private fun checked(text: String): String {
        require(name.matches(text)) { "Not a table or column name." }
        return text
    }

    private fun type(column: Column): String = buildString {
        append(checked(column.name)).append(' ').append(column.type.name.uppercase())
        if (!column.nullable) append(" NOT NULL")
        column.default?.let { append(" DEFAULT ").append(it) }
        column.references?.let { append(" REFERENCES ").append(checked(it)).append("(id)") }
    }

    fun schema(step: SchemaStep): String = when (step) {
        is SchemaStep.CreateTable ->
            "CREATE TABLE ${checked(step.table)} (id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                step.columns.joinToString { type(it) } + ")"

        is SchemaStep.CreateIndex ->
            "CREATE " + (if (step.unique) "UNIQUE " else "") + "INDEX ${checked(step.name)} ON " +
                "${checked(step.table)} (${step.columns.joinToString { checked(it) }})" +
                if (step.liveOnly) " WHERE live = 1" else ""

        is SchemaStep.AddColumn -> "ALTER TABLE ${checked(step.table)} ADD COLUMN ${type(step.column)}"
    }

    private fun conditions(where: Map<String, Any?>): Statement {
        if (where.isEmpty()) return Statement("")
        val args = mutableListOf<Any?>()
        val parts = where.map { (column, value) ->
            checked(column)
            when (value) {
                null -> "$column IS NULL"

                is Within -> within(column, value.spans, args)

                // The first comparison is what lets an index start at the right place.
                is Before -> {
                    args.addAll(listOf(value.value, value.value, value.id))
                    "$column <= ? AND ($column < ? OR id < ?)"
                }

                is Collection<*> -> if (value.isEmpty()) {
                    "0"
                } else {
                    args.addAll(value)
                    "$column IN (${value.joinToString { "?" }})"
                }

                else -> {
                    args.add(value)
                    "$column = ?"
                }
            }
        }
        return Statement(" WHERE " + parts.joinToString(" AND "), args)
    }

    private fun within(column: String, spans: List<LongRange>, args: MutableList<Any?>): String {
        if (spans.isEmpty()) return "0"
        fun between(span: LongRange): String {
            args.add(span.first)
            args.add(span.last)
            return "$column BETWEEN ? AND ?"
        }
        if (spans.size == 1) return between(spans.single())
        // SQLite searches an index for the outer bounds, but not for a list of spans.
        val outer = between(spans.first().first..spans.last().last)
        return "$outer AND (${spans.joinToString(" OR ") { between(it) }})"
    }

    fun select(table: String, where: Map<String, Any?>, order: List<Order>, limit: Int?, offset: Int): Statement {
        val condition = conditions(where)
        val sql = buildString {
            append("SELECT * FROM ").append(checked(table)).append(condition.sql)
            if (order.isNotEmpty()) {
                append(" ORDER BY ")
                append(order.joinToString { checked(it.column) + if (it.descending) " DESC" else " ASC" })
            }
            // SQLite takes an offset only after a limit, and a negative limit means none.
            if (limit != null || offset > 0) append(" LIMIT ").append(limit ?: -1).append(" OFFSET ").append(offset)
        }
        return Statement(sql, condition.args)
    }

    fun insert(table: String, values: Map<String, Any?>): Statement = Statement(
        "INSERT INTO ${checked(table)} (${values.keys.joinToString { checked(it) }}) " +
            "VALUES (${values.keys.joinToString { "?" }})",
        values.values.toList(),
    )

    fun update(table: String, values: Map<String, Any?>, where: Map<String, Any?>): Statement {
        val condition = conditions(where)
        return Statement(
            "UPDATE ${checked(table)} SET ${values.keys.joinToString { "${checked(it)} = ?" }}" + condition.sql,
            values.values.toList() + condition.args,
        )
    }

    fun delete(table: String, where: Map<String, Any?>): Statement {
        val condition = conditions(where)
        return Statement("DELETE FROM ${checked(table)}" + condition.sql, condition.args)
    }
}
