// What this module needs from the app. Implementation modules never depend on each other, so the app
// connects this to storage and the rest (docs/planning/ARCHITECTURE.md section 2).

package dev.smartdialer.platform.telecom

import dev.smartdialer.domain.lists.CallerLists
import dev.smartdialer.domain.rules.DiallingPlan
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.GestureSettings
import dev.smartdialer.model.Party
import dev.smartdialer.model.ScreeningSettings
import dev.smartdialer.platform.telecom.screening.ScreeningRecord

/**
 * The user's choices, as this module reads them while a call rings.
 *
 * Every function may be called on any thread, may take as long as it likes and may throw: each use
 * has a time limit, and a failure lets the call ring. **Throw when the saved choices cannot be
 * read.** Never answer with defaults then, because the default blocking choices block spam.
 * Build nothing until a function is called, so that a call waits for nothing it does not need.
 */
interface CallData {
    /** The blocking choices. */
    suspend fun blockingConfig(): BlockingConfig

    /** The screening choices. Only decides what the rules would have liked to do. */
    suspend fun screeningSettings(): ScreeningSettings = ScreeningSettings()

    /** The imported spam and name lists. Open them inside the first lookup, not before. */
    val callerLists: CallerLists

    /** How numbers are written where the SIM is from, or null when not known. */
    fun homePlan(): DiallingPlan?

    /** What the sensors may do. */
    suspend fun gestureSettings(): GestureSettings

    /**
     * Told after a call was decided, so that the app can keep it with the number, encrypted. This
     * module itself saves no numbers.
     */
    suspend fun screened(record: ScreeningRecord, party: Party) = Unit
}
