package dev.smartdialer.phone

import android.telecom.Call
import android.telecom.Connection
import android.telecom.PhoneAccount
import dev.smartdialer.model.RttProblem
import dev.smartdialer.model.RttSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** The text of one call against a pretend channel, with real reading and writing threads. */
class RttLinkTest {
    private class FakePipe : RttPipe {
        private val incoming = LinkedBlockingQueue<List<String>>()
        val written = LinkedBlockingQueue<Pair<String, Thread>>()
        val readers = LinkedBlockingQueue<Thread>()
        var broken = false

        fun hear(text: String) = incoming.put(listOf(text))

        fun end() = incoming.put(emptyList())

        override fun read(): String? {
            readers.put(Thread.currentThread())
            return incoming.take().firstOrNull()
        }

        override fun write(text: String) {
            if (broken) throw IOException("gone")
            written.put(text to Thread.currentThread())
        }
    }

    /** What the other threads hand back to the main one, run here by the test. */
    private val main = LinkedBlockingQueue<() -> Unit>()
    private var changes = 0
    private val link = RttLink(post = { main.put(it) }, changed = { changes++ })

    private fun runMain() = assertNotNull("Nothing came back", main.poll(5, TimeUnit.SECONDS)?.also { it() })

    private fun <T> LinkedBlockingQueue<T>.next(): T = checkNotNull(poll(5, TimeUnit.SECONDS))

    @Test
    fun textIsReadAndWrittenAwayFromTheMainThread() {
        val pipe = FakePipe()
        link.connect(pipe, pipe)
        pipe.hear("Hi")
        runMain()
        assertTrue(link.type("Yes"))
        val (text, writer) = pipe.written.next()
        assertEquals("Yes", text)
        assertFalse(writer === Thread.currentThread())
        assertFalse(pipe.readers.next() === Thread.currentThread())
        assertEquals(listOf(false to "Hi", true to "Yes"), link.session.lines.map { it.mine to it.text })
        pipe.end()
    }

    @Test
    fun writesKeepTheirOrder() {
        val pipe = FakePipe()
        link.connect(pipe, pipe)
        val sent = (0 until 200).map { it.toString() }
        sent.forEach { assertTrue(link.type(it)) }
        assertEquals(sent, sent.map { pipe.written.next().first })
        pipe.end()
    }

    @Test
    fun aFailedWriteIsSaid() {
        val pipe = FakePipe().apply { broken = true }
        link.connect(pipe, pipe)
        link.type("a")
        runMain()
        assertEquals(RttProblem.SendFailed, link.session.problem)
        pipe.end()
    }

    @Test
    fun nothingCanBeTypedWithoutAChannel() {
        assertFalse(link.type("a"))
        val pipe = FakePipe()
        link.connect(pipe, pipe)
        link.disconnect()
        assertFalse(link.type("a"))
        assertTrue(link.session.ended)
        pipe.end()
    }

    @Test
    fun textFromAChannelThatHasGoneIsDropped() {
        val old = FakePipe()
        link.connect(old, old)
        old.hear("late")
        val pending = checkNotNull(main.poll(5, TimeUnit.SECONDS))
        link.disconnect()
        pending()
        assertEquals(emptyList<Any>(), link.session.lines)
        old.end()
    }

    @Test
    fun theSameChannelIsNotReadTwice() {
        val pipe = FakePipe()
        link.connect(pipe, pipe)
        pipe.readers.next()
        val before = changes
        link.connect(pipe, FakePipe())
        assertEquals(before, changes)
        assertNull(pipe.readers.poll(100, TimeUnit.MILLISECONDS))
        pipe.end()
    }

    @Test
    fun aRequestIsAnsweredOnceAndTextStartingClearsIt() {
        link.requested(7)
        assertEquals(7, link.takeRequest())
        assertNull(link.takeRequest())
        link.asked()
        assertTrue(link.session.asking)
        link.failed(RttProblem.Declined)
        assertFalse(link.session.asking)
        link.asked()
        link.requested(8)
        val pipe = FakePipe()
        link.connect(pipe, pipe)
        assertEquals(RttSession(active = true), link.session)
        link.close()
        assertEquals(RttSession(), link.session)
        pipe.end()
    }

    private val both = Call.Details.CAPABILITY_REMOTE_PARTY_SUPPORTS_RTT

    private fun offer(
        state: Int = Call.STATE_ACTIVE,
        account: Int = PhoneAccount.CAPABILITY_RTT,
        call: Int = both,
        sdk: Int = 36,
        conference: Boolean = false,
        video: Boolean = false,
        elsewhere: Boolean = false,
    ) = rttOffer(sdk, state, account, call, conference, video, elsewhere)

    @Test
    fun askingNeedsBothFlagsAndAPlainActiveCall() {
        assertTrue(offer().canRequest)
        assertEquals(RttOffer(otherSideMissing = true), offer(call = 0))
        assertEquals(RttOffer(), offer(account = 0))
        assertEquals(RttOffer(), offer(state = Call.STATE_RINGING))
        assertEquals(RttOffer(), offer(state = Call.STATE_HOLDING))
        assertEquals(RttOffer(), offer(conference = true))
        assertEquals(RttOffer(), offer(video = true))
        assertEquals(RttOffer(), offer(elsewhere = true))
    }

    @Test
    fun stoppingIsOfferedOnlyWhereAndroidSaysItCan() {
        val can = PhoneAccount.CAPABILITY_RTT or 0x100000
        assertTrue(offer(account = can, sdk = 37).canStop)
        assertFalse(offer(account = can, sdk = 36).canStop)
        assertFalse(offer(sdk = 37).canStop)
    }

    @Test
    fun theSessionOffersOnlyWhatMakesSenseNow() {
        val all = RttOffer(canRequest = true, canStop = true)
        assertTrue(rttSession(RttSession(), all, false).canRequest)
        assertFalse(rttSession(RttSession(), all, false).canStop)
        assertFalse(rttSession(RttSession(active = true), all, false).canRequest)
        assertTrue(rttSession(RttSession(active = true), all, false).canStop)
        assertFalse(rttSession(RttSession(asking = true), all, false).canRequest)
        assertFalse(rttSession(RttSession(request = 1), all, false).canRequest)
    }

    @Test
    fun whyARequestFailedIsKept() {
        val status = Connection.RttModifyStatus.SESSION_MODIFY_REQUEST_REJECTED_BY_REMOTE
        assertEquals(RttProblem.Declined, rttProblem(status))
        assertEquals(
            RttProblem.TimedOut,
            rttProblem(Connection.RttModifyStatus.SESSION_MODIFY_REQUEST_TIMED_OUT),
        )
        assertEquals(RttProblem.Failed, rttProblem(Connection.RttModifyStatus.SESSION_MODIFY_REQUEST_INVALID))
    }
}
