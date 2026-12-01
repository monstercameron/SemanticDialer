# Manual test of real calls

Run 2026-12-01, about 04:44 to 05:31, on the virtual phone `emulator-5584` (Android API 37, 1272 x 2772), with Smart Dialer as the default phone app.

## Result

**53 PASS, 3 FAIL, 5 BLOCKED** (61 checks). `PASS (app)` means the app did the right thing whenever the virtual modem did not drop the call.

Failures:

1. Do Not Disturb: a suppressed call still wakes a locked phone and fills the screen.
2. A `tel:` link in a web page opens the system dialer, not Smart Dialer.
3. The conference screen's picture reads `Cc` (cosmetic).

## What was tested

- Debug APK built 04:43:07 from commit `7718bae`, installed 04:44:16, SHA-256 on the phone `4bcd8f1a69e7...`. Permissions were already granted by the dialer role.
- The project moved on during the run (HEAD `1c28f66` at the end, and the APK on disk was rebuilt at 05:21). **Those later commits were not installed or tested.** Line numbers below are for `7718bae`.
- Calls were simulated with `netsim gsm`. Numbers: 5550134, 5550155, 5550166, 5550177, 5550188. No emergency number was typed, dialed or simulated.
- Only the swipe answer style, the default in-call layout and a swipe lock without PIN were used.
- Screenshots and logs are in a temporary folder that a reboot of the computer or a cleanup can clear: `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots` and `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\logs`.

## Checks

### Ringing

| # | Check | Steps | Expected | Actual | Result | Screenshot |
|---|---|---|---|---|---|---|
| 1 | Banner, unlocked, phone in use | Home screen (also app open); `netsim gsm call 5550134` | Heads-up banner with Decline and Answer; call screen not forced open | Banner on `calls_incoming` (importance 4) over launcher and over the app | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\10-banner-unlocked.png`<br>`C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\10b-banner-over-app.png` |
| 2 | Banner Answer | Tap Answer on the banner | Call active, call screen opens | Telecom ACTIVE, in-call screen, ongoing notification | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\11-incall-after-banner-answer.png` |
| 3 | Banner Decline | Tap Decline on the banner | Call rejected, nothing left behind | `REQUEST_REJECT`, cause REJECTED, no missed-call notification for it | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\13-after-banner-decline.png` |
| 4 | Locked, screen off | Swipe lock on, KEYCODE_SLEEP, ring | Screen wakes, full-screen call over lock screen | Woke; CallActivity over the lock screen; quiet notification on `calls_current` | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\14-fullscreen-locked-dark.png` |
| 5 | Locked, screen on | Lock screen showing, ring | Full-screen call | Full-screen call | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\17-locked-awake-ringing.png` |
| 6 | No lock, screen off | Lock off, screen off, ring | Screen wakes with full-screen call | As expected | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\19-screenoff-nolock-ringing.png` |
| 7 | Swipe to answer | Short drag, then full swipe right (once locked, once unlocked after tapping the banner body) | Short drag does nothing; full swipe answers | Both answered; locked, it stayed over the lock screen. Short drag tried once (locked) and did nothing | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\14b-fullscreen-unlocked-dark.png`<br>`C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\15-locked-after-swipe-answer.png` |
| 8 | Swipe to decline | Full swipe left, locked and unlocked | Call rejected | `REQUEST_REJECT` both times | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\19-screenoff-nolock-ringing.png` |

### In a call

