# Telecom plan: from basic call screen to complete dialer

2026-12-01. Research only. Nothing here has been built or run. Covers minSdk 33, targetSdk 37,
default phone app, no INTERNET permission.

## How far to trust each line

| Tag | Meaning |
|---|---|
| **[doc]** | Read on developer.android.com or source.android.com |
| **[AOSP]** | Read in Android source. Telecom, Telephony and provider files came from the LineageOS `lineage-22.2` mirror (Android 15 era); `roles.xml` and one `InCallController` read from AOSP `main` |
| **[infer]** | My conclusion from the above, or general Android knowledge I did not re-read. Test it |
| **[open]** | Could not confirm |

Pages were read through a fetch tool that summarizes, and several long pages were only partly
read. Re-open the cited page before relying on exact wording. Android 16 and 17 may differ from
the Android 15 era source. No GPL project was read and no code was copied. Numbers in brackets
like [S1] point to the source list at the end.

## 1. Biggest risks

| # | Risk | Why it matters | Section |
|---|---|---|---|
| 1 | Playing our own ringtone may be silenced on Android 17 | Apps targeting 37 need a visible activity or a suitable foreground service for background audio; failure is silent. No InCallService exemption found | 4.15 |
| 2 | No incoming or ongoing notification today | The activity is launched over whatever is on screen, and there is no way back to a call | 4.1, 4.2 |
| 3 | Hidden-number callers never reach a CallScreeningService | "Block hidden numbers" (F061) cannot be built the obvious way | 4.13 |
| 4 | Before first unlock our app is probably not used at all | No blocking, portraits or custom ringing until unlocked. Making it Direct Boot aware as written would crash it | 4.12 |
| 5 | Ringing through silent mode conflicts with the platform | Silent mode mutes the ring stream; the per-person opt-in may not be possible cleanly | 4.15 |
| 6 | Visual voicemail cannot be fetched without network | We can only display what a system or carrier client downloads | 4.17 |
| 7 | Android Auto probably will not show our app | Car answer and decline may still work through the system; only a real car proves it | 4.18 |
| 8 | Unhandled call states | A "choose a SIM" call cannot proceed; conference members would show as separate calls | 3, 4.6, 4.8 |

## 2. Permissions and manifest

The dialer role grants these runtime permissions **[AOSP]** [S3]. The app must still declare
each one it wants **[infer]**. Declare only what a shipped feature uses.

