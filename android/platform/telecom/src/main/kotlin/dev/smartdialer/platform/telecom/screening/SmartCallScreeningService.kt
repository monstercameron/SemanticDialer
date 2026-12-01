package dev.smartdialer.platform.telecom.screening

import android.telecom.Call
import android.telecom.CallScreeningService
import android.util.Log
import dev.smartdialer.platform.telecom.CallModuleOwner

private const val TAG = "SmartDialerScreen"

/**
 * Android asks this about a call before it rings, while the app is the default phone app or holds
 * the call screening role. Android never asks about hidden numbers, nor about contacts unless the
 * app may read them. Whatever goes wrong here, the call is allowed.
 */
class SmartCallScreeningService : CallScreeningService() {
    override fun onScreenCall(callDetails: Call.Details) {
        try {
            val module = (application as? CallModuleOwner)?.callModule
            if (module == null) {
                respond(callDetails, ResponseSpec())
                return
            }
            val call = screenedCall(callDetails, module.time.now())
            module.screening.start(call, ScreeningSource.Screening) { verdict ->
                respond(callDetails, responseSpec(verdict))
            }
        } catch (e: Throwable) {
            Log.w(TAG, "Screening could not start; the call is allowed: ${e.javaClass.simpleName}")
            respond(callDetails, ResponseSpec())
        }
    }

    private fun respond(details: Call.Details, spec: ResponseSpec) {
        try {
            val response = CallResponse.Builder()
                .setDisallowCall(spec.disallow)
                .setRejectCall(spec.reject)
                .setSilenceCall(spec.silence)
                .setSkipNotification(spec.skipNotification)
                .build()
            respondToCall(details, response)
        } catch (e: RuntimeException) {
            // Android lets the call through when it gets no answer.
            Log.w(TAG, "Android did not take the answer: ${e.javaClass.simpleName}")
        }
    }
}
