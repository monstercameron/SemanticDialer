// Real-time text of one call: Android's flags, the state of the channel, and the threads that read
// and write it. Nothing here is saved or logged.

package dev.smartdialer.phone

import android.telecom.Call
import android.telecom.Connection
import android.telecom.PhoneAccount
import dev.smartdialer.domain.telecom.appendRtt
import dev.smartdialer.model.RttProblem
import dev.smartdialer.model.RttSession
import java.io.IOException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/** One open channel of text: Android's `Call.RttCall`. Neither function belongs on the main thread. */
internal interface RttPipe {
    /** Waits for text from the other side. Null when the channel is over. */
    fun read(): String?

    @Throws(IOException::class)
    fun write(text: String)
}

internal class AndroidRttPipe(private val channel: Call.RttCall) : RttPipe {
    override fun read(): String? = channel.read()

    override fun write(text: String) = channel.write(text)
}

/** From Android 17 an account says whether its text calls can go back to voice only. */
private const val STOP_SDK = 37

/** `PhoneAccount.CAPABILITY_CHANGE_RTT_CALL_TO_AUDIO_CALL`, new in Android 17. */
private const val CAPABILITY_BACK_TO_AUDIO = 0x100000

/** What Android's flags allow for the text of one call. */
internal data class RttOffer(
    val canRequest: Boolean = false,
    val canStop: Boolean = false,
    /** Only the other side's support is missing. */
    val otherSideMissing: Boolean = false,
)

/**
 * What may be asked now. Asking needs both flags: the account's `PhoneAccount.CAPABILITY_RTT` and
 * the call's `Call.Details.CAPABILITY_REMOTE_PARTY_SUPPORTS_RTT`. [account] and [call] are those
 * capability bits. Android carries text on one call at a time ([textElsewhere]), and not on a
 * [conference] or a [video] call.
 */
internal fun rttOffer(
    sdk: Int,
    state: Int,
    account: Int,
    call: Int,
    conference: Boolean = false,
    video: Boolean = false,
    textElsewhere: Boolean = false,
): RttOffer {
    val canStop = sdk >= STOP_SDK && account and CAPABILITY_BACK_TO_AUDIO != 0
    val fits = state == Call.STATE_ACTIVE && !conference && !video && !textElsewhere
    if (!fits || account and PhoneAccount.CAPABILITY_RTT == 0) return RttOffer(canStop = canStop)
    val other = call and Call.Details.CAPABILITY_REMOTE_PARTY_SUPPORTS_RTT != 0
    return RttOffer(canRequest = other, canStop = canStop, otherSideMissing = !other)
}

/** Why a request this side made did not start text; [status] is a `Connection.RttModifyStatus`. */
internal fun rttProblem(status: Int): RttProblem = when (status) {
    Connection.RttModifyStatus.SESSION_MODIFY_REQUEST_REJECTED_BY_REMOTE -> RttProblem.Declined
    Connection.RttModifyStatus.SESSION_MODIFY_REQUEST_TIMED_OUT -> RttProblem.TimedOut
    else -> RttProblem.Failed
}

/** The session the screens see: what happened ([now]) within what Android allows ([offer]). */
internal fun rttSession(now: RttSession, offer: RttOffer, offeredAtRing: Boolean): RttSession = now.copy(
    canRequest = offer.canRequest && !now.active && !now.asking && now.request == null,
    canStop = offer.canStop && now.active,
    otherSideMissing = offer.otherSideMissing && !now.active && !now.asking && now.request == null,
    offeredAtRing = offeredAtRing,
)

/**
 * The text of one call. Use it from the main thread: [post] brings what the reading and writing
 * threads find back to it, and [changed] is told there after each change. [reading] runs the one
 * blocking read loop of a channel; [writer] makes the single thread that keeps writes in order.
 */
internal class RttLink(
    private val post: (() -> Unit) -> Unit,
    private val changed: () -> Unit,
    private val reading: (Runnable) -> Unit = { daemon(it, "rtt-read").start() },
    private val writer: () -> ExecutorService = {
        Executors.newSingleThreadExecutor { daemon(it, "rtt-write") }
    },
) {
    private class Channel(val source: Any, val pipe: RttPipe, val writes: ExecutorService)

    private var channel: Channel? = null

    /** What happened so far. [rttSession] adds what is allowed. */
    var session = RttSession()
        private set

    /** Text is on, over [pipe]. [source] tells a new channel of Android's from the one in use. */
    fun connect(source: Any, pipe: RttPipe) {
        if (channel?.source === source) return
        channel?.writes?.shutdown()
        val next = Channel(source, pipe, writer())
        channel = next
        update(session.copy(active = true, asking = false, request = null, ended = false, problem = null))
        reading(Runnable { listen(next) })
    }

    /** Text is off. The lines stay for as long as the call does. */
    fun disconnect() {
        val old = channel ?: return
        channel = null
        old.writes.shutdown()
        update(session.copy(active = false, ended = true, request = null, asking = false))
    }

    /** This side has asked for text. */
    fun asked() = update(session.copy(asking = true, problem = null))

    /** The other side asks for text; [id] answers it. */
    fun requested(id: Int) = update(session.copy(request = id, problem = null))

    /** The request has been answered, or null when there is none. */
    fun takeRequest(): Int? {
        val id = session.request ?: return null
        update(session.copy(request = null))
        return id
    }

    fun failed(problem: RttProblem) = update(session.copy(asking = false, problem = problem))

    /** Sends [text] after all that was sent before. False when there is no channel. */
    fun type(text: String): Boolean {
        val open = channel ?: return false
        try {
            open.writes.execute {
                try {
                    open.pipe.write(text)
                } catch (broken: IOException) {
                    post { if (channel === open) failed(RttProblem.SendFailed) }
                }
            }
        } catch (closed: RejectedExecutionException) {
            return false
        }
        update(session.copy(lines = appendRtt(session.lines, mine = true, chunk = text), problem = null))
        return true
    }

    /** The call is gone: nothing more is read, written or told. */
    fun close() {
        channel?.writes?.shutdown()
        channel = null
        session = RttSession()
    }

    /** Runs on the reading thread until Android closes the channel or another one replaces it. */
    private fun listen(open: Channel) {
        while (true) {
            val chunk = open.pipe.read() ?: return
            if (open.writes.isShutdown) return
            if (chunk.isEmpty()) continue
            post {
                if (channel === open) {
                    update(session.copy(lines = appendRtt(session.lines, mine = false, chunk = chunk)))
                }
            }
        }
    }

    private fun update(next: RttSession) {
        session = next
        changed()
    }

    private companion object {
        fun daemon(task: Runnable, name: String) = Thread(task, name).apply { isDaemon = true }
    }
}
