package dev.smartdialer.model

/*
 * Real-time text (RTT) on a live call: text that the other side sees as it is typed. None of it is
 * saved; it lives only as long as the call.
 */

/** One line of the conversation. It is [open] while its writer may still add to it or erase. */
data class RttLine(val id: Int, val mine: Boolean, val text: String, val open: Boolean = true)

/** Why real-time text did not start, or stopped working. */
enum class RttProblem {
    /** The other side said no. */
    Declined,

    /** Nobody answered the request in time. */
    TimedOut,

    /** The network or the phone could not do it. */
    Failed,

    /** Something typed could not be sent. */
    SendFailed,
}

/** Real-time text on one call: what Android allows now and what has happened. */
data class RttSession(
    /** Text can be sent and received now. */
    val active: Boolean = false,
    /** It may be asked for now: Android says the account and the other side both support it. */
    val canRequest: Boolean = false,
    /** Android says it can be turned off while the call goes on. */
    val canStop: Boolean = false,
    /** The other side asks to start it, and has not been answered. The number is Android's. */
    val request: Int? = null,
    /** This side has asked and waits for the answer. */
    val asking: Boolean = false,
    /** It was on during this call and is off now. */
    val ended: Boolean = false,
    /** The call's account supports it, but the other side has not been reported to. */
    val otherSideMissing: Boolean = false,
    /** The call is ringing and arrived with real-time text. */
    val offeredAtRing: Boolean = false,
    val problem: RttProblem? = null,
    /** What was typed by both sides, in the order the lines began. */
    val lines: List<RttLine> = emptyList(),
) {
    /** What is typed is private, so it is left out of anything printed. */
    override fun toString(): String = "RttSession(active=$active, lines=${lines.size})"
}
