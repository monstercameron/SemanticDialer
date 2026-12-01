// What export and import need from the stores that belong to Android: the contacts, which are not
// carried, and the call history, which is.
package dev.smartdialer.domain.export

import dev.smartdialer.model.Contact
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import java.time.Duration
import java.time.Instant

/** This phone's contacts, for recognising the same person on another phone. They are only read. */
interface ContactDirectory {
    /** Every contact, or null when the contacts cannot be read. */
    suspend fun everyone(): List<Contact>?

    /**
     * Those of [ids] that are contacts, each under the id asked for, also when Android has since
     * changed it. Null when the contacts cannot be read.
     */
    suspend fun named(ids: Set<PersonId>): Map<PersonId, Contact>?
}

/** What happened to a call, for each kind Android's call history records. Voicemail is not a call. */
enum class HistoryKind { Incoming, Outgoing, Missed, Rejected, Blocked, AnsweredElsewhere }

/** Whether Android was given the caller's number to show. */
enum class HistoryPresentation { Allowed, Restricted, Unknown, Payphone, Unavailable }

/** One entry of Android's call history, with what can be written back on another phone. */
data class HistoryCall(
    /** As Android holds it; empty when there is none. */
    val number: String,
    val presentation: HistoryPresentation,
    val kind: HistoryKind,
    /** To the millisecond, as Android holds it. */
    val startedAt: Instant,
    val duration: Duration,
)

/** What adding calls to the history came to. */
data class HistoryRestore(
    val added: Int = 0,
    val alreadyThere: Int = 0,
    /** Calls of the file that are not in this phone's history because it could not be read or written. */
    val failed: Int = 0,
)

/** Android's call history. Calls are only ever added: nothing here removes or changes one. */
interface CallHistoryStore {
    /** Every call, or null when the history cannot be read. */
    suspend fun read(): List<HistoryCall>?

    /** Adds those of [calls] that are not [already there][missingCalls]. Never throws for a refusal. */
    suspend fun add(calls: List<HistoryCall>): HistoryRestore
}

private fun identity(call: HistoryCall) = call.startedAt.toEpochMilli() to PhoneNumber(call.number).normalized()

/**
 * The calls of [wanted] that are not in [here], each once. Two entries are the same call when they
 * began at the same millisecond with the same number, which is also how the app names a call, so
 * that notes and recordings find a restored call again.
 */
fun missingCalls(here: List<HistoryCall>, wanted: List<HistoryCall>): List<HistoryCall> {
    val seen = here.mapTo(HashSet(), ::identity)
    return wanted.filter { seen.add(identity(it)) }
}

/** The phone's own stores. */
class PhoneStores(val contacts: ContactDirectory, val calls: CallHistoryStore)
