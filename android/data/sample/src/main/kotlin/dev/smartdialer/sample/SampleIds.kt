/*
 * Sample implementations of every repository and of the telecom gateway (ARCHITECTURE.md
 * section 4). Android services get only the real objects, never these.
 */
package dev.smartdialer.sample

import dev.smartdialer.domain.platform.IdSource

/** Every sample id starts with this, so the real database can reject sample data. */
const val SAMPLE_ID_PREFIX = "sample:"

/** Marks the ids from [source] as sample ids. */
class SampleIds(private val source: IdSource) : IdSource {
    override fun newId(): String = SAMPLE_ID_PREFIX + source.newId()
}