| # | Check | Steps | Expected | Actual | Result | Screenshot |
|---|---|---|---|---|---|---|
| 9 | Mute and unmute | Tap Mute twice | Microphone muted, then not; button follows | `isMuted: true` then `false`; `dumpsys audio` mic mute follows; button state follows | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\20-muted.png` |
| 10 | Keypad tones | Keypad, tap 1 2 3 * 0 # | Six tones, each stopped; digits shown | 6 START_DTMF and 6 STOP_DTMF, about 200 ms each; screen shows 123*0#. Far-end audio cannot be checked | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\23-incall-keypad-typed.png` |
| 11 | Speaker off and on | Tap Speaker | Sound moves between earpiece and speaker | Virtual phone has no earpiece (`no EARPIECE!`, `supportedRouteMask: SPEAKER`). Button shows on; tap changes nothing | BLOCKED: no second audio output | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\21-speaker-tap.png` |
| 12 | Audio output list | Open keypad, read Audio output | Lists the outputs Android reports, current one ticked | Only Speaker, ticked, which matches Android. Choosing another output not tried (none exists) | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\22-incall-keypad.png` |
| 13 | Hold and resume, repeated | Tap Hold over and over on 5 calls (1.5 to 6 s apart); read `dumpsys telecom`, `netsim gsm status`, radio log | Telecom alternates ON_HOLD and ACTIVE; any drop attributed | App behaves correctly. 21 hold/unhold requests, 5 ended the call. **The virtual modem drops them, not the app** (evidence below) | PASS (app) | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\24-hold-hold.png`<br>`C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\24-hold-resume.png` |

### Two calls

| # | Check | Steps | Expected | Actual | Result | Screenshot |
|---|---|---|---|---|---|---|
| 14 | Second call, call screen in front | During a call, ring 5550155 | Incoming screen saying there is another call | Shows `1 other call`; quiet notification, no banner | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\54-incoming-during-outgoing.png` |
| 15 | Second call, away from the app; decline | Call active, Home, ring 5550155, banner Decline | Banner; first call unaffected | As expected; only the second call rejected | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\60-second-call-banner.png`<br>`C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\61-after-decline-second.png` |
| 16 | Answer second call | Swipe or banner Answer | First held, second active, two-call screen | Worked 7 times of 10; 3 times the virtual modem dropped both calls on the switch request | PASS (app) | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\55-two-calls-dark.png`<br>`C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\62-two-calls-after-banner-answer.png` |
| 17 | Swap | Tap Swap 3 times | Front and held change places | 3 of 3; telecom, modem and screen agree | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\57-swap1.png`<br>`C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\57-swap2.png`<br>`C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\57-swap3.png` |
| 18 | Merge | Tap Merge (5 tries) | One conference with both numbers listed | 2 of 5 gave a correct conference; 3 times the modem returned no calls after CONFERENCE | PASS (app) | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\58-merged-dark.png` |
| 19 | Conference keypad, hold, resume | In the conference: Keypad, Hide, Hold, Hold | All act on the conference | As expected | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\L11b-conference-keypad-light.png`<br>`C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\L11c-conference-hold-light.png` |
| 20 | Far end leaves the conference | `netsim gsm cancel 5550155` | Screen follows what the modem reports | The modem reported no calls at all, so the app closed. Whether one party can stay could not be shown | BLOCKED: simulator ends both | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\L11d-conference-one-left.png` |
| 21 | Keypad with two calls | Keypad, tap 5, Hide | Tone keys over the front call | As expected | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\63-two-calls-keypad.png` |
| 22 | `Muted - Unmute` button with two calls | Mute, then answer a second call; also KEYCODE_MUTE and headset key | Button appears and unmutes | Never appeared: Android unmutes when a call is answered; KEYCODE_MUTE does not change Telecom's mute; the headset long press sent by adb acted as a short press and ended the front call | BLOCKED: no way to mute here | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\62-two-calls-after-banner-answer.png` |
| 23 | End with two calls | End call on the two-call screen | Front call ends, held call comes back | Front ended, held resumed to ACTIVE, single-call screen | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\64-after-end-front.png` |
| 24 | End a conference | End call | Everyone disconnected | Both ended, cause LOCAL, notifications gone | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\59-after-end-conference.png` |

### Ongoing notification and hang up

| # | Check | Steps | Expected | Actual | Result | Screenshot |
|---|---|---|---|---|---|---|
| 25 | Return to the call | Home; tap notification body; status-bar chip; in the app tap `Return to call`; Back | Each route reaches the call; Back leaves the call running | Body and button return. The chip opens Android's pop-up with Hang Up (system behaviour) | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\31-shade-ongoing.png`<br>`C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\32-return-from-notification.png`<br>`C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\33-app-home-return-to-call.png` |
| 26 | Hang up from the notification | Tap Hang Up in the shade | Call ends, notification goes | `REQUEST_DISCONNECT`, cause LOCAL, notification gone | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\34-shade-before-hangup.png`<br>`C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\35-after-notification-hangup.png` |
| 27 | Caller hangs up | `netsim gsm cancel` during a call, unlocked and locked | Call screen and notification close | Both closed | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\16-locked-after-remote-hangup.png`<br>`C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\65-after-remote-end.png` |