| Declare | Granted by role | Used for |
|---|---|---|
| `READ_PHONE_STATE`, `CALL_PHONE` | Yes | Accounts, SIM choice, placing calls, voicemail number |
| `READ_CALL_LOG`, `WRITE_CALL_LOG` | Yes | Recents, missed calls |
| `ANSWER_PHONE_CALLS` | Yes | Not needed; an InCallService answers through `Call` |
| `ADD_VOICEMAIL`, `READ_VOICEMAIL`, `WRITE_VOICEMAIL` (`com.android.voicemail.permission.*`) | Yes | Voicemail list |
| `READ_CONTACTS`, `WRITE_CONTACTS` | Yes | Names, photos, favorites, ringtones |
| `POST_NOTIFICATIONS` | Yes | All notifications |
| `RECORD_AUDIO`, `CAMERA`, SMS group | Yes | Do not declare until a feature needs them |
| `BLUETOOTH_CONNECT` | **No**, ask at runtime | Bluetooth device names on API 33 |
| `READ_PHONE_NUMBERS` | **No** | AOSP exempts the default dialer in `getPhoneAccount` [S24], although the reference page lists it [S12]. Avoid unless a phone throws |
| `USE_FULL_SCREEN_INTENT`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_PHONE_CALL`, `VIBRATE`, `WAKE_LOCK` | Install-time | Incoming screen, call service, ringing, proximity |

The role also lists the `SYSTEM_ALERT_WINDOW` app-op **[AOSP]**. We do not need it.

Role requirements **[AOSP][doc]** [S3][S4]: `ACTION_DIAL` activities (with and without `tel:`) and
an exported InCallService with `BIND_INCALL_SERVICE` and `IN_CALL_SERVICE_UI`. The service must
**not** declare `IN_CALL_SERVICE_CAR_MODE_UI`. The default phone app "must not have any calling
capability" [S4], so any fake ConnectionService used for testing belongs in a separate debug app.
If the app stops meeting the requirements (for example by disabling the service), the role is
removed.

Telecom falls back to the preloaded dialer if our service returns a null binding [S4], and the
AOSP wrapper also switches to it if our connection dies [S5]. Treat that as a safety net, not a
design.

## 3. Gaps in the current code

From reading `phone/` and the manifest. Not run.

- `onCallAdded` always calls `startActivity`. It works because Telecom binds with
  `BIND_ALLOW_BACKGROUND_ACTIVITY_STARTS` **[AOSP]** [S5], but a ringing call should go through a
  notification (4.1).
- `STATE_SELECT_PHONE_ACCOUNT` only shows a message; the call cannot continue.
- `LiveCalls` ignores parent and child calls, so conferences will be wrong, and the "other
  calls" count will include members.
- Audio uses only the pre-34 calls (4.7). No proximity screen-off.
- No permissions declared, so no contact names.
- `CallActivity` and `MainActivity` open `AppStorage`, which reads credential-encrypted
  preferences and a database (4.12). Dial requests wait for storage to be ready; the keypad
  should not depend on that once it can place calls.
- The INTERNET check in `app/build.gradle.kts` hangs on `assemble*` tasks only. Check that
  `installDebug` and `bundle*` cannot skip it **[infer]**.

## 4. Features

### 4.1 Incoming call notification and full-screen intent

**API** **[doc]** [S1][S4]. In `onCallAdded` for a ringing call, post
`Notification.CallStyle.forIncomingCall(person, declineIntent, answerIntent)` (API 31) with
`setFullScreenIntent(activity, true)` and `setOngoing(true)` on a high-importance channel. Android
shows a heads-up banner while the phone is in use and the full-screen activity otherwise. Keep
`setShowWhenLocked` and `setTurnScreenOn` on the activity.

**Permissions.** `POST_NOTIFICATIONS` (role). `USE_FULL_SCREEN_INTENT`: restricted from Android 14
to calling and alarm apps; check `canUseFullScreenIntent()` and send the user to
`ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT` if false [S7]. The role does not list it; sideloaded
apps start with it **[infer from S7]**.

**Traps**
- The official sample puts a ringtone on the channel because it assumes our app does the ringing.
  If the system rings (4.15), the channel needs no sound and no vibration, or the phone rings
  twice. Channel sound and importance cannot be changed by the app after creation **[infer]**.
- A CallStyle notification is rejected unless it comes from a foreground service or
  user-initiated job, or has a full-screen intent **[infer from mirrored source, S33]**.
- Answer must be a `PendingIntent.getActivity`. A receiver or service that then starts the
  activity is blocked since Android 12 [S31]. Decline may go to a receiver or service.
- Targeting 35+ changes which side may grant background launches for a `PendingIntent` [S30].
  Taps sent by the system are allowed.
- With full-screen permission denied, or the phone in use, the user sees only the banner [S7].
  Both buttons must work from it.
- Do not interrupt when `Call.EXTRA_IS_SUPPRESSED_BY_DO_NOT_DISTURB` is true (API 34, needs
  `READ_CONTACTS`) [S10]. On API 33 use `NotificationManager.matchesCallFilter` off the main
  thread; it can take seconds [S8].

**Failure cases.** Notifications or the channel turned off (check, then fall back to
`startActivity`); caller hangs up before the notification posts; second ringing call; process
death leaving a stale notification; caller hidden (`Person` still needs a non-empty name).

**Decline with a text (F016):** `Call.reject(true, text)` [S10]. Telephony sends it **[infer]**.

**Test.** Emulator: `tools\fake-call.ps1` while locked, unlocked, screen off, in another app,
under Do Not Disturb, with full-screen denied
(`adb shell appops set dev.smartdialer USE_FULL_SCREEN_INTENT deny` **[open]**). Phone: OEM
lock screen, battery restrictions, Fold cover screen, pocket use, ringing latency after hours
idle.

### 4.2 Ongoing call notification

**API.** `CallStyle.forOngoingCall(person, hangUpIntent)`, up to two extra actions (mute,
speaker) [S6]. `setOngoing(true)` makes it non-dismissible from Android 14 [S9]; post it after the
call exists in Telecom [S12]. Use the chronometer from `connectTimeMillis`.

**Permissions.** `POST_NOTIFICATIONS`. For a foreground service: `FOREGROUND_SERVICE`,
`FOREGROUND_SERVICE_PHONE_CALL` and type `phoneCall`; being the default dialer satisfies the
type's condition [S28].

**Plan.** Make the call service foreground while any call is live. This satisfies the CallStyle
rule and may also unlock audio (4.15). Whether `startForeground` from a bound-only InCallService
works, and gets while-in-use capability, is **[open]**. If not, try a separate short-lived
service started from `onCallAdded`, or attach a full-screen intent on a low-importance channel.

**Traps and failures.** Exception on posting if neither condition holds; `phoneCall` services
cannot start from `BOOT_COMPLETED` [S28]; update on hold, swap and conference; remove in both
`onCallRemoved` and `onUnbind`, including when an emergency call takes the UI away (4.11).

**Test.** Emulator: leave the call screen, return from the chip or shade, hang up from the
notification, force-stop mid-call. Phone: status bar chip and lock screen on each OEM.

### 4.3 Missed call notification

**API** **[doc][AOSP]** [S12][S19]. Export a receiver for
`TelecomManager.ACTION_SHOW_MISSED_CALLS_NOTIFICATION`. Telecom sends it to the default dialer
only if such a receiver exists; otherwise Telecom posts its own. Extras give count, number and
(for one call) a call-back intent. Count 0 means cancel. When the user has seen the calls, call
`TelecomManager.cancelMissedCallsNotification()` and mark rows read.

**Permissions.** The broadcast requires the receiver to hold `READ_PHONE_STATE`.
`cancelMissedCallsNotification` requires being the default dialer.

**Traps and failures.** The count arrives again after boot, so post idempotently. Telecom gives a
temporary power exemption, so do the work promptly. While locked after reboot our receiver is
probably not matched and Telecom posts its own **[infer]**. Calls ignored under Do Not Disturb or
blocked need separate rules (blocked calls are `BLOCKED_TYPE`, not missed).

**Test.** Emulator: `netsim gsm call` then `cancel`; reboot with unread missed calls. Phone: both
SIMs, call missed while powered off (carrier SMS, not a call log entry **[infer]**).

### 4.4 Call log

**API** [S14]. `CallLog.Calls.CONTENT_URI`. Useful columns: `NUMBER`, `NUMBER_PRESENTATION`,
`TYPE`, `DATE`, `DURATION`, `NEW`, `IS_READ`, `PHONE_ACCOUNT_ID`,
`PHONE_ACCOUNT_COMPONENT_NAME`, `BLOCK_REASON`, `MISSED_REASON`, `CACHED_*`. Types include
incoming, outgoing, missed, rejected, blocked, voicemail, answered externally.

**Who writes it.** Telecom does **[AOSP]** [S20]; we do not insert rows. It logs conference
members when they leave, skips external calls on phones, and logs emergency numbers only if the
carrier allows. We update `NEW`/`IS_READ` and delete.

**Permissions.** `READ_CALL_LOG`, `WRITE_CALL_LOG`; `CONTENT_URI_WITH_VOICEMAIL` also needs
the voicemail permissions.

**Traps**
- Strict SQL: page with `LIMIT_PARAM_KEY` and `OFFSET_PARAM_KEY`, never `LIMIT` in sort order.
- API 37 adds `CONTENT_URI_WITH_VOIP_CALLS`; the plain URI presumably omits those rows
  **[infer]**.
- No caller verification column. Save it ourselves (4.14).
- Before first unlock rows go to a device-encrypted shadow log and are copied after unlock
  **[AOSP]** [S21]. Do not assume row IDs are stable keys for our notes; keep number, time and
  account too.
- `CACHED_NAME` can be stale; look contacts up again.
- I recall AOSP trimming the log to about 500 entries but could not confirm it **[open]**. If
  history must be long-lived (F019), copy it into our own storage.

**Failures.** Permission revoked when the role moves away; empty or hidden number; duplicate
rows around our own writes; large first load on the main thread.

**Test.** Emulator: generate calls, watch with a `ContentObserver`, delete, deny permission.
Phone: existing history, dual SIM labels, Wi-Fi calls.

### 4.5 Contacts and contact photos

**API** [S15]. Caller lookup: `ContactsContract.PhoneLookup.CONTENT_FILTER_URI` with
`Uri.encode(number)`; `ENTERPRISE_CONTENT_FILTER_URI` also searches a work profile (open its
photo URIs through the resolver). It returns name, lookup key, `PHOTO_URI`,
`PHOTO_THUMBNAIL_URI`, `STARRED`, `CUSTOM_RINGTONE`, `SEND_TO_VOICEMAIL`. In a call:
`Details.getContactDisplayName()` (API 30) and `getContactPhotoUri()` (API 34, so look up
ourselves on 33). Photos: open the URI, or `Contacts.openContactPhotoInputStream(..., true)`
for full size **[infer]**. New and edit: hand off with `ACTION_INSERT` / `ACTION_EDIT`
**[infer]**.

**Permissions.** `READ_CONTACTS`; `WRITE_CONTACTS` for favorites and ringtone.

**Traps.** Key our portraits and per-person settings by lookup key plus normalized numbers, since
IDs change with merging and sync. Targeting 37 removes account name and type columns from the
`Data` view (read them from `RawContacts`) and tightens SQL checks without `READ_CONTACTS` [S25].
Downsample photos, especially for notifications. `SEND_TO_VOICEMAIL` is applied by the system's
own filter **[AOSP]** [S18].

**Failures.** Two contacts share a number; no photo; hidden number; contacts unavailable before
first unlock; permission revoked.

**Test.** Emulator: seeded contacts, large and missing photos, merges, thousands of rows. Phone:
synced accounts, work profile if any, local number formats.

### 4.6 Placing calls and SIM choice

**API** [S12]. `TelecomManager.placeCall(Uri.fromParts("tel", number, null), extras)`. Extras:
`EXTRA_PHONE_ACCOUNT_HANDLE`, speakerphone. Accounts: `getCallCapablePhoneAccounts()`,
`getDefaultOutgoingPhoneAccount("tel")`, `getUserSelectedOutgoingPhoneAccount()`,
`getPhoneAccount()` for label and color. Without a chosen account and with more than one, the
call enters `STATE_SELECT_PHONE_ACCOUNT` **[AOSP]** [S18]; show a picker from
`Call.EXTRA_SUGGESTED_PHONE_ACCOUNTS` (API 29) and call
`call.phoneAccountSelected(handle, setDefault)`, or disconnect on cancel [S10]. Which `Details`
bundle holds the list: check both `getIntentExtras()` and `getExtras()` **[open]**.

**Permissions.** `CALL_PHONE`; `READ_PHONE_STATE` for accounts.

**Traps**
- Always `placeCall`, including for emergency numbers; do not use `ACTION_CALL` [S4].
- Build the URI with `fromParts`, so `#` is not read as a fragment.
- Call-forwarding codes only place directly from the default or system dialer [S12].
- Other `*#` codes go to Telephony. `handleMmi` is system-dialer only [S12]; some secret codes
  will not work from our keypad **[infer]**.
