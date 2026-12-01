package dev.smartdialer.telecom

import dev.smartdialer.data.RealBundle
import dev.smartdialer.data.unavailableBundle
import dev.smartdialer.domain.lists.CallerLists
import dev.smartdialer.domain.lists.ListedCaller
import dev.smartdialer.domain.recording.Reading
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.GestureSettings
import dev.smartdialer.storage.db.ConsentReadings
import dev.smartdialer.storage.db.UnavailableConsentReadings
import dev.smartdialer.storage.db.UnavailableReason
import dev.smartdialer.testing.data.FakeRepositories
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AppCallDataTest {
    private val phone = FakeRepositories()
    private val blocking = BlockingConfig(blockHidden = true)
    private var callback = false

    private val readable = RealBundle(
        phone.repositories,
        object : ConsentReadings by UnavailableConsentReadings {
            override fun blockingRules(): Flow<Reading<BlockingConfig>> = flowOf(Reading.Value(blocking))
        },
    )

    private fun data(bundle: RealBundle) =
        AppCallData({ bundle }, CallerLists { _, _, _ -> ListedCaller.Nothing }, { null }) { callback }

    @Test
    fun theSavedChoicesAreGiven() = runTest {
        assertEquals(blocking, data(readable).blockingConfig())
        assertEquals(GestureSettings(), data(readable).gestureSettings())
    }

    @Test
    fun choicesThatCannotBeReadAreThrownAndNeverDefaulted() {
        val lost = data(
            unavailableBundle(
                UnavailableReason.KeyUnavailable,
                phone.repositories.contacts,
                phone.repositories.callLog,
            ),
        )
        assertThrows(SavedChoicesUnreadable::class.java) { runTest { lost.blockingConfig() } }
        assertThrows(SavedChoicesUnreadable::class.java) { runTest { lost.screeningSettings() } }
        assertThrows(SavedChoicesUnreadable::class.java) { runTest { lost.gestureSettings() } }
    }

    @Test
    fun noSensorActsWhileAPossibleEmergencyCallbackRings() = runTest {
        callback = true
        assertEquals(
            GestureSettings(flipToSilence = false, pocketProtection = false),
            data(readable).gestureSettings(),
        )
    }
}