### Missed calls

| # | Check | Steps | Expected | Actual | Result | Screenshot |
|---|---|---|---|---|---|---|
| 28 | One caller | Ring, cancel before answering | One notification: number, `Missed call`, Call back | As expected | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\44-missed-one-shade.png` |
| 29 | Two callers | Miss 5550134, 5550155, 5550134 | One per caller with its own count | `2 missed calls` and `Missed call`, grouped by Android | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\86b-two-callers-expanded.png` |
| 30 | Tap the notification body | Tap 5550155 | Keypad filled, no call; only that caller marked seen | As expected | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\87-missed-body-tap-keypad.png` |
| 31 | Call back | Tap Call back (single and grouped) | Real call to that number; notification cleared | Dialing started, call-log rows marked seen | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\45-callback-dialing-dark.png`<br>`C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\88-two-callers-callback-button.png` |
| 32 | Swipe away, unlocked | Swipe callers away one at a time | Only that caller marked seen | `new=0, is_read=1` for that caller only; stays gone | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\41-after-swipe-one-missed.png`<br>`C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\42-after-all-swiped.png` |
| 33 | Swipe away, locked | Swipe on the lock screen (no PIN) | Comes back without sound; stays unseen | Reposted in group `missed_calls_again`; row still `new=1`. Silence judged from the group setting, not heard | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\89-locked-missed-before-swipe.png`<br>`C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\89b-locked-after-swipe.png` |
| 34 | After reboot | `adb reboot` with one unseen call (booted in under 30 s) | Notification returns | Returned for 5550177 | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\89c-after-reboot.png` |

### Permission, channel and Do Not Disturb

| # | Check | Steps | Expected | Actual | Result | Screenshot |
|---|---|---|---|---|---|---|
| 35 | Notifications permission revoked, unlocked | `pm revoke ... POST_NOTIFICATIONS`; ring, answer, Home, hang up; then miss a call | Call screen opens by itself; call usable | Screen opened and answered; ongoing call notification still shown by Android; no missed-call notification (Android blocks it) | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\80-revoked-ringing.png`<br>`C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\81b-revoked-shade-during-call.png`<br>`C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\82-revoked-after-missed.png` |
| 36 | Permission revoked, locked and screen off | Same permission state; ring; swipe decline | Full-screen call | As expected | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\83-revoked-locked-ringing.png` |
| 37 | Permission restored | `pm grant`; ring; miss | Banner and missed notification return; flags as before | Both returned (including calls missed meanwhile); flags identical | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\84-restored-banner.png`<br>`C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\85-restored-missed.png` |
| 38 | Incoming channel disabled | Settings greys out the channel while the app is the dialer, so the role was moved to the system dialer, where the channel ended at importance 0; role returned; ring and answer | Call screen opens by itself | Opened; quiet notification on `calls_current` | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\90-channel-settings.png`<br>`C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\91-channel-off-ringing.png` |
| 39 | Channel restored | Role moved away, switch on, role returned; ring | Banner again | Importance 4; banner shown | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\92b-channel-restored.png`<br>`C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\93-channel-restored-banner.png` |
| 40 | Do Not Disturb, phone in use | `cmd notification set_dnd priority`; ring a new number, then ring it again | First call quiet; repeat caller let through | First: `DND suppressed`, no ringer, no banner. Repeat: ringer and banner (system matched the caller) | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\94-dnd-unlocked-first.png`<br>`C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\95-dnd-unlocked-repeat.png` |
| 41 | Do Not Disturb, locked and screen off | Same, new number 5550166, phone asleep | A caller Do Not Disturb suppresses does not light the phone | **Screen woke and the full-screen call appeared** although Telecom said `DND suppressed` and skipped ringing | FAIL | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\96-dnd-locked-first.png` |
| 42 | Do Not Disturb, locked, repeat caller | Ring 5550166 again | Full-screen call and ringer | As expected | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\97-dnd-locked-repeat.png` |

### Placing calls

| # | Check | Steps | Expected | Actual | Result | Screenshot |
|---|---|---|---|---|---|---|
| 43 | Keypad Call | Type 5550134, check the field, tap Call | Real outgoing call, Calling screen | Telecom DIALING, modem `dialing`, notification `Calling...`, Hold disabled | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\51-keypad-typed.png`<br>`C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\52-outgoing-dialing.png` |
| 44 | Far end answers | `netsim gsm accept 5550134`; wait 18 s | Screen shows the call timer | Modem said `active` but sent Android no call-state update, so the app stayed on Calling. When a second incoming call made the modem report, the first went ACTIVE and showed `On call` | BLOCKED: virtual modem does not report the answer | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\53-outgoing-after-accept.png` |
| 45 | End after answer, from the app | Accept, then End call (screen still said Calling, see above) | Call ends | `REQUEST_DISCONNECT`, modem empty | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\46-callback-active.png` |
| 46 | End after answer, from far end | Accept, then `netsim gsm cancel` | Screen closes, back to keypad | As expected; number field empty | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\66-after-far-end-hangup.png` |
| 47 | Long-press 1 calls voicemail | Hold 1 on an empty keypad | Voicemail is called | Not dialed: the virtual SIM's voicemail number is +15557654321 (read in Settings, unchanged), which is outside the allowed 555-01xx numbers | BLOCKED: test rule | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\67b-voicemail-setup.png` |
| 48 | Long-press 1, phone permission off | `pm revoke ... CALL_PHONE`; hold 1; `pm grant` | Gesture reaches voicemail; explains why nothing was called | Message `Voicemail was not called. The phone permission is off...`; no call. Permission restored | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\69-longpress1-no-permission.png` |
| 49 | Long-press 1 with digits typed | Type 555, hold 1 | No voicemail call | Field became 5551; no call | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\68-longpress1-with-number.png` |
| 50 | `tel:` dial request | `am start -a android.intent.action.DIAL -d tel:...` (plain and formatted with a pause) | Keypad filled, nothing dialed | 5550134 and +14155550155 (pause part dropped); no call created | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\70-tel-dial-link.png`<br>`C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\71-tel-dial-link-formatted.png` |
| 51 | `tel:` link tapped in a web page | WebView Browser Tester page with a `tel:5550134` link; tap it | Smart Dialer's keypad is filled | **The system dialer opened instead** (nothing dialed). Same with `am start` VIEW and with DIAL + BROWSABLE | FAIL | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\74-webview-link.png`<br>`C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\75-after-web-tel-link.png` |