- Per-contact SIM: keep it in our storage. Handles can disappear when a SIM or eSIM changes, so
  validate against the current list before use.
- `SecurityException` without `CALL_PHONE`: fall back to `ACTION_DIAL`.

**Failures.** Airplane mode, no service, SIM removed, call limit reached, ongoing emergency call.
Show the `DisconnectCause` text instead of closing silently.

**Test.** Emulator: normal dialing; a second account can be faked with the debug
ConnectionService app and `adb shell telecom register-phone-account` /
`set-phone-account-enabled` [S22]. Phone: two real SIMs or eSIM, Wi-Fi calling, roaming, USSD.

### 4.7 Audio routes and Bluetooth

**API** [S1][S11]. We need both paths because minSdk is 33.

| | API 33 | API 34+ |
|---|---|---|
| Current and available | `onCallAudioStateChanged`, `CallAudioState` | `onCallEndpointChanged`, `onAvailableCallEndpointsChanged`, `getCurrentCallEndpoint` |
| Switch | `setAudioRoute`, `requestBluetoothAudio(device)` | `requestCallEndpointChange(endpoint, executor, receiver)` |
| Mute | in `CallAudioState`; `setMuted` | `onMuteStateChanged`; `setMuted` |

Endpoint types: earpiece, speaker, wired headset, Bluetooth, streaming, unknown.

**Permissions.** None stated for the endpoint API. `BLUETOOTH_CONNECT` (runtime, not from the
role) to read device names on the old path [S34].

**Traps.** Switching is asynchronous and can fail; draw state from callbacks only. Never route
call audio with `AudioManager`. With two headsets, list each endpoint. Turning speaker off should
restore wired or Bluetooth, not force the earpiece. `CallEndpoint.BASELINE_ENDPOINT` needs 37.2,
newer than our compile SDK (37.1) [S11]. Acquire `PROXIMITY_SCREEN_OFF_WAKE_LOCK` only while
audio is on the earpiece, and always release it **[infer]**.

**Failures.** Headset drops mid-call; car connects during ringing; callbacks arrive before the UI
exists; request rejected because another is pending.

**Test.** Emulator: mute and speaker only, and it has no call audio [S29]. Phone (required):
classic headset, LE Audio buds, two devices at once, car, wired or USB headset, watch, on 33 and
34+ if a 33 device exists.

### 4.8 Call waiting, swap, conference

