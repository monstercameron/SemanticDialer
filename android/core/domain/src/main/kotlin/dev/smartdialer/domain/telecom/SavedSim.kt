// The SIM a call goes out with, wherever it is asked for: the keypad, the app's pages, a missed
// call's notification and the widgets.

package dev.smartdialer.domain.telecom

import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.PersonPrefsRepository
import dev.smartdialer.domain.data.choicesFor
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.SimId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** How long placing a call waits to learn the SIM saved for who is called. */
const val SIM_LOOKUP_MILLIS = 3_000L

/**
 * The answer of [lookup], or null when it fails or takes longer than [SIM_LOOKUP_MILLIS]. It runs
 * apart from the caller, so that a read that cannot be interrupted holds no call up.
 */
@Suppress("TooGenericExceptionCaught")
suspend fun <T : Any> boundedSimLookup(lookup: suspend () -> T): T? {
    val apart = CoroutineScope(currentCoroutineContext().minusKey(Job) + SupervisorJob())
    val answer = apart.async { lookup() }
    return try {
        withTimeoutOrNull(SIM_LOOKUP_MILLIS) { answer.await() }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failed: Exception) {
        null
    } finally {
        answer.cancel()
    }
}

/**
 * The SIM saved for a call to [number]: that of [person] when a contact was chosen, and otherwise
 * that of whoever has the number, or of the number itself. Null for the phone's own choice.
 */
suspend fun savedSim(
    number: PhoneNumber,
    person: PersonId?,
    contacts: ContactRepository,
    prefs: PersonPrefsRepository,
): SimId? = if (person != null && person != PersonId.ofNumber(number)) {
    prefs.prefs(person).first().sim
} else {
    choicesFor(number, contacts, prefs).sim
}

/** What was learned: [sim] is null where nothing is saved. */
private class Learned(val sim: SimId?)

/**
 * Calls [number] with the SIM [saved] gives. A number that may be an emergency number is passed on
 * at once and nothing is looked up. A SIM that cannot be learned in time leaves the choice to the
 * phone, after [unknown] has been told.
 */
suspend fun TelecomGateway.placeWithSavedSim(
    number: PhoneNumber,
    saved: suspend () -> SimId?,
    unknown: () -> Unit,
): PlaceResult {
    if (mayBeEmergency(number)) return place(number)
    val learned = boundedSimLookup { Learned(saved()) }
    if (learned == null) unknown()
    return place(number, learned?.sim)
}
