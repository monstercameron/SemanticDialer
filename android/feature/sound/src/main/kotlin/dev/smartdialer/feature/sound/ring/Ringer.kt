package dev.smartdialer.feature.sound.ring

import dev.smartdialer.model.CallId
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber

/** What the ringer needs to know about a call that has started to ring. */
data class RingingCall(
    val id: CallId,
    /** The other party's number, or null when it is hidden. */
    val number: PhoneNumber? = null,
    /** The person, when already known; otherwise the ringer looks the number up. */
    val person: PersonId? = null,
    /** Android's `Call.Details.EXTRA_SILENT_RINGING_REQUESTED`: screening asked for silence. */
    val silentRingingRequested: Boolean = false,
    /**
     * Android 14 and later: `Call.EXTRA_IS_SUPPRESSED_BY_DO_NOT_DISTURB`. Null when the phone does
     * not say; the ringer then asks the notification service itself.
     */
    val suppressedByDoNotDisturb: Boolean? = null,
    /** Another call is already connected, held or being placed. Android plays its waiting tone. */
    val otherCallInProgress: Boolean = false,
)

/**
 * Plays the ringtone and vibration of incoming calls with each person's choices, respecting the
 * silent switch and Do Not Disturb. Make one with [androidRinger]; call it on the main thread.
 *
 * What the call service must do, all of it:
 * 1. Declare `android.telecom.IN_CALL_SERVICE_RINGING` = true on the service. Until then Android
 *    rings, and this must not be called, or the phone rings twice. Give the incoming call
 *    notification channel no sound and no vibration.
 * 2. Call [ring] once for each call that enters `STATE_RINGING`.
 * 3. Call [silence] from `InCallService.onSilenceRinger()`, and for flip to silence. The call goes
 *    on ringing without noise.
 * 4. Call [stop] with the call's id as soon as it leaves `STATE_RINGING` (answered, declined, hung
 *    up) or is removed. If another call still rings then, call [ring] for it again.
 * 5. Call [stop] with no id in `onUnbind` and `onDestroy`.
 * 6. From Android 17, playing in the background needs the service to be in the foreground (phone
 *    call type) before [ring]; without it the sound is silently dropped.
 */
interface Ringer {
    /** Starts ringing for [call]. Does nothing while another call is already ringing here. */
    fun ring(call: RingingCall)

    /** Ends the noise for the call that is ringing, which stays silent until it stops. */
    fun silence()

    /** Forgets [call] and ends its noise; with null, every call. Safe to repeat. */
    fun stop(call: CallId? = null)
}
