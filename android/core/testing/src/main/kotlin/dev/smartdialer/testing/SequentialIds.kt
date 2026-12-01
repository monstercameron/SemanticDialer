/*
 * Fakes shared by tests in any module: ids, and later the test clock and fake repositories.
 *
 * Pure Kotlin. Production code must not depend on this module.
 */
package dev.smartdialer.testing

import dev.smartdialer.domain.platform.IdSource

/** Predictable ids: `id-1`, `id-2` and so on. Not safe for use from several threads. */
class SequentialIds(private val prefix: String = "id") : IdSource {
    private var last = 0

    override fun newId(): String = "$prefix-${++last}"
}
