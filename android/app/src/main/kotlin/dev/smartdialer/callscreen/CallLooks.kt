// What the callers' saved portraits add to the call notifications.

package dev.smartdialer.callscreen

import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Portrait
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** What one caller's saved portrait asks of the call notification. */
internal data class CallLook<out T : Any>(
    /** A ringing call takes the whole screen of a phone in use, instead of showing a banner. */
    val fillsScreen: Boolean = false,
    /** The still picture of the portrait, where it has a file that could be read. */
    val still: T? = null,
)

/**
 * The looks of the people on the calls, with pictures of type [T]. As with [CallNames], a
 * notification is posted at once with whatever is known, and again when more arrives, so that no
 * call waits for saved data or a decoder. [chosen] follows the portrait saved for a number, giving
 * null where there is none; [still] makes its small picture off the main thread, or gives null.
 * Main thread only.
 */
internal class CallLooks<T : Any>(
    private val chosen: (PhoneNumber) -> Flow<Portrait?>,
    private val still: suspend (Portrait) -> T?,
    private val scope: CoroutineScope,
    /** A look has changed. It must not call back into [of] before returning. */
    private val changed: () -> Unit,
) {
    private val looks = HashMap<String, CallLook<T>>()
    private val followed = HashMap<String, Job>()

    /** The look of whoever has [number] as far as it is known now. The first question starts looking. */
    fun of(number: String): CallLook<T> {
        if (number !in followed) followed[number] = scope.launch { follow(number) }
        return looks[number] ?: CallLook()
    }

    /** Forgets everyone and lets their pictures go, as when the calls are over. */
    fun clear() {
        followed.values.forEach { it.cancel() }
        followed.clear()
        looks.clear()
    }

    // A portrait that cannot be read leaves the notification as it would be without one.
    private suspend fun follow(number: String) {
        chosen(PhoneNumber(number))
            .catch { emit(null) }
            .collectLatest { portrait ->
                if (portrait == null) {
                    keep(number, CallLook())
                } else {
                    // Whether it fills the screen is known before its picture is decoded.
                    keep(number, CallLook(portrait.fullScreen))
                    keep(number, CallLook(portrait.fullScreen, picture(portrait)))
                }
            }
    }

    private fun keep(number: String, look: CallLook<T>) {
        if (look == (looks[number] ?: CallLook<T>())) return
        looks[number] = look
        changed()
    }

    // Whatever goes wrong with a file, the call goes on without its picture.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun picture(portrait: Portrait): T? = try {
        still(portrait)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
}
