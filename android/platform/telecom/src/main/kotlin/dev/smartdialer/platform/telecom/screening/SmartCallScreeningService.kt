package dev.smartdialer.platform.telecom.screening

import android.telecom.Call
import android.telecom.CallScreeningService
import android.util.Log
import dev.smartdialer.platform.telecom.CallModule
import dev.smartdialer.platform.telecom.CallModuleOwner
import java.time.Instant

private const val TAG = "SmartDialerScreen"

/**
 * Android asks this about a call before it rings, while the app is the default phone app or holds
 * the call screening role. Android never asks about hidden numbers, nor about contacts unless the
 * app may read them. Whatever goes wrong here, the call is allowed.
 */
class SmartCallScreeningService : CallScreeningService() {
    override fun onScreenCall(callDetails: Call.Details) = answerScreening(
        module = { (application as? CallModuleOwner)?.callModule },
        read = { now -> screenedCall(callDetails, now) },
        respond = { response -> respond(callDetails, response) },
    )

    private fun respond(details: Call.Details, response: CallScreeningService.CallResponse) {
        try {
            respondToCall(details, response)
        } catch (e: RuntimeException) {
            // Android lets the call through when it gets no answer.
            Log.w(TAG, "Android did not take the answer: ${e.javaClass.simpleName}")
        }
    }
}

/**
 * What the service does with one call, apart from Android's own objects, which tests cannot make:
 * [read] describes the call, the [module]'s rules decide, and [respond] is given Android's answer,
 * on any thread. Without a module, or when anything fails, the answer lets the call ring.
 */
internal fun answerScreening(
    module: () -> CallModule?,
    read: (Instant) -> ScreenedCall,
    respond: (CallScreeningService.CallResponse) -> Unit,
) {
    try {
        val found = module()
        if (found == null) {
            respond(callResponse(ResponseSpec()))
            return
        }
        val call = read(found.time.now())
        found.screening.start(call, ScreeningSource.Screening) { verdict ->
            respond(callResponse(responseSpec(verdict)))
        }
    } catch (e: Throwable) {
        Log.w(TAG, "Screening could not start; the call is allowed: ${e.javaClass.simpleName}")
        respond(callResponse(ResponseSpec()))
    }
}

private fun callResponse(spec: ResponseSpec): CallScreeningService.CallResponse =
    CallScreeningService.CallResponse.Builder()
        .setDisallowCall(spec.disallow)
        .setRejectCall(spec.reject)
        .setSilenceCall(spec.silence)
        .setSkipNotification(spec.skipNotification)
        .build()
