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
    /**
     * Android's `Call.EXTRA_SILENT_RINGING_REQUESTED`: screening asked to ring silently. Ignored
     * unless [emergencyCallback] is false.
     */
    val silentRingingRequested: Boolean = false,
    /**
     * Android 14 and later: `Call.EXTRA_IS_SUPPRESSED_BY_DO_NOT_DISTURB`. Null when the phone does
     * not say; the ringer then asks the notification service itself.
     */
    val suppressedByDoNotDisturb: Boolean? = null,
    /** Another call is already connected, held or being placed. Android plays its waiting tone. */
    val otherCallInProgress: Boolean = false,
    /**
     * Whether this may be a call back after an emergency call. Pass false only when every check says
     * it is not: `PROPERTY_EMERGENCY_CALLBACK_MODE`, `PROPERTY_NETWORK_IDENTIFIED_EMERGENCY_CALL`,
     * `EXTRA_LAST_EMERGENCY_CALLBACK_TIME_MILLIS` and the app's own record of emergency calls. Null
     * means not known, and is treated like true: neither a ring mode of Silent nor a request to ring
     * silently then silences the call. The phone's silent switch and Do Not Disturb still apply.
     */
    val emergencyCallback: Boolean? = null,
)

/** What kept a call from being announced as chosen. */
enum class RingProblem {
    /** Neither the chosen ringtone nor the system's default one could be played. */
    SoundFailed,

    /** The dedicated ringing notification failed and the in-process alert took over. */
    RingingNotificationUnavailable,

    /** Nothing sounds or vibrates for a call that should. The screen is all the user has. */
    NoAlert,
}

/**
 * Plays the ringtone and vibration of incoming calls with each person's choices, respecting the
 * silent switch and Do Not Disturb. Someone allowed to ring through silent is played as an alarm
 * while the phone is silent or on vibrate, but never past Do Not Disturb. Make one with
 * [androidRinger]; call it on the main thread.
 *
 * In priority mode a caller Do Not Disturb lets through is played and vibrated as an alarm, no
 * louder than the ring volume, because Android may drop an app's ringtone. Where an alarm would not
 * do either, Android is asked to ring, with the default ringtone. See
 * [dev.smartdialer.feature.sound.device.RingVia].
 *
 * What the call service must do, all of it. The service builds each [RingingCall]:
 * 1. Declare `android.telecom.IN_CALL_SERVICE_RINGING` = true on the service. Until then Android
 *    rings, and this must not be called, or the phone rings twice. Give the incoming call
 *    notification channel no sound and no vibration.
 * 2. Call [ring] once for each call that enters `STATE_RINGING`, with everything known about it.
 *    A request that arrives later does not change a call that already rings.
 * 3. Call [silence] from `InCallService.onSilenceRinger()`, for flip to silence, and when the
 *    app's own screening silences a ringing call. The call goes on ringing without noise. It
 *    always silences, so never call it for a rule on a possible emergency callback.
 * 4. Call [stop] with the call's id as soon as it leaves `STATE_RINGING` (answered, declined, hung
 *    up) or is removed. If another call still rings then, call [ring] for it again.
 * 5. Call [stop] with no id in `onUnbind` and `onDestroy`.
 * 6. From Android 17, playing in the background needs the service to be in the foreground (phone
 *    call type) before [ring]; without it Android drops the sound without saying so, which the
 *    ringer cannot notice.
 *
 * Otherwise the ringer plays on the ringtone stream at the ring volume. It goes on whether or not
 * it gets audio focus. A ringtone that cannot start, does not start or fails is replaced by the system's
 * default ringtone, and when that does not play either, the phone vibrates. It posts a
 * notification only to ask Android to ring under Do Not Disturb.
 */
interface Ringer {
    /** Starts ringing for [call]. Does nothing while another call is already ringing here. */
    fun ring(call: RingingCall)

    /** Ends the noise for the call that is ringing, which stays silent until it stops. */
    fun silence()

    /** Forgets [call] and ends its noise; with null, every call. Safe to repeat. */
    fun stop(call: CallId? = null)
}
