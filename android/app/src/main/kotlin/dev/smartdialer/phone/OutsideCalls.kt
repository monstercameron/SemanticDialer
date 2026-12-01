package dev.smartdialer.phone

import android.util.Log
import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.PersonPrefsRepository
import dev.smartdialer.domain.telecom.PlaceFailure
import dev.smartdialer.domain.telecom.PlaceResult
import dev.smartdialer.domain.telecom.TelecomGateway
import dev.smartdialer.domain.telecom.placeWithSavedSim
import dev.smartdialer.domain.telecom.savedSim
import dev.smartdialer.model.PhoneNumber
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

// Numbers are never written to the log.
private const val TAG = "SmartDialerDial"

/**
 * The calls asked for outside the app's pages: a missed call's "Call back" and the widgets. They go
 * the way the keypad's do, through the real phone's gateway with the SIM saved for who is called.
 * Use it from the main thread.
 */
internal class OutsideCalls(
    // Each is made only when needed, and an emergency number needs neither of the saved ones.
    private val telecom: () -> TelecomGateway,
    private val contacts: () -> ContactRepository,
    private val prefs: () -> PersonPrefsRepository,
    private val scope: CoroutineScope,
) {
    private val underWay = mutableSetOf<PhoneNumber>()

    /**
     * Calls [number]. [done] is told what came of it, and whether the saved SIM could not be
     * learned, which left the choice to the phone. False, with nothing done, while the same number
     * is still being called. An emergency number is passed on before this returns.
     */
    @Suppress("TooGenericExceptionCaught")
    fun call(number: PhoneNumber, done: (result: PlaceResult, simUnknown: Boolean) -> Unit): Boolean {
        if (!underWay.add(number)) return false
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            var simUnknown = false
            val result = try {
                telecom().placeWithSavedSim(
                    number,
                    saved = { savedSim(number, null, contacts(), prefs()) },
                    unknown = { simUnknown = true },
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failed: Exception) {
                Log.w(TAG, "A call could not be placed: ${failed.javaClass.simpleName}")
                PlaceResult.Failed(PlaceFailure.Refused)
            } finally {
                underWay.remove(number)
            }
            done(result, simUnknown)
        }
        return true
    }
}
