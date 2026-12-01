package dev.smartdialer.telecom

import dev.smartdialer.data.RealBundle
import dev.smartdialer.domain.lists.CallerLists
import dev.smartdialer.domain.recording.Reading
import dev.smartdialer.domain.rules.DiallingPlan
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.GestureSettings
import dev.smartdialer.model.Party
import dev.smartdialer.model.ScreeningSettings
import dev.smartdialer.platform.telecom.CallData
import dev.smartdialer.platform.telecom.screening.ScreeningRecord
import kotlinx.coroutines.flow.first

/** The user's saved choices cannot be read, so nothing may be done to a call on their account. */
internal class SavedChoicesUnreadable : IllegalStateException("Saved choices cannot be read.")

/**
 * What screening and the sensors read while a call rings, from the real database. Whatever cannot
 * be read is thrown, never replaced by a default, because the default blocking choices block spam.
 */
internal class AppCallData(
    private val saved: suspend () -> RealBundle,
    override val callerLists: CallerLists,
    private val home: () -> DiallingPlan?,
    /** Told of each decision about a call, after Android has its answer. */
    private val decided: suspend (ScreeningRecord) -> Unit = {},
) : CallData {
    override suspend fun blockingConfig(): BlockingConfig =
        when (val reading = saved().consent.blockingRules().first()) {
            is Reading.Value -> reading.value
            Reading.Unreadable -> throw SavedChoicesUnreadable()
        }

    override suspend fun screeningSettings(): ScreeningSettings = readable().repositories.settings.screening.value.value

    override fun homePlan(): DiallingPlan? = home()

    override suspend fun gestureSettings(): GestureSettings = readable().repositories.settings.gestures.value.value

    // The number is not kept here: what is told of a blocked call names nobody.
    override suspend fun screened(record: ScreeningRecord, party: Party) = decided(record)

    private suspend fun readable(): RealBundle =
        saved().also { if (it.unavailable != null) throw SavedChoicesUnreadable() }
}
