// Android's description of a call, as screening and the in-call service are given it.

package dev.smartdialer.platform.telecom.screening

import android.os.Bundle
import android.telecom.Call
import android.telecom.Connection
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import dev.smartdialer.model.CallerVerification
import dev.smartdialer.model.PhoneNumber
import java.time.Instant

internal fun screenedCall(details: Call.Details, now: Instant): ScreenedCall {
    val extras: List<Bundle> = listOfNotNull(details.extras, details.intentExtras)
    val lastCallback = extras.firstNotNullOfOrNull { bundle ->
        bundle.getLong(Call.EXTRA_LAST_EMERGENCY_CALLBACK_TIME_MILLIS, 0L).takeIf { it > 0 }
    }
    return screenedCall(
        scheme = details.handle?.scheme,
        address = details.handle?.schemeSpecificPart,
        presentation = details.handlePresentation,
        direction = details.callDirection,
        verification = details.callerNumberVerificationStatus,
        createdAt = details.creationTimeMillis,
        emergency = details.hasProperty(Call.Details.PROPERTY_EMERGENCY_CALLBACK_MODE) ||
            details.hasProperty(Call.Details.PROPERTY_NETWORK_IDENTIFIED_EMERGENCY_CALL),
        lastEmergencyCallbackAt = lastCallback,
        now = now,
        account = details.accountHandle,
    )
}

private val withheld = setOf(
    TelecomManager.PRESENTATION_RESTRICTED,
    TelecomManager.PRESENTATION_UNKNOWN,
    TelecomManager.PRESENTATION_PAYPHONE,
    TelecomManager.PRESENTATION_UNAVAILABLE,
)

/**
 * A caller counts as hidden only when the network says so. A number that is missing for any other
 * reason is unreadable, and nothing is done to such a call.
 */
internal fun screenedCall(
    scheme: String?,
    address: String?,
    presentation: Int,
    direction: Int,
    verification: Int,
    createdAt: Long,
    emergency: Boolean,
    lastEmergencyCallbackAt: Long?,
    now: Instant,
    account: PhoneAccountHandle? = null,
): ScreenedCall {
    val hidden = presentation in withheld
    val number = address
        ?.takeIf { !hidden && scheme == PhoneAccount.SCHEME_TEL && it.isNotBlank() }
        ?.let(::PhoneNumber)
    return ScreenedCall(
        number = number,
        hidden = hidden,
        direction = when (direction) {
            Call.Details.DIRECTION_INCOMING -> ScreenedDirection.Incoming
            Call.Details.DIRECTION_OUTGOING -> ScreenedDirection.Outgoing
            else -> ScreenedDirection.Unknown
        },
        verification = when (verification) {
            Connection.VERIFICATION_STATUS_PASSED -> CallerVerification.Passed
            Connection.VERIFICATION_STATUS_FAILED -> CallerVerification.Failed
            else -> CallerVerification.NotChecked
        },
        createdAt = if (createdAt > 0) Instant.ofEpochMilli(createdAt) else now,
        emergencyCallbackMode = emergency,
        lastEmergencyCallbackAt = lastEmergencyCallbackAt?.let(Instant::ofEpochMilli),
        account = account,
    )
}
