package dev.smartdialer.androiddata.voicemail

import android.provider.VoicemailContract.Status
import android.provider.VoicemailContract.Voicemails
import dev.smartdialer.androiddata.UnavailableReason
import dev.smartdialer.androiddata.contacts.ContactMatcher
import dev.smartdialer.androiddata.contacts.ContactMatching
import dev.smartdialer.domain.data.MessageFilter
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.domain.voicemail.VoicemailAudio
import dev.smartdialer.domain.voicemail.VoicemailBlock
import dev.smartdialer.domain.voicemail.VoicemailChange
import dev.smartdialer.domain.voicemail.VoicemailInbox
import dev.smartdialer.domain.voicemail.VoicemailProblem
import dev.smartdialer.domain.voicemail.VoicemailSetup
import dev.smartdialer.domain.voicemail.VoicemailState
import dev.smartdialer.domain.voicemail.voicemailId
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.MessageOrigin
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class VoicemailRepositoryTest {
    private val phone = FakeVoicemails()
    private val ada = PersonId("ada")
    private val contactChanges = MutableStateFlow(0L)
    private var adaNumber = "7075550190"

    private val contacts = object : ContactMatching {
        override fun changes() = contactChanges

        override suspend fun matcher() = object : ContactMatcher {
            override val unavailable: UnavailableReason? = null

            override fun personFor(number: PhoneNumber) = ada.takeIf { number.raw == adaNumber }
        }
    }

    private fun TestScope.repository(): AndroidVoicemailRepository {
        val dispatcher = StandardTestDispatcher(testScheduler)
        return AndroidVoicemailRepository(phone, contacts, AppDispatchers(dispatcher, dispatcher, dispatcher))
    }

    private suspend fun AndroidVoicemailRepository.now(filter: MessageFilter = MessageFilter(), limit: Int = 50) =
        inbox(filter, limit).first()

    @Test
    fun mapsAVoicemailToAMessage() = runTest {
        val id = phone.add(date = 5_000, transcript = "Call me", seconds = 42)
        phone.add(date = 1_000, number = "", read = true, content = false, transcript = " ", seconds = -1)
        val (first, second) = repository().now().messages

        assertEquals(voicemailId(id), first.id)
        assertEquals(Party.Known(PhoneNumber("7075550190"), ada), first.party)
        assertEquals(Instant.ofEpochMilli(5_000), first.receivedAt)
        assertEquals(Duration.ofSeconds(42), first.duration)
        assertEquals(MessageOrigin.CarrierVoicemail, first.origin)
        assertTrue(first.unread)
        assertEquals("Call me", first.transcript)
        assertEquals(audioRef(id), first.audio)
        assertNull(first.call)
        assertNull(first.consent)

        assertEquals(Party.Hidden, second.party)
        assertFalse(second.unread)
        assertNull(second.transcript)
        assertNull(second.audio)
        assertEquals(Duration.ZERO, second.duration)
    }

    @Test
    fun pagesPastAThousandRowsEvenWhenDatesTieAndNewerRowsAreHidden() = runTest {
        val first = phone.add(date = 1_000)
        repeat(1_000) { phone.add(date = 1_000) }
        repeat(VOICEMAIL_PAGE_ROWS) { phone.add(date = 2_000, source = "old.carrier") }
        val repository = repository()

        val newest = repository.now(limit = 20)
        assertEquals(20, newest.messages.size)
        assertFalse(newest.whole)
        assertTrue(phone.pageReads.size <= 6)
        assertTrue(phone.pageReads.all { it <= VOICEMAIL_PAGE_ROWS })

        val expanded = repository.now(limit = 1_001)
        assertTrue(expanded.whole)
        val ids = expanded.messages.map { it.id }
        assertEquals((1_001L downTo first).map(::voicemailId), ids)
    }

    @Test
    fun transcriptionDiscoveryPagesThroughHiddenRowsAndTiedDates() = runTest {
        val oldest = phone.add(date = 1_000, content = false)
        repeat(1_000) { phone.add(date = 1_000) }
        repeat(VOICEMAIL_PAGE_ROWS + 1) { phone.add(date = 2_000, source = "old.carrier") }
        val seen = mutableListOf<MessageId>()
        repository().transcriptionPages(VOICEMAIL_PAGE_ROWS).collect { page ->
            assertTrue(page.size <= VOICEMAIL_PAGE_ROWS)
            seen += page.map { it.id }
            if (page.last().id == voicemailId(oldest)) assertNull(page.last().audio)
        }

        assertEquals((1_001L downTo oldest).map(::voicemailId), seen)
        assertTrue(phone.pageReads.all { it <= VOICEMAIL_PAGE_ROWS })
        assertTrue(phone.fetches.isEmpty())
    }

    @Test
    fun aThousandVisibleRowsMakeAWholeInboxIfNoMoreMatch() = runTest {
        repeat(1_000) { phone.add(date = it.toLong()) }
        phone.add(date = 0, source = "old.carrier")

        val inbox = repository().now(limit = 1_000)

        assertEquals(1_000, inbox.messages.size)
        assertTrue(inbox.whole)
    }

    @Test
    fun looksUpAnOldRowBeforeDecidingItsTextCanGo() = runTest {
        val old = phone.add(date = 1_000)
        val date = Instant.ofEpochMilli(1_000)
        val repository = repository()
        val id = voicemailId(old)

        assertFalse(repository.confirmedMissing(id, date))
        phone.row(old)[Voicemails.SOURCE_PACKAGE] = "old.carrier"
        assertFalse(repository.confirmedMissing(id, date))
        phone.rows.remove(phone.row(old))
        phone.voicemailsFail = true
        assertFalse(repository.confirmedMissing(id, date))
        phone.voicemailsFail = false
        assertTrue(repository.confirmedMissing(id, date))
    }

    @Test
    fun saysThereIsNoSourceRatherThanAnEmptyWorkingList() = runTest {
        val inbox = repository().now()
        assertEquals(VoicemailInbox(VoicemailState.NoSource), inbox)
        assertTrue(inbox.callVoicemailInstead)
    }

    @Test
    fun isReadyOnlyWhenASourceSaysSo() = runTest {
        phone.report()
        val inbox = repository().now()
        assertEquals(VoicemailState.Ready(), inbox.state)
        assertTrue(inbox.messages.isEmpty())
        assertFalse(inbox.callVoicemailInstead)
    }

    @Test
    fun readsEverySetupState() = runTest {
        val report = phone.report()
        val repository = repository()
        mapOf(
            Status.CONFIGURATION_STATE_NOT_CONFIGURED to VoicemailSetup.NotSetUp,
            Status.CONFIGURATION_STATE_CAN_BE_CONFIGURED to VoicemailSetup.CanBeSetUp,
            Status.CONFIGURATION_STATE_CONFIGURING to VoicemailSetup.SettingUp,
            Status.CONFIGURATION_STATE_FAILED to VoicemailSetup.Failed,
            Status.CONFIGURATION_STATE_DISABLED to VoicemailSetup.TurnedOff,
            -5 to VoicemailSetup.Unknown,
            null to VoicemailSetup.Unknown,
        ).forEach { (value, setup) ->
            report[Status.CONFIGURATION_STATE] = value
            assertEquals(VoicemailState.NotWorking(setup), repository.now().state)
        }
    }

    @Test
    fun readsTheProblemsOfAWorkingSource() = runTest {
        val report = phone.report(quotaUsed = 20, quotaTotal = 20)
        val repository = repository()
        mapOf(
            Status.DATA_CHANNEL_STATE_NO_CONNECTION to VoicemailProblem.NoConnection,
            Status.DATA_CHANNEL_STATE_NO_CONNECTION_CELLULAR_REQUIRED to VoicemailProblem.MobileDataNeeded,
            Status.DATA_CHANNEL_STATE_BAD_CONFIGURATION to VoicemailProblem.BadSettings,
            Status.DATA_CHANNEL_STATE_COMMUNICATION_ERROR to VoicemailProblem.ServerError,
            Status.DATA_CHANNEL_STATE_SERVER_ERROR to VoicemailProblem.ServerError,
            Status.DATA_CHANNEL_STATE_SERVER_CONNECTION_ERROR to VoicemailProblem.ServerError,
        ).forEach { (value, problem) ->
            report[Status.DATA_CHANNEL_STATE] = value
            assertEquals(
                VoicemailState.Ready(setOf(problem, VoicemailProblem.MailboxFull)),
                repository.now().state,
            )
        }
        report[Status.DATA_CHANNEL_STATE] = null
        report[Status.QUOTA_TOTAL] = Status.QUOTA_UNAVAILABLE.toLong()
        report[Status.NOTIFICATION_CHANNEL_STATE] = Status.NOTIFICATION_CHANNEL_STATE_NO_CONNECTION
        assertEquals(VoicemailState.Ready(setOf(VoicemailProblem.NotificationsDown)), repository.now().state)
        report[Status.NOTIFICATION_CHANNEL_STATE] = Status.NOTIFICATION_CHANNEL_STATE_MESSAGE_WAITING
        assertEquals(VoicemailState.Ready(setOf(VoicemailProblem.MessagesWaiting)), repository.now().state)
    }

    @Test
    fun hidesDeletedRowsAndOtherCarrierSources() = runTest {
        val current = phone.add(date = 3)
        val stale = phone.add(date = 2, source = "old.vvm")
        val otherApp = phone.add(date = 1, source = "other.app", omtp = false)
        val deleted = phone.add(date = 4)
        phone.row(deleted)[Voicemails.DELETED] = 1
        phone.report(source = "old.vvm")
        val repository = repository()

        val inbox = repository.now()
        assertEquals(listOf(current, otherApp).map(::voicemailId), inbox.messages.map { it.id })
        // The old source's report does not make anything ready.
        assertEquals(VoicemailState.Unconfirmed, inbox.state)
        assertNull(repository.message(voicemailId(stale)).first())
        assertEquals(VoicemailAudio.Gone, repository.audio(voicemailId(deleted)))
        assertEquals(VoicemailChange.Gone, repository.tryDelete(voicemailId(stale)))
        assertEquals(0, phone.writes)

        // Android names no package: carrier standard voicemail is left out.
        phone.packages = emptySet()
        assertEquals(listOf(voicemailId(otherApp)), repository.now().messages.map { it.id })
    }

    @Test
    fun unknownCurrentSourceHidesNothingAndConfirmsNothing() = runTest {
        phone.add(date = 1)
        phone.report()
        phone.packages = null
        val inbox = repository().now()
        assertEquals(1, inbox.messages.size)
        assertEquals(VoicemailState.NotWorking(VoicemailSetup.Unknown), inbox.state)
    }

    @Test
    fun filtersByOriginPersonAndLimit() = runTest {
        phone.add(date = 3, number = "7075550101")
        val hers = phone.add(date = 2)
        phone.add(date = 1)
        val repository = repository()

        assertEquals(2, repository.now(limit = 2).messages.size)
        assertEquals(
            listOf(voicemailId(hers)),
            repository.now(MessageFilter(person = ada), 1).messages.map { it.id },
        )
        val carrier = MessageFilter(origins = setOf(MessageOrigin.CarrierVoicemail))
        assertEquals(3, repository.messages(carrier, 10).first().size)
        val takenHere = MessageFilter(origins = setOf(MessageOrigin.TakenHere))
        assertTrue(repository.messages(takenHere, 10).first().isEmpty())
        // The state does not depend on what is filtered out.
        assertEquals(VoicemailState.Unconfirmed, repository.now(takenHere).state)
        assertNull(repository.message(MessageId("taken-1")).first())
    }

    @Test
    fun saysWhyItIsBlocked() = runTest {
        phone.add(date = 1)
        phone.block = VoicemailBlock.NotDefaultPhoneApp
        val repository = repository()
        val id = voicemailId(1)

        val blocked = VoicemailBlock.NotDefaultPhoneApp
        assertEquals(VoicemailInbox(VoicemailState.Blocked(blocked), whole = false), repository.now())
        assertNull(repository.message(id).first())
        assertEquals(VoicemailChange.Unavailable(blocked), repository.tryMarkRead(id))
        assertEquals(VoicemailChange.Unavailable(blocked), repository.tryDelete(id))
        assertEquals(VoicemailAudio.Unavailable(blocked), repository.audio(id))
        assertFalse(repository.requestSync())
        repository.markRead(id)
        repository.delete(id)
        assertEquals(0, phone.writes)
        assertEquals(0, phone.observerCount)
    }

    @Test
    fun saysWhenAndroidDoesNotAnswer() = runTest {
        phone.voicemailsFail = true
        val failed = VoicemailState.Blocked(VoicemailBlock.SystemError)
        assertEquals(failed, repository().now().state)
        phone.voicemailsFail = false
        phone.statusesFail = true
        assertEquals(failed, repository().now().state)
        phone.add(date = 1)
        assertEquals(VoicemailState.Unconfirmed, repository().now().state)
    }

    @Test
    fun followsChangesWhileCollected() = runTest {
        val repository = repository()
        val seen = mutableListOf<VoicemailInbox>()
        val collecting = launch { repository.inbox(limit = 10).collect { seen += it } }
        runCurrent()
        phone.report()
        runCurrent()
        phone.add(date = 1)
        runCurrent()
        adaNumber = "other"
        contactChanges.value++
        runCurrent()
        collecting.cancel()

        assertEquals(
            listOf(VoicemailState.NoSource, VoicemailState.Ready()),
            seen.take(2).map { it.state },
        )
        assertEquals(listOf(0, 0, 1, 1), seen.map { it.messages.size })
        assertEquals(Party.Known(PhoneNumber("7075550190")), seen.last().messages.single().party)
        assertEquals(1, phone.observerCount)
        repository.close()
        assertEquals(0, phone.observerCount)
    }

    @Test
    fun refreshFillsAListAfterTheRoleIsGiven() = runTest {
        phone.add(date = 1)
        phone.block = VoicemailBlock.NotDefaultPhoneApp
        val repository = repository()
        val seen = mutableListOf<VoicemailInbox>()
        val collecting = launch { repository.inbox(limit = 10).collect { seen += it } }
        runCurrent()
        phone.block = null
        repository.refresh()
        runCurrent()
        collecting.cancel()

        assertEquals(1, seen.last().messages.size)
        assertEquals(1, phone.observerCount)
    }

    @Test
    fun marksReadOnceAndDeletes() = runTest {
        val id = voicemailId(phone.add(date = 1))
        val repository = repository()

        assertEquals(VoicemailChange.Done, repository.tryMarkRead(id))
        assertEquals(VoicemailChange.Done, repository.tryMarkRead(id))
        assertEquals(1, phone.writes)
        assertFalse(repository.message(id).first()!!.unread)

        assertEquals(VoicemailChange.Done, repository.tryDelete(id))
        assertNull(repository.message(id).first())
        assertEquals(VoicemailChange.Gone, repository.tryDelete(id))
        assertEquals(VoicemailChange.Gone, repository.tryMarkRead(MessageId("taken-1")))
        assertEquals(2, phone.writes)
    }

    @Test
    fun reportsAFailedWrite() = runTest {
        val id = voicemailId(phone.add(date = 1))
        phone.writesFail = true
        val failed = VoicemailChange.Unavailable(VoicemailBlock.SystemError)
        assertEquals(failed, repository().tryDelete(id))
        assertEquals(failed, repository().tryMarkRead(id))
    }

    @Test
    fun givesSoundThatIsAlreadyThere() = runTest {
        val row = phone.add(date = 1)
        assertEquals(VoicemailAudio.Ready(audioRef(row), "audio/amr"), repository().audio(voicemailId(row)))
        assertTrue(phone.fetches.isEmpty())
    }

    @Test
    fun asksTheSourceForMissingSoundAndWaits() = runTest {
        val row = phone.add(date = 1, content = false)
        val repository = repository()
        val answer = async { repository.audio(voicemailId(row)) }
        advanceTimeBy(5_000)
        assertFalse(answer.isCompleted)
        assertEquals(listOf(row to CARRIER), phone.fetches)
        phone.deliver(row)

        assertEquals(VoicemailAudio.Ready(audioRef(row), "audio/amr"), answer.await())
    }

    @Test
    fun noticesSoundThatArrivesAtOnce() = runTest {
        val row = phone.add(date = 1, content = false)
        phone.onFetch = phone::deliver
        assertTrue(repository().audio(voicemailId(row)) is VoicemailAudio.Ready)
        assertEquals(0L, currentTime)
    }

    @Test
    fun givesUpOnSoundThatNeverComes() = runTest {
        val row = phone.add(date = 1, content = false)
        assertEquals(VoicemailAudio.NotDownloaded, repository().audio(voicemailId(row)))
        assertEquals(FETCH_TIMEOUT.toMillis(), currentTime)
    }

    @Test
    fun doesNotWaitWhenNoOneCanBeAsked() = runTest {
        val orphan = phone.add(date = 1, content = false, source = null, omtp = false)
        val unsent = phone.add(date = 2, content = false)
        phone.sends = false
        val repository = repository()
        assertEquals(VoicemailAudio.NotDownloaded, repository.audio(voicemailId(orphan)))
        assertEquals(VoicemailAudio.NotDownloaded, repository.audio(voicemailId(unsent)))
        assertEquals(0L, currentTime)
    }

    @Test
    fun stopsWaitingWhenTheVoicemailGoes() = runTest {
        val row = phone.add(date = 1, content = false)
        val repository = repository()
        val answer = async { repository.audio(voicemailId(row)) }
        runCurrent()
        phone.rows.clear()
        phone.announce()
        assertEquals(VoicemailAudio.Gone, answer.await())
    }

    @Test
    fun asksEachSourceOnceToSync() = runTest {
        val repository = repository()
        phone.packages = emptySet()
        assertFalse(repository.requestSync())
        phone.packages = setOf(CARRIER)
        phone.report()
        phone.report(source = "other.app", type = null, account = "2")
        assertTrue(repository.requestSync())
        assertEquals(listOf(CARRIER, "other.app"), phone.syncs)
    }

    @Test
    fun readsOnlyItsOwnReferences() {
        assertEquals(3L, rowOf(audioRef(3)))
        assertNull(rowOf(dev.smartdialer.model.FileRef("recordings/3")))
    }
}