### Screens in light and dark

| # | Check | Steps | Expected | Actual | Result | Screenshot |
|---|---|---|---|---|---|---|
| 52 | Layout: Incoming banner | Screenshot in both themes and inspect | No clipping, overlap or unreadable text | No fault seen | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\L01-banner-light.png`<br>`C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\10-banner-unlocked.png` |
| 53 | Layout: Incoming, full screen | Screenshot in both themes and inspect | No clipping, overlap or unreadable text | No fault seen | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\L02-incoming-light.png`<br>`C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\14-fullscreen-locked-dark.png` |
| 54 | Layout: Second incoming | Screenshot in both themes and inspect | No clipping, overlap or unreadable text | No fault seen | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\L07-second-incoming-light.png`<br>`C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\54-incoming-during-outgoing.png` |
| 55 | Layout: Calling | Screenshot in both themes and inspect | No clipping, overlap or unreadable text | No fault seen | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\L13-dialing-light.png`<br>`C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\52-outgoing-dialing.png` |
| 56 | Layout: In call | Screenshot in both themes and inspect | No clipping, overlap or unreadable text | No fault seen | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\L03-incall-light.png`<br>`C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\11-incall-after-banner-answer.png` |
| 57 | Layout: In call, muted | Screenshot in both themes and inspect | No clipping, overlap or unreadable text | No fault seen | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\L04-incall-muted-light.png`<br>`C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\20-muted.png` |
| 58 | Layout: In-call keypad | Screenshot in both themes and inspect | No clipping, overlap or unreadable text | No fault seen | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\L05-keypad-light.png`<br>`C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\23-incall-keypad-typed.png` |
| 59 | Layout: On hold | Screenshot in both themes and inspect | No clipping, overlap or unreadable text | No fault seen | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\L06-onhold-light.png`<br>`C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\24-hold-hold.png` |
| 60 | Layout: Two calls | Screenshot in both themes and inspect | No clipping, overlap or unreadable text | No fault seen | PASS | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\L08-two-calls-light.png`<br>`C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\55-two-calls-dark.png` |
| 61 | Layout: conference | Screenshot in both themes and inspect | A group or unnamed-person picture | **Picture shows the letters `Cc`**, taken from the words `Conference call`. Rest of the layout is fine | FAIL | `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\L11-conference-light.png`<br>`C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\58-merged-dark.png` |

## Failures

### 1. Do Not Disturb does not keep a locked phone dark

Log `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\logs\96-dnd-locked-first.log`:

```text
12-01 05:28:06.024   628  3617 I Telecom : Event: RecordEntry TC@5: DND_PRE_CHECK_COMPLETED, true
12-01 05:28:06.039   628  3617 I Telecom : Event: RecordEntry TC@5: FILTERING_COMPLETED, [Allow, logged, notified, DND suppressed, DND suppressed]
12-01 05:28:06.045   628  1054 I Telecom : Event: RecordEntry TC@5: SKIP_RINGING, Inaudible: isVolumeOverZero=true, shouldRingForContact=false isVibratorEnabled=false
12-01 05:28:06.060   628  2927 I ActivityTaskManager: START u0 {flg=0x10000000 xflg=0x4 cmp=dev.smartdialer/.phone.CallActivity} with LAUNCH_SINGLE_INSTANCE from uid 10157 (dev.smartdialer) (BAL_ALLOW_TOKEN) result code=0
12-01 05:28:06.083   628   642 I PowerManagerService: Waking up from Asleep (uid=1000, reason=WAKE_REASON_APPLICATION, details=android.server.wm:TURN_ON:handleTurnScreenOn)...
```

Cause: the app opens the screen itself (the `START` is from its own uid, without the notification's `NO_USER_ACTION` flag). `android/app/src/main/kotlin/dev/smartdialer/phone/CallAlerts.kt:99` returns true for any locked or sleeping phone, `CallNotifications.kt:58-61` then calls `showCall`, and `CallActivity.kt:26-27` shows over the lock screen and turns the screen on. Nothing looks at Do Not Disturb. The comment at `CallAlerts.kt:84-89` shows opening the screen is deliberate, to survive a blocked full-screen notification, so this needs a product decision. If it should respect Do Not Disturb, the direct open has to tell a suppressed call apart from a notification that merely failed to open. Only the priority mode was tried.

### 2. A web `tel:` link goes to the system dialer

Log `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\logs\t34-web-link.log`:

```text
12-01 05:17:00.810   628  2764 I ActivityTaskManager: START u0 {act=android.intent.action.VIEW cat=[android.intent.category.BROWSABLE] dat=tel:xxxxxxx xflg=0x4 cmp=com.android.dialer/.main.impl.MainActivity (has extras)} with LAUNCH_SINGLE_TASK from uid 10110 
```

`cmd package query-activities` lists only `com.android.dialer` and Contacts for VIEW `tel:`, and only `com.android.dialer` for DIAL `tel:` with BROWSABLE. Plain DIAL resolves to Smart Dialer.

Cause: `android/app/src/main/AndroidManifest.xml:46-54` declares only `ACTION_DIAL` with category `DEFAULT`: no `ACTION_VIEW` filter for `tel:` and no `BROWSABLE` category. A VIEW filter also needs `MainActivity.kt:105-107` to treat VIEW like DIAL (today only DIAL opens the keypad). It must keep filling the keypad without calling. Neither file changed up to `1c28f66`.

### 3. Conference picture reads `Cc`

Visual fault, no log. `phone/LiveCalls.kt:95-96` names the caller `Conference call`; `phone/CallText.kt:93` passes that name on as the picture name for everything except a hidden number; `core/ui/.../components/Media.kt:264` treats it as a person's name. Returning an empty picture name for a conference would give the unnamed picture, or a group picture could be added.

## Dropped calls: the virtual modem

Every drop examined followed one app request that the modem acknowledged, then an empty call list from the modem. Telecom recorded cause `REMOTE` (`MISSED` for a call still being answered); the app sent no `REQUEST_DISCONNECT`. `netsim gsm status` still listed the calls.

```text
12-01 04:49:34.909   628  1537 I Telecom : Event: RecordEntry TC@23: REQUEST_HOLD, null
12-01 04:49:34.924   628  2976 I Telecom : Event: RecordEntry TC@23: SET_DISCONNECTED, disconnected set explicitly> DisconnectCause [ Code: (REMOTE) Label: () Description: () Reason: (NORMAL) Tone: (27)  TelephonyCause: 2/-1 ImsRe
12-01 04:49:34.912   989   989 D RILJ    : [0392]> REQUEST_SWITCH_WAITING_OR_HOLDING_AND_ACTIVE [PHONE0]
12-01 04:49:34.913   989  1335 D RILJ    : [0392]< REQUEST_SWITCH_WAITING_OR_HOLDING_AND_ACTIVE  [PHONE0]
12-01 04:49:34.915   989  1335 D RILJ    : [0393]< GET_CURRENT_CALLS {} [PHONE0]
```

| Request | Tries | Dropped by the modem |
|---|---|---|
| Hold or unhold, one call | 21 | 5 |
| Answer a second call (hold and answer) | 10 | 3 |
| Merge | 5 | 3 |
| Answer a single call | many | 1 seen |

Twice, when the modem next reported its list, a dropped call came back as a new call, so it had never ended there. The app showed it correctly (`C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\56-ghost-call-reappears.png`). Telecom logs a second call dropped this way as missed, so the app then shows a missed call for it. `dumpsys telecom` history: `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\logs\25-telecom-after-hold-drops.txt`. A real phone is needed to confirm hold, merge and answer reliability.

## Smaller observations (not counted)

- Home page during a call: `Return to call` covers part of the search field (`MainActivity.kt:69-82`). `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-calls\shots\33-app-home-return-to-call.png`
- The in-call keypad's status line leaves out the SIM name the other call screens show (`RealCallScreen.kt:120`).
- With only a speaker, the Speaker button looks switchable but does nothing (`CallText.kt:124-127`).
- A system `5 missed calls` notification from before this run stayed beside the app's own, even after the app cleared missed calls. It did not come back after the reboot.

## Not tested

Real hardware and audio; ringtone and vibration by ear; proximity screen-off; earpiece, wired or Bluetooth audio; two SIMs and the SIM choice screen; hidden or carrier-verified numbers; a PIN lock, hidden lock-screen content and Call back from a locked screen; the Tap answer style and other in-call layouts; other Do Not Disturb modes and starred contacts; landscape and folded sizes; any emergency path.

## Phone state afterwards

Left with no call, the app on its home page, Smart Dialer as dialer, swipe lock off, Do Not Disturb off, all permissions granted with their role flags, and channel importances as before.

Changed and restored: screen lock, Do Not Disturb, `POST_NOTIFICATIONS`, `CALL_PHONE`, the incoming channel and the dialer role (moved to `com.android.dialer` three times). The light theme was a temporary preview; the saved dark theme is unchanged.

Left behind:

- The incoming channel now carries Android's "set by user" mark (`mUserLockedFields` 0 before, 4 now), which cannot be cleared without clearing app data.
- The call log has the test calls, and missed calls from before this run are now marked as read.
- The phone was rebooted once; the old system missed-call notification is gone.
- The system dialer was opened by the link test and may still hold 555-0134 in its keypad.
