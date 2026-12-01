package dev.smartdialer.telecom

import dev.smartdialer.data.RealBundle
import dev.smartdialer.data.unavailableBundle
import dev.smartdialer.domain.lists.CallerLists
import dev.smartdialer.domain.lists.ListedCaller
import dev.smartdialer.domain.recording.Reading
import dev.smartdialer.domain.rules.RuleReason
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.CallerVerification
import dev.smartdialer.model.GestureSettings
import dev.smartdialer.model.Party
import dev.smartdialer.model.RuleAction
import dev.smartdialer.platform.telecom.screening.CallTreatment
import dev.smartdialer.platform.telecom.screening.ScreeningOutcome
import dev.smartdialer.platform.telecom.screening.ScreeningRecord
import dev.smartdialer.platform.telecom.screening.ScreeningSource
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
import java.time.Instant

class AppCallDataTest {
    private val phone = FakeRepositories()
    private val blocking = BlockingConfig(blockHidden = true)
    private val told = mutableListOf<ScreeningRecord>()

    private val readable = RealBundle(
        phone.repositories,
        object : ConsentReadings by UnavailableConsentReadings {
            override fun blockingRules(): Flow<Reading<BlockingConfig>> = flowOf(Reading.Value(blocking))
        },
    )

    private fun data(bundle: RealBundle) =
        AppCallData({ bundle }, CallerLists { _, _, _ -> ListedCaller.Nothing }, { null }, { told += it })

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
    fun theAppIsToldOfADecision() = runTest {
        val record = ScreeningRecord(
            createdAt = Instant.EPOCH,
            decidedAt = Instant.EPOCH,
            treatment = CallTreatment.Block,
            reason = RuleReason.LikelySpam,
            wanted = RuleAction.Block,
            outcome = ScreeningOutcome.Decided,
            verification = CallerVerification.NotChecked,
            likelySpam = true,
            source = ScreeningSource.Screening,
        )

        data(readable).screened(record, Party.Hidden)

        assertEquals(listOf(record), told)
    }
}