**API** [S10]. `hold`, `unhold`, `answer`, `reject`, `conference(other)` using
`getConferenceableCalls()`, `mergeConference`, `swapConference`, `splitFromConference`,
`disconnect`. Gate each button on `Details.can(...)`: `HOLD`, `SUPPORT_HOLD`,
`MERGE_CONFERENCE`, `SWAP_CONFERENCE`, `MANAGE_CONFERENCE`, `SEPARATE_FROM_CONFERENCE`,
`DISCONNECT_FROM_CONFERENCE`. A conference is its own `Call` with `PROPERTY_CONFERENCE` and
children; show top-level calls (`parent == null`). Register for parent, children, conferenceable
and details changes. Permissions: none beyond being the dialer.

**Behaviour** **[AOSP]** [S18]. On answering a waiting call, Telecom holds the active one if it
can; if it cannot and the calls come from different sources, it disconnects it. An emergency call
is never dropped. "End and answer" is ours: disconnect, then answer.

**Traps.** `PROPERTY_GENERIC_CONFERENCE` means member states are unknown. Capabilities vary by
carrier and change mid-call. Swapping two ordinary calls is `unhold` on the held one; do not use
`swapConference` for it **[infer]**. Dual SIM may not ring a second call at all **[open]**.

**Failures.** Merge silently fails; caller leaves during merge; third call; hold refused.

**Test.** Emulator: hold is already recorded as unreliable. Use the debug ConnectionService app
for repeatable multi-call states. Console commands `gsm accept` and `gsm hold` are documented
[S29], but project notes say `adb emu gsm` no longer works, and only `netsim gsm call` and
`cancel` are proven here. Phone (required): two real callers, each carrier, VoLTE and Wi-Fi.

### 4.9 DTMF

**API** [S10]. `call.playDtmfTone(digit)` on press and `stopDtmfTone()` on release, for
`0-9 * #`. Every play needs a stop before the next. The call plays the tone locally and sends it.
For `,` and `;` strings, handle `onPostDialWait`, ask the user, then `postDialContinue(bool)`.
Before a call, keypad feedback is ours (`ToneGenerator`, respecting
`Settings.System.DTMF_TONE_WHEN_DIALING`) **[infer]**. Permissions: none.

**Traps and failures.** Stop on gesture cancel, focus loss and call end; very short taps may be
missed by menus; do not add a second local tone in a call; queue pasted strings with gaps.

**Test.** Emulator: only that calls are made in order. Phone (required): a bank or carrier menu,
a conference PIN with pauses, Bluetooth audio.

### 4.10 Speed dial and voicemail number

**API.** I found no platform speed-dial API **[open]**; store assignments ourselves.
Voicemail: `getVoiceMailNumber(account)` and `isVoiceMailNumber` (`READ_PHONE_STATE`) [S12];
call it with a `voicemail:` URI (`PhoneAccount.SCHEME_VOICEMAIL`) **[infer]**; if unset, open
`TelephonyManager.ACTION_CONFIGURE_VOICEMAIL` with the account extra [S26]. Handle the
`ACTION_SHOW_VOICEMAIL_NOTIFICATION` broadcast (API 26) to post the waiting-voicemail
notification, using its count and call or settings intents [S26].

**Traps and failures.** Number differs per SIM and may be null; long-press 1 is a convention;
who notifies if we do not handle the broadcast is **[open]**; a speed-dial number that left the
contact must still be shown before dialing.

**Test.** Emulator: assignments, unset voicemail screen. Phone: real voicemail per SIM and the
waiting indicator.

### 4.11 Emergency calls

**Platform rules** [S4][S12]. The preloaded dialer is always used for emergency calls, even when
we hold the role. Using `placeCall` as default dialer lets the platform verify the request; a
non-default app using `ACTION_CALL` is bounced to a confirmation. The chosen SIM may be
overridden. In AOSP, when Telecom sees an emergency call it disconnects our InCallService and
connects the system one **[AOSP]** [S5].

**Our obligations**
- Never delay or filter an emergency dial: no confirmation, setup wizard, storage wait or SIM
  picker of ours in front of it. Use `TelephonyManager.isEmergencyNumber` (API 29).
- Survive losing the call UI mid-call: clear notifications, wake locks and ringing in `onUnbind`.
- Never block or silence callbacks. The platform skips filtering for callback-mode and
  network-identified emergency calls **[AOSP]** [S18], and its blocklist pauses after an emergency
  call for a carrier-set time [S27]. Our own InCallService-side rules need the same pause: show
  `PROPERTY_EMERGENCY_CALLBACK_MODE`, check
  `Call.EXTRA_LAST_EMERGENCY_CALLBACK_TIME_MILLIS`, and record our own emergency dials.
- The lock-screen emergency dialer and emergency location belong to the system **[infer]**.
- I found no official checklist beyond these **[open]**.
- Each call has one decision (`EmergencyDecisions`): possible, ruled out, or undecided for a
  moment. Not being able to read the history or the saved record makes **that call** possible and
  writes nothing down; a later call is checked afresh. A record of an emergency call or of an
  Android mark counts for `EMERGENCY_PAUSE` (two hours, either side of the clock) and then ends.
- The calls layer (`StickyEmergency`) keeps a call possible once it has been so. A call that
  has not been asked about yet reads as possible, but that is never kept: a read before the first
  decision once made every call a possible callback for good (seen on the virtual phone: no
  recording, no captions, `Silent` ignored). A call Android marks after it began to ring rings
  again as a possible callback, also if a rule or its `Silent` setting had quieted it; only the
  user's own silencing stays.

**Test.** Never call a real emergency number. Emulator only:
`adb shell cmd phone emergency-number-test-mode -a 5550199` adds a fake emergency number
**[AOSP]** [S23] (`-c` clears; whether it needs root is **[open]**). Confirm the system dialer
takes over and ours recovers. Do not use this mode on a real phone.

### 4.12 Direct Boot (before first unlock)

**Rules** [S17]. Only `directBootAware` components run, and only device-encrypted storage is
readable. Contacts, our preferences and our database are unavailable.

**What happens to us.** The AOSP InCallService query passes no Direct Boot flags **[AOSP]** [S5],
so default matching should hide our unaware service while locked and the system dialer handles
calls **[infer]**. Likewise no screening by us (calls pass), Telecom's own missed-call
notification, and the shadow call log (4.4).

**Recommendation.** Stay unaware at first. The system dialer is a tested fallback. "Reliable
locked" in B1 should mean locked after first unlock; record before-first-unlock as a known limit.

