/*
 * The shared vocabulary: typed ids and immutable entities (ARCHITECTURE.md section 3).
 *
 * Pure Kotlin with no project dependencies. Text is formatted in the UI, never stored here.
 */
package dev.smartdialer.model

/** A number as it was received or typed. Normalizing it is a separate step. */
@JvmInline
value class PhoneNumber(val raw: String)
