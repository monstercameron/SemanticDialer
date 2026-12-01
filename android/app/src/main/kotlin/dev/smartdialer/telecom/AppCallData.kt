package dev.smartdialer.telecom

import dev.smartdialer.data.RealBundle
import dev.smartdialer.domain.lists.CallerLists
import dev.smartdialer.domain.recording.Reading
import dev.smartdialer.domain.rules.DiallingPlan
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.GestureSettings
import dev.smartdialer.model.ScreeningSettings
import dev.smartdialer.platform.telecom.CallData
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
    /** Whether a call that may be a call back after an emergency is ringing. */
    private val callbackRinging: () -> Boolean,
) : CallData {
    override suspend fun blockingConfig(): BlockingConfig =
        when (val reading = saved().consent.blockingRules().first()) {
            is Reading.Value -> reading.value
            Reading.Unreadable -> throw SavedChoicesUnreadable()
        }

    override suspend fun screeningSettings(): ScreeningSettings = readable().repositories.settings.screening.value.value

    override fun homePlan(): DiallingPlan? = home()

    // Nothing the sensors do may stand between the user and a call back after an emergency.
    override suspend fun gestureSettings(): GestureSettings = if (callbackRinging()) {
        GestureSettings(flipToSilence = false, pocketProtection = false)
    } else {
        readable().repositories.settings.gestures.value.value
    }

    private suspend fun readable(): RealBundle =
        saved().also { if (it.unavailable != null) throw SavedChoicesUnreadable() }
}