**If made aware later.** Move only the minimum to
`createDeviceProtectedStorageContext()` (theme; perhaps hashed block rules, which is weaker
protection). Every path from the service and activity must check `UserManager.isUserUnlocked()`:
today `AppStorage.get` would throw on preferences. Watch `ACTION_USER_UNLOCKED`. Whether our
Keystore key works before unlock is **[open]**.

**Permissions.** None extra.

**Test.** Emulator and phone: set a PIN, reboot, do not unlock, ring the phone; check which UI
appears, then unlock and check the log. `sm set-emulate-fbe` works only up to Android 13 [S17].
Repeat on each OEM.

### 4.13 Blocking with CallScreeningService

**API** [S13]. A service with `BIND_SCREENING_SERVICE` and action
`android.telecom.CallScreeningService`; answer `onScreenCall` with `respondToCall` **within 5
seconds** (AOSP default 5000 ms [S35]). Options: `setDisallowCall`, `setRejectCall`,
`setSilenceCall` (API 29), `setSkipNotification`, `setSkipCallLog` (honored for carrier or
system apps only). `setRejectedAsMissed` needs 37.2. Blocked calls are logged as `BLOCKED_TYPE`
with a reason. Outgoing calls also arrive; responses to them are ignored.

**Role.** AOSP binds the default dialer's service, **unless a different app holds the
call-screening role**, in which case only that one is used (plus the carrier's) [S18]. Request
`ROLE_CALL_SCREENING` too, or show which app holds it.

**Limits**
- Only `tel:` calls. **Calls with restricted, unknown, unavailable or payphone presentation are
  not passed in** [S13].
- Contacts are passed only with `READ_CONTACTS` [S13].
- `Details` has only direction, verification status, times and number: no account, so no
  per-SIM rules.

**Hidden callers (F061).** Options: (a) send the user to the system blocked-numbers screen
(`createManageBlockedNumbersIntent`) if it offers "unknown" **[open]**; (b) reject from
InCallService when a hidden call is ringing, which may let it ring briefly; (c) our own ringing.
Test (b) first.

**System blocklist.** The default dialer may read and write `BlockedNumberContract`; the platform
drops those calls and never blocks emergency numbers [S27]. Check `canCurrentUserBlockNumbers`.
Prefer it for exact numbers; use screening for prefixes, schedules and repeat callers.

**Permissions.** The service permission above; `READ_CONTACTS` for contact calls.

**Failures.** Cold start plus storage load exceeds the limit (the call then proceeds): load rules
from a small in-memory snapshot and answer "allow" on any error. Locked after reboot. Emergency
callbacks. Number format mismatches (compare E.164).

**Test.** Emulator: allowed, rejected, silenced, slow reply, contact caller, screening role held
by a test app, screen off, process killed. Phone: real hidden-number call, spam call, both SIMs.

### 4.14 STIR/SHAKEN status

**Platform** [S16]. API 30: `Details.getCallerNumberVerificationStatus()` returns
`VERIFICATION_STATUS_PASSED`, `FAILED` or `NOT_VERIFIED` (constants on `Connection`). Available in
screening and in-call. Docs tie access to the caller ID and spam role, so hold it. No extra
permission beyond that.

**Traps.** `NOT_VERIFIED` means nothing is known; do not warn on it. `PASSED` verifies the number,
not the caller's honesty. Not stored in the call log (no column [S14], not written by Telecom
[S20]); save it at call time. Show with `CallStyle.setVerificationText` and our screens.

**Status here.** Whether Google Fi or other carriers deliver a verdict to these phones is
**[open]**. Expect `NOT_VERIFIED` often, especially abroad **[infer]**.

**Test.** Emulator: none real; a test ConnectionService can set
`setCallerNumberVerificationStatus`, but whether Telecom passes it through for a test account is
**[open]**. Phone (required): log values for a week of calls.

### 4.15 Per-contact ringtone and vibration

**Who rings is one manifest choice.** `IN_CALL_SERVICE_RINGING` applies to all calls [S12]. When
declared, AOSP skips both ringtone and vibration [S36].

| Option | Gets | Costs |
|---|---|---|
| A. System rings (today) | Contact `CUSTOM_RINGTONE`, silent mode, Do Not Disturb handled; no audio-hardening risk | No own melodies per person |
| B. We ring everything | Full control (F120-F122) | All the rules below; a bug means silent calls |
| C. System rings, except chosen people: screening returns `setSilenceCall(true)` and we ring them | Limits the risk to opted-in people. AOSP skips system ringing for silenced calls [S36] | Unproven; if our ringing fails the call is silent; hidden callers never screened |

**Recommendation:** A through B6 (write `CUSTOM_RINGTONE`), then decide B or C for melodies after
real-phone tests.

**Option A details.** Needs `WRITE_CONTACTS`. The sound URI must be readable by the system, so an
app-private file or ungranted FileProvider URI probably fails; add it to MediaStore ringtones
**[infer]**. Unavailable files should fall back to the default.

**Options B and C must handle**
- Ringer mode (`AudioManager.getRingerMode`), Do Not Disturb (4.1), volume zero.
- `EXTRA_SILENT_RINGING_REQUESTED`: with option B, do not ring [S10]. In C our own screening sets
  this flag, so the ringing code needs its own record of why: "we will ring this one" is different
  from "silenced by a rule".
- `onSilenceRinger()` (volume or power key), answer, reject, remote hang-up, audio focus, call
  waiting, headset routing.
- Vibration: `VibratorManager`, `VibrationAttributes.createForUsage(USAGE_RINGTONE)` (API 33)
  [S37], `hasAmplitudeControl()` fallback to on/off, cancel on every exit. `VIBRATE` permission.
- **Android 17 audio hardening** [S32]. Every app on 17 needs a visible activity or a foreground
  service; targeting 37, a background service must also have while-in-use capability. Playback and
  volume calls fail silently; focus returns failed. Whether our InCallService qualifies is
  **[open]** (services started with background-launch capability are described as eligible, and
  our binding has it, so a foreground service from `onCallAdded` may work **[infer]**). Letting a
  notification channel play the sound avoids app playback but gives only per-channel sounds.

