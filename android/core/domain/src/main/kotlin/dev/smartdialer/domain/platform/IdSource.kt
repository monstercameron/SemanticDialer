/*
 * Time, threads and ids, passed in so that tests can control them (ARCHITECTURE.md section 3).
 *
 * `core:domain` holds interfaces and rules in pure Kotlin. Its only project dependency is
 * `core:model`.
 */
package dev.smartdialer.domain.platform

import java.util.UUID

/** Makes ids for new items, so that no id is made from the clock. */
fun interface IdSource {
    fun newId(): String
}

/** Random ids for real use. */
object RandomIds : IdSource {
    override fun newId(): String = UUID.randomUUID().toString()
}
