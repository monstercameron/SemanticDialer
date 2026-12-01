// The contact names that call notifications show.

package dev.smartdialer.callscreen

import dev.smartdialer.model.PhoneNumber
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * The names of the people on the calls. A notification is posted at once, with whatever is known,
 * and again when a name arrives, so that no call waits for the contacts. [lookup] gives null where
 * contacts may not be read, and then the number stays. Main thread only.
 */
internal class CallNames(
    private val lookup: suspend (PhoneNumber) -> String?,
    private val scope: CoroutineScope,
    /** A name has arrived. It must not call back into [nameOf] before returning. */
    private val found: () -> Unit,
) {
    private val names = HashMap<String, String>()
    private val asked = HashMap<String, Job>()

    /** The name of whoever has [number] as far as it is known now. The first question starts looking. */
    fun nameOf(number: String): String? {
        if (number !in asked) {
            asked[number] = scope.launch {
                val name = look(PhoneNumber(number))?.takeIf { it.isNotBlank() } ?: return@launch
                names[number] = name
                found()
            }
        }
        return names[number]
    }

    /** Forgets everyone, so that the next call reads the contacts as they are then. */
    fun clear() {
        asked.values.forEach { it.cancel() }
        asked.clear()
        names.clear()
    }

    // Contacts that cannot be read only mean that the number is shown.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun look(number: PhoneNumber): String? = try {
        lookup(number)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
}