**Do Not Disturb, as built (option B).** Unlike the rest of this file this is in the code. The
routes were measured on the virtual phone (Android 17), **not on a real phone**; nothing was heard
by ear, so "heard" below means a started, unmuted player at the stated gain.

Seen on Android 17: in priority mode the sound and vibration of ringtone usage were ignored from
every package but four system ones, also for callers Android let through. The player still said it
was playing, so no fallback ran. AOSP `ZenModeHelper.applyRestrictions` (a `master` mirror) mutes
call usages in priority mode unless calls from anyone **and** repeat callers are allowed, mutes
alarm usages there only when alarms are not allowed, and exempts the packages only in priority mode
**[AOSP]** [S44]. `getConsolidatedNotificationPolicy` needs no policy access **[AOSP]** [S44].

Whether a caller is let through is asked first
(`EXTRA_IS_SUPPRESSED_BY_DO_NOT_DISTURB`, else `matchesCallFilter`); a blocked caller gets
nothing. For an allowed caller (`ringVia`):

| Interruption filter and policy | Sound and vibration |
|---|---|
| Off (`ALL`) or unknown | Ringtone usage, as ever |
| Priority, alarms allowed (or policy unreadable) | Alarm usage for both; the sound held to the ring volume |
| Priority, no alarms, calls from anyone and repeat callers | Ringtone usage, which is then not muted |
| Priority, no alarms, otherwise | Android is asked to ring (`SystemRing`), at the ring volume; Android's cooldown may lower or drop repeated rings |
| Alarms only, total silence | Nothing |

"No alarms" includes an alarm volume of nothing, and a ringer switch that cannot be read while
the ring volume is nothing (an alarm could then shake a silent phone).

| Ringer switch | Person's mode Both | Ring only | Vibrate only | Silent |
|---|---|---|---|---|
| Ring | Sound, vibration | Sound | Vibration | Nothing |
| Vibrate | Vibration | Vibration | Vibration | Nothing |
| Silent | Nothing | Nothing | Nothing | Nothing |

As without Do Not Disturb: a ring volume of nothing leaves only vibration; a possible emergency
callback treats a mode of Silent as Both. "Ring through silent" sets aside the switch and ring
volume only where an alarm gets through, and then plays at the full alarm volume.

- **Held to the ring volume:** the player is turned down by the gain difference of the two volume
  steps on the speaker (`getStreamVolumeDb`; without it, an assumed 60 dB span). A quieter alarm
  volume stays quieter. No volume setting is changed. A change of volume during the ring is not
  followed.
- **Alarm vibration** obeys the phone's alarm vibration setting, not its ring vibration setting
  **[infer]**.
- **`SystemRing`** posts a notification and Android plays it. It was measured on Android 17
  (virtual phone, priority mode, alarms off, 2026-12-01). Three faults of the first version came from
  one cause, and a fourth is Android's and stays:
  - **Usage.** Android's notification channel extractor (Android 16 and later) rewrites the
    ringtone usage of a channel to a plain notification's unless the notification has
    `Notification.CallStyle` **[measured, read from `services.jar` on the phone]**. So the first
    version played on the notification volume: louder than the ring volume (ring 2, notification 7:
    0 dB against -22 dB), and silent at notification volume 0 (no player at all). Now it is a
    `CallStyle.forIncomingCall` notification, with the call's own Answer and Decline buttons and its
    screen as tap and full-screen intent. Measured: player of `systemui`, usage 6, ring stream
    (`ST=2`), gain equal to the ring volume's (-22 dB at ring 2 with notification 7; -8.7 dB at ring 5
    with notification 0, where it used to be silent), vibration by `android` with usage RINGTONE.
    Android sends a call style notification only with a full-screen intent or as a foreground
    service's notification, else it drops it with a log line. AOSP also accepts CallStyle when
    it strips a denied full-screen intent [S45]. `SystemRing` submits the alert with its intent
    even when full-screen access is off, and Android decides whether the intent may launch.
    The sound and vibration still use the ringtone channel. Setup warns when Android cannot
    launch the full-screen notification. `AppRinger` looks again 1.5 s later (`SystemRing.isUp`)
    and reports a notification Android did not keep.
  - **One notification for each call** (tag with the call id), so one call never updates another's
    and a leftover cannot mute the next: Android lets only one insistent (looping) alert run at a
    time and mutes a new one while another loops.
  - **Cooldown, which stays.** Android 15 and later lower and then drop the alerts of an app that
    alerts again soon (`NotificationAttentionHelper`, "polite notifications"; settings
    `notification_cooldown_enabled` and `_all`, on by default). Measured thresholds on this build: a
    second alert within 60 s plays at 30% (-10 dB); a third within 10 s of the previous one is muted,
    **sound and vibration both**, though the notification is posted and `isUp` says so. Three calls
    7 s apart rang full, quieter, not at all, then the same again; calls 13 s apart were all heard,
    quieter. It is keyed by app, not by notification or call, so distinct notifications per call do
    **not** help (measured: they were distinct in every run above). The only exemptions are the
    categories `alarm`, `car_emergency` and `car_warning`, and apps holding
    `RECEIVE_EMERGENCY_BROADCAST`; a call is none of them, and claiming one would be a misuse. Nothing
    an app may set turns it off, and the app is told nothing about a muted alert. **This cannot be
    guaranteed away.** What the user is told: the notification says Android may ring quieter or not at
    all when calls come close together, and the Sounds page says so under its footnote (both
    translated). The call screen always shows.
  - It rings with the **default** ringtone and a plain vibration, not the person's.
- The last-resort `SystemRinger` follows the same rules.

**Other routes that were considered, and why they are not used** (all for an allowed caller in
priority mode without alarms):
- *Give the call back to Android's ringer.* Telecom asks the connected dialer's manifest
  (`IN_CALL_SERVICE_RINGING`), once per bind, never per call. Two services, one enabled by the app
  according to Do Not Disturb, would need the app awake at every Do Not Disturb change and would
  race the call, which knows its caller only when it arrives. The other way round (system rings,
  the screening service silences calls it wants to ring itself, option C above) has no cooldown and
  would be exact, but inverts the ringer, never sees hidden callers, and rings twice or not at all when
  screening is slow. Not built; it is the way to fix the cooldown if it matters on a real phone.
