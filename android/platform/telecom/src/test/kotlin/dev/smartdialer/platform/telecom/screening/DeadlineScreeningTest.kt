package dev.smartdialer.platform.telecom.screening

import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.CallerVerification
import dev.smartdialer.model.Party
import dev.smartdialer.platform.telecom.CALLER
import dev.smartdialer.platform.telecom.Cancellable
import dev.smartdialer.platform.telecom.FakeStore
import dev.smartdialer.platform.telecom.Phone
import dev.smartdialer.testing.platform.TestTimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

private val blocked = BlockingConfig(blockedNumbers = listOf(CALLER))

@OptIn(ExperimentalCoroutinesApi::class)
class DeadlineScreeningTest {
    @Test
    fun answersOnceRemembersFirstAndTellsTheAppAfterwards() = runTest {
        val phone = Phone(this)
        phone.data.config = { blocked }
        val call = phone.incoming()
        val answers = mutableListOf<ScreeningVerdict>()

        phone.deadline().start(call, ScreeningSource.Screening) {
            assertEquals(CallTreatment.Block, phone.journal.find(call.createdAt, null)?.record?.treatment)
            assertTrue(phone.data.kept.isEmpty())
            answers += it
        }
        advanceTimeBy(10_000)

        assertEquals(listOf(CallTreatment.Block), answers.map { it.treatment })
        assertEquals(Party.Known(CALLER), phone.data.kept.single().second)
        assertEquals(ScreeningOutcome.Decided, phone.data.kept.single().first.outcome)
        assertEquals(1, phone.journal.recent().size)
        assertTrue("journal" in phone.store.values)
    }

    @Test
    fun letsTheCallRingAtTheDeadlineAndIgnoresALateDecision() = runTest {
        val phone = Phone(this)
        // Stuck in work that cannot be cancelled.
        phone.data.config = {
            withContext(NonCancellable) { delay(10_000) }
            blocked
        }
        val answers = mutableListOf<ScreeningVerdict>()
        val call = phone.incoming(verification = CallerVerification.Passed)

        phone.deadline().start(call, ScreeningSource.Screening) { answers += it }
        advanceTimeBy(2_999)
        assertTrue(answers.isEmpty())
        advanceTimeBy(2)

        val answer = answers.single()
        assertEquals(CallTreatment.Ring, answer.treatment)
        assertEquals(ScreeningOutcome.TimedOut, answer.outcome)
        assertEquals(CallerVerification.Passed, answer.signals.verification)

        advanceTimeBy(20_000)
        assertEquals(1, answers.size)
        assertEquals(ScreeningOutcome.TimedOut, phone.journal.recent().single().outcome)
    }

    @Test
    fun letsTheCallRingWhenAnythingThrows() = runTest {
        for (failure in listOf(IllegalStateException(), OutOfMemoryError(), StackOverflowError())) {
            val phone = Phone(this)
            phone.data.config = { throw failure }
            val answers = mutableListOf<ScreeningVerdict>()

            phone.deadline().start(phone.incoming(), ScreeningSource.Screening) { answers += it }
            advanceTimeBy(10_000)

            assertEquals(ScreeningOutcome.Failed, answers.single().outcome)
            assertEquals(CallTreatment.Ring, answers.single().treatment)
        }
    }

    @Test
    fun answersEvenWhenItsScopeIsGone() = runTest {
        val phone = Phone(this)
        val gone = CoroutineScope(Job() + StandardTestDispatcher(testScheduler)).apply { cancel() }
        val answers = mutableListOf<ScreeningVerdict>()

        phone.deadline(gone).start(phone.incoming(), ScreeningSource.Screening) { answers += it }
        runCurrent()

        assertEquals(CallTreatment.Ring, answers.single().treatment)
    }

    @Test
    fun aFailingAnswerStoreOrListenerBreaksNothing() = runTest {
        val phone = Phone(this)
        var asked = 0
        phone.store.broken = true
        val screening = DeadlineScreening(
            decide = { ScreeningVerdict(CallTreatment.Ring) },
            journal = phone.journal,
            time = phone.time,
            scope = phone.background,
            timer = { _, _ -> Cancellable {} },
            decided = { _, _ -> error("storage is closed") },
        )

        screening.start(phone.incoming(), ScreeningSource.Screening) {
            asked++
            error("Android went away")
        }
        advanceUntilIdle()
        runCurrent()

        assertEquals(1, asked)
    }

    @Test
    fun keepsNoRecordOfOutgoingCalls() = runTest {
        val phone = Phone(this)
        val answers = mutableListOf<ScreeningVerdict>()

        phone.deadline().start(
            phone.incoming(direction = ScreenedDirection.Outgoing),
            ScreeningSource.Screening,
        ) { answers += it }
        advanceTimeBy(5_000)

        assertEquals(1, answers.size)
        assertTrue(phone.journal.recent().isEmpty())
        assertTrue(phone.data.kept.isEmpty())
    }

    @Test
    fun theDeadlineHoldsWhileAThreadIsBlocked() {
        val release = CountDownLatch(1)
        val timer = Executors.newSingleThreadScheduledExecutor()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val answers = LinkedBlockingQueue<ScreeningVerdict>()
        val screening = DeadlineScreening(
            decide = {
                release.await()
                ScreeningVerdict(CallTreatment.Block)
            },
            journal = ScreeningJournal(FakeStore(), TestTimeSource()),
            time = TestTimeSource(),
            scope = scope,
            timer = { delay, task ->
                val pending = timer.schedule(task, delay.toMillis(), TimeUnit.MILLISECONDS)
                Cancellable { pending.cancel(false) }
            },
            limit = java.time.Duration.ofMillis(50),
        )
        try {
            val call = ScreenedCall(
                CALLER,
                hidden = false,
                ScreenedDirection.Incoming,
                CallerVerification.NotChecked,
                Instant.EPOCH,
            )

            screening.start(call, ScreeningSource.Screening) { answers.add(it) }

            assertEquals(ScreeningOutcome.TimedOut, answers.poll(5, TimeUnit.SECONDS)?.outcome)
        } finally {
            release.countDown()
            scope.cancel()
            timer.shutdownNow()
        }
    }
}