- *The app's own player with ringtone usage.* Muted by Android for every package but four system ones.
  Its player reports `started`, and nothing public says it is muted.
- *Other usages.* `ALARM` is muted when alarms are off. `VOICE_COMMUNICATION_SIGNALLING`,
  `ASSISTANCE_ACCESSIBILITY` are never muted but are not ringtones: they follow another stream and
  would be a misuse. `MEDIA` depends on a Do Not Disturb choice and the media volume. None is used.
- *A channel of the app with its own sound.* A channel's sound and vibration cannot change, and the
  channel's ringtone usage survives only on a call style notification (above).

**Late start of ringing: measured, and fixed.** The slowest start was 9.4 s on a locked cold start
(6.7 s after ringing began). With timing lines in the app, forced cold, locked (ms since the process
began, first ring after the install): `ring()` at 1.3 s, the saved choices at 2.9 s (first database
open, off the main thread), the tone chosen at 3.1 s, **the sound's first line at 7.6 s**: the ringer
had to get back to the main thread, which was busy starting the call screen, and waited 4.5 s; then
the player's own steps on the main thread took 2 s more (create, `prepareAsync`, the prepared
callback). Warm, the same steps take 0.1 s. So the cause was the main thread, in the app's own
ringer, not Telecom. Now the ringer works on a thread of its own (`SmartDialerRinger`, audio
priority, `androidRinger`): its state changes are posted to it, the player's `MediaPlayer` is made
there so its callbacks come there, and only problems are reported on the main thread. Forced-cold
locked rings, three of them, then started 0.99, 0.31 and 0.35 s after `SET_RINGING` (first one after
the install 0.99 s). What is left before that is Telecom and process start: about 1 s from the call
to the ring request on this emulator, and an unoptimized debug build.

**Ring through silent.** Silent mode mutes ring audio. Changing ringer mode needs Do Not Disturb
access and is also hardened; using the alarm stream would misuse it and bypass user intent
**[infer]**. Treat as **[open]**; vibrate-only mode is a safer first promise.

**Test.** Emulator: matrix of ringer mode, DND, silenced, volume keys, locked, screen off, with
`adb shell cmd audio set-enable-hardening throw` and `adb shell dumpsys audio` (look for
`AudioHardening`) [S32]. Phone (required): audible check, vibration strength, OEM sound modes,
Bluetooth and watch ringing, ringing after a day idle.

### 4.16 Flip to silence

**API.** Accelerometer through `SensorManager` while a call rings; then
`TelecomManager.silenceRinger()` (default dialer allowed; reliable only after the ringtone has
started) [S12], or stop our own ringing. Silencing must not reject.

**Permissions.** None for normal sampling rates; rate limits are far above need [S38].

**Traps.** Background apps get no continuous sensor events from Android 9; run in the foreground
service or with the call screen visible [S38]. Whether a bound InCallService counts is **[open]**.
Require a face-up to face-down change after ringing starts (not "already face down"), debounce,
unregister immediately. The OEM may have its own gesture.

**Failures.** No events with screen off; pocket false positives; silence before ringtone start;
second ringing call.

**Test.** Emulator: virtual sensors panel, or `sensor set acceleration x:y:z` [S29] (not tried on
this preview emulator). Phone (required): locked, screen off, table, pocket, Fold open and closed.

### 4.17 Visual voicemail without internet

**Reader only** **[doc]** [S39]. Query `VoicemailContract.Voicemails` with `READ_VOICEMAIL`. If
`HAS_CONTENT` is 0, broadcast `ACTION_FETCH_VOICEMAIL` to the source package, then play from the
item URI. Show `TRANSCRIPTION` if present; transcribe locally otherwise. Mark read or delete with
`WRITE_VOICEMAIL`; the source syncs changes. For OMTP rows, show only those from the current
visual voicemail package.

**Do not declare `VisualVoicemailService`.** AOSP tries the default dialer first, then carrier
packages, then the system client, then the system dialer [S40]. Declaring it would take over, and
we cannot sync a mail server without INTERNET **[infer]**.

**Open** **[open]**: whether the system client runs by default for each carrier; whether the user
must first enable it in the stock app; whether the carrier's service needs its own app; Google Fi
support. VoIP-style or app-only voicemail will not appear.

**Failures.** No rows; content never arrives; source app disabled; changes not syncing.

**Test.** Emulator: a debug app inserts rows with `ADD_VOICEMAIL` to exercise the list, fetch and
playback. Phone (required): the whole question. Check B22's network need there before building;
the fallback is dialing voicemail (4.10).

### 4.18 Android Auto and Wear OS

**Android Auto.** Car-mode InCallService UI needs the system `CONTROL_INCALL_EXPERIENCE`
permission **[AOSP]** [S5], and the dialer role forbids declaring that metadata [S3]. The Car App
Library calling category is beta, limited to Play testing tracks, and built on the Telecom
Jetpack library for calling apps [S41]; that is not the role of a UI-only phone app. Press
reports say Android Auto only offers the stock dialer, with third-party support seen only in a
teardown behind an allowlist [S42]; current status **[open]**. Car answer and decline probably
work for carrier calls whichever dialer is default **[infer]**.

**Bluetooth cars, headsets, Wear OS.** AOSP has a separate (flag-controlled) binding for the
Bluetooth stack's own in-call service, apart from the dialer **[AOSP]** [S5], so answer and hang
up over hands-free should work without our code **[infer]**. A watch connected that way should show its own call screen
**[infer]**. Ongoing notifications are not bridged to watches [S43], so do not rely on ours
appearing. A companion app can get InCallService access with `MANAGE_ONGOING_CALLS` and a paired
wearable [S4]; whether specific watch companion apps work with a third-party dialer is
**[open]**. Calls with `PROPERTY_IS_EXTERNAL_CALL` are delivered only if we opt in [S10]; do not
opt in yet.

**Permissions.** None for the system paths.

**Test.** Emulator: nothing conclusive (the project uses a default system image without Google
apps). Phone (required): each car and watch, ringing, caller name, answer, decline, audio
switching, with ours and the stock dialer as comparison. Do this before designing B20.

## 5. Suggested order inside B1 to B3

1. Notifications and call foreground service (4.1-4.3), keeping system ringing.
2. SIM picker, audio endpoints, proximity, conference-aware call list, DTMF.
3. Placing calls with the emergency rules, call log, contacts, voicemail number.
4. First real-phone pass with the stock dialer installed, before any ringing or blocking work.
5. Debug ConnectionService app early; most multi-call and multi-SIM tests depend on it.

Decisions for you: before-first-unlock limit (4.12), ringing option (4.15), whether to request the
call-screening role (4.13), and what "ring through silent" may mean.

## 6. Test setup

**Emulator.** `tools\fake-call.ps1`; `adb shell cmd role add-role-holder android.app.role.DIALER
dev.smartdialer`; `adb shell dumpsys telecom`; `adb shell telecom` subcommands [S22];
`adb shell cmd notification set_dnd on` **[open]**. No call audio.

**Real phone.** Only after items 1 to 3 above. Keep the stock dialer installed so you can switch
back. Never dial emergency numbers.

**Only a real phone can settle:** audible ringing on Android 17 and OEM builds; Bluetooth, cars
and watches; hold, merge and second calls per carrier; dual SIM and Wi-Fi calling; DTMF with
real menus; hidden callers and caller verification; visual voicemail; flip and proximity sensors;
background survival under OEM battery management.

## Sources

AOSP mirror base: `https://raw.githubusercontent.com/LineageOS/` written as `LOS/`. `DA/` means
`https://developer.android.com/`.

- S1 DA/reference/android/telecom/InCallService
- S3 https://android.googlesource.com/platform/packages/modules/Permission/+/refs/heads/main/PermissionController/res/xml/roles.xml
- S4 DA/develop/connectivity/telecom/dialer-app
- S5 LOS/android_packages_services_Telecomm/lineage-22.2/src/com/android/server/telecom/InCallController.java and https://android.googlesource.com/platform/packages/services/Telecomm/+/refs/heads/main/src/com/android/server/telecom/InCallController.java
- S6 DA/reference/android/app/Notification.CallStyle
- S7 https://source.android.com/docs/core/permissions/fsi-limits
- S8 DA/reference/android/app/NotificationManager
- S9 DA/develop/ui/views/notifications/call-style
- S10 DA/reference/android/telecom/Call and DA/reference/android/telecom/Call.Details
- S11 DA/reference/android/telecom/CallEndpoint
- S12 DA/reference/android/telecom/TelecomManager
- S13 DA/reference/android/telecom/CallScreeningService and DA/reference/android/telecom/CallScreeningService.CallResponse.Builder
- S14 DA/reference/android/provider/CallLog.Calls
- S15 DA/reference/android/provider/ContactsContract.PhoneLookup and DA/reference/android/provider/ContactsContract.ContactOptionsColumns
- S16 DA/develop/connectivity/telecom/dialer-app/prevent-spoofing and DA/reference/android/telecom/Connection
- S17 DA/privacy-and-security/direct-boot
- S18 LOS/android_packages_services_Telecomm/lineage-22.2/src/com/android/server/telecom/CallsManager.java
- S19 LOS/android_packages_services_Telecomm/lineage-22.2/src/com/android/server/telecom/ui/MissedCallNotifierImpl.java
- S20 LOS/android_packages_services_Telecomm/lineage-22.2/src/com/android/server/telecom/CallLogManager.java
- S21 LOS/android_packages_providers_ContactsProvider/lineage-22.2/src/com/android/providers/contacts/CallLogProvider.java
- S22 LOS/android_packages_services_Telecomm/lineage-22.2/src/com/android/server/telecom/TelecomShellCommand.java
- S23 LOS/android_packages_services_Telephony/lineage-22.2/src/com/android/phone/TelephonyShellCommand.java
- S24 LOS/android_packages_services_Telecomm/lineage-22.2/src/com/android/server/telecom/TelecomServiceImpl.java
- S25 DA/about/versions/17/behavior-changes-17
- S26 DA/reference/android/telephony/TelephonyManager
- S27 DA/reference/android/provider/BlockedNumberContract
- S28 DA/develop/background-work/services/fgs/service-types
- S29 DA/studio/run/emulator-console
- S30 DA/guide/components/activities/background-starts
- S31 DA/about/versions/12/behavior-changes-12
- S32 DA/about/versions/17/changes/bg-audio
- S33 Search result over mirrored `NotificationManagerService` commits (https://gitlab.e.foundation/e/os/android_frameworks_base); the file itself was not read
- S34 DA/develop/connectivity/bluetooth/bt-permissions
- S35 LOS/android_packages_services_Telecomm/lineage-22.2/src/com/android/server/telecom/Timeouts.java and .../callfiltering/CallScreeningServiceFilter.java
- S36 LOS/android_packages_services_Telecomm/lineage-22.2/src/com/android/server/telecom/Ringer.java
- S37 DA/reference/android/os/VibrationAttributes
- S38 DA/develop/sensors-and-location/sensors/sensors_overview
- S39 DA/reference/android/provider/VoicemailContract, DA/reference/android/provider/VoicemailContract.Voicemails, DA/reference/android/telephony/VisualVoicemailService and https://source.android.com/docs/core/config/voicemail
- S40 LOS/android_packages_services_Telephony/lineage-22.2/src/com/android/phone/vvm/RemoteVvmTaskManager.java
- S41 DA/training/cars/communication/calling
- S42 Press, not official: https://www.androidauthority.com/android-auto-dialer-app--3488295/
- S43 DA/training/wearables/notifications/bridger
- S44 https://github.com/aosp-mirror/platform_frameworks_base (`master`):
  `services/core/java/com/android/server/notification/ZenModeHelper.java`,
  `NotificationManagerService.java` and `NotificationAttentionHelper.java`
- S45 https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android14-release/services/core/java/com/android/server/notification/NotificationManagerService.java
