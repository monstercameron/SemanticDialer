# Manual test of telephony after the wiring

Run 2026-12-01, about 07:30 to 09:12, on the virtual phone `emulator-5584` (Android API 37, 1272 x 2772), with Smart Dialer as the default phone app. Calls were simulated with `netsim gsm`. Only 555-01xx numbers were used. No emergency number was typed, dialed or simulated.

## Result

**89 PASS, 12 FAIL, 8 BLOCKED** (109 checks: 61 repeated from [manual-calls.md](manual-calls.md) and 48 new). `PASS (app)` means the app did the right thing whenever the virtual modem did not drop the call.

Failures, most severe first:

| Rank | Check | Failure |
|---|---|---|
| 1 | R2 | The phone often does not ring: 8 of 50 calls that should have sounded had no ringtone at all |
| 2 | 40 | Do Not Disturb: callers Android lets through (repeat, starred) get no sound and no vibration |
| 3 | 42 | The same on a locked phone: the screen opens, nothing sounds or vibrates |
| 4 | R3 | Notification volume 0 silences calls although ring volume is 5 |
| 5 | X1 | A ringing call on a locked phone was answered with no touch (seen once, not reproduced, cause unknown) |
| 6 | R1 | The chosen ringtone does not play while notifications are on |
| 7 | N2 | Incoming, ongoing and missed call notifications show the number, not the contact name |
| 8 | 29 | Missed-call notification keeps an old count: two misses show `Missed call` |
| 9 | 33 | After swiping many missed calls on the lock screen, only some are up |
| 10 | R6 | A contact set to `Ring only` vibrates |
| 11 | 53 | A second `Incoming call` banner drops over the full-screen incoming call and hides the caller's name |
| 12 | 41 | Do Not Disturb: a suppressed caller still wakes a locked phone (unchanged, listed as a choice in BACKLOG.md) |

Fixed since the previous run: web `tel:` links now offer Smart Dialer (51), the conference picture is a person (61), and the Speaker button is greyed out when there is only one output.

## What was tested

- Debug APK built 07:29:11 from commit `20cc530`, copied to the scratchpad first, installed once at 07:30:02 with `adb install -r`. SHA-256 on the phone `12df56821ce8...`. Line numbers below are for `20cc530`.
- The project moved on during the run (HEAD `050db1a` at the end, APK on disk rebuilt 08:39). **Later builds were not installed or tested.**
- App data from the earlier install was kept (no uninstall, no `pm clear`, no Gradle tasks). No source, Gradle or git change.
- Evidence file names below are in `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\manual-tel\shots` (`.png`) and `...\manual-tel\logs` (`.log`, `.txt`). A reboot of the computer or a cleanup can clear that folder.
- Test contacts added with `adb`: Alice 555-0101, Bob 555-0102 (starred), Carol 555-0103, Dan 555-0104, Erin +1 415-555-0105.

## New checks

### Install, first run and setup

| # | Check | Steps | Expected | Actual | Result | Evidence |
|---|---|---|---|---|---|---|
| S1 | Install over the old app | `adb install -r`, compare hash | Installs; same file | Success, hash matches | PASS | `package-before.txt` |
| S2 | No role, no permissions: Home | Move dialer role to system dialer, revoke 7 permissions, open app | Says what is missing; no data | `Paused: Recents and contacts` with Allow permission; empty list | PASS | `006-no-role-home` |
| S3 | No role: keypad | Type 555-0134, tap Call | No call; fix buttons | Both paused cards, Call greyed; Telecom has no call | PASS | `008-no-role-keypad-typed`, `012-no-role-call` |
| S4 | Permission denied | Allow permission, deny both dialogs twice, tap again | App settings open once Android stops asking | Call log and contacts dialogs; third tap opened App info | PASS | `013-perm-dialog`, `015-third-tap` |
| S5 | Setup status page | Settings, Setup status; Cancel the role dialog, then accept | Live status; role and permissions come back | `Not the default`/`Not allowed` became `Done`/`Allowed`; grant flags as before | PASS | `009-no-role-setup`, `016-role-dialog`, `017-after-role` |
| S6 | First-run questions | As dialer: revoke notifications, deny full-screen app op, start; restart | Each asked once | Notification dialog, then full-screen explanation, its button opened the setting; neither asked again. `Skip, just make calls` opens Home | PASS | `019-first-ask`, `020-fullscreen-explain`, `021-fsi-settings`, `022-second-start` |
| S7 | First start of a clean install | Needs empty app data | Setup from nothing | Not possible without uninstall or `pm clear` | BLOCKED: test rule | |

### Real data

| # | Check | Steps | Expected | Actual | Result | Evidence |
|---|---|---|---|---|---|---|
| D1 | Real call log | Open Home | Phone's call history | Earlier real calls listed; new calls appear | PASS | `002-home` |
| D2 | Contacts | Add 5 contacts; Home, search `Dan`, contact page | They appear without restart | Favorite Bob, names in history, search 1 of 5, contact page | PASS | `023-home-after-contacts`, `028-search-dan`, `026-contact-page` |
| D3 | No sample data on real pages | Scrolled Home, Messages and 14 settings pages, searching for sample names | None | No hit | PASS | `sweep.txt` |
| D4 | Sample preview is marked | Messages, `See a sample`, Exit | Marked; exit returns to real data | `Sample data`, `Sample preview`, `Exit preview`; exit returned | PASS | `029-sample-preview` |
| D5 | Blocked and spam calls in history | Home, All and Spam filters | Marked | Rows read `Blocked`; listed numbers `Likely spam`; listed contact not labelled | PASS | `h01-spam-filter`, `h02-history-0111` |

### Blocking and screening

| # | Check | Steps | Expected | Actual | Result | Evidence |
|---|---|---|---|---|---|---|
| B1 | Blocked number | Block 555-0120; ring | Rejected, silent, in history | Screening `Reject`; no ring, vibration or notification; log type blocked | PASS | `b02-blocked-number` |
| B2 | Unblock | Unblock 555-0120; ring | Rings | Rang | PASS | `b11-unblocked-number` |
| B3 | Prefix rule and its preview | Prefix 555013, then 555014, Block; ring 555-0141 | Preview matches history; blocked | Preview `32` equals the 32 incoming, missed and declined rows; 555-0141 and -0143 blocked | PASS | `034-prefix-preview`, `b03-prefix-rule` |
| B4 | Not in contacts: Silence | Add rule; ring unknown, then contact | Unknown silent, contact rings | Unknown: banner only. Contact: rang. Rule delete works (no confirmation) | PASS | `b05-notincontacts-silence`, `b06-silence-contact` |
| B5 | Repeat caller: Allow, moved up | Add, `Move up`, force-stop, ring 555-0163 twice | Order kept; first silent, second rings | As expected | PASS | `040-reordered`, `041-rules-persisted`, `b08-repeat-first`, `b09-repeat-second` |
| B6 | First rule decides | 555-0142 twice, prefix above repeat | Blocked both times | Both blocked | PASS | `b10-prefix-over-repeat-2` |
| B7 | Contacts are never blocked | Contact 555-0101 blocked by number and on spam list | Rings | `Allow ... contact exists` both times; no spam label | PASS | `b04-blocked-contact`, `s03-spam-listed-contact` |
| B8 | Spam list import | Push CSV (4 numbers, 1 repeat, 1 bad row); Offline data, Spam list | Imported with counts | `4 numbers, 1 row skipped` | PASS | `044-spam-imported` |
| B9 | Block likely spam (on by default) | Ring 555-0110 and 415-555-0112 (listed as +1) | Blocked | Both blocked | PASS | `s01-spam-blocked`, `s02-spam-intl-form` |
| B10 | Spam warning on call screen | Block off, warn on; ring 555-0111; open call screen | Warning with source | `Likely spam, listed in sd-test-spam.csv` and warning picture. The banner has no warning | PASS | `s05-spam-callscreen`, `s04b-spam-shade` |
| B11 | Call screening role | Tap the notice on blocking page, accept; ring blocked and contact | Role held, rules apply | Role held, notice gone, block and contact allow work | PASS | `047-screening-role-dialog`, `r01-role-held-prefix-block`, `r02-role-held-contact` |
| B12 | Block hidden numbers | Needs a hidden caller | Blocked | No way used here to simulate one | BLOCKED: simulator | |
| B13 | Screen, Take message, Reply | Tap on ringing screen (Screen and Reply tapped) | Say they are off; call unaffected | `Not enabled yet` | PASS | `s06-screen-tap`, `t-reply-tap` |

### Ringing, ring modes and Do Not Disturb

| # | Check | Steps | Expected | Actual | Result | Evidence |
|---|---|---|---|---|---|---|
| R1 | Chosen ringtone plays | Dan: ringtone Andromeda; ring | Andromeda on the ringtone stream | App logs `SoundRefused` and releases its player; Android plays the **default** ringtone from a notification. `SoundRefused` appeared 54 times, on every attempt seen | FAIL | `m04-dan-custom` |
| R2 | Every call that should sound does | Normal mode, ring volume 5; check every call; 4 calls 14 s apart | A ringtone each time | 8 of 50 had none. In the series, calls 3 and 4 were silent (vibration only) | FAIL | `m10-series-3`, `m10-series-4`, `silent-calls.log`, `full-before-reboot.log` |
| R3 | Ring volume controls calls | Notification volume 0, ring volume 5; ring | Rings | No audio player started at all | FAIL | `v1-notif-zero`, `v01-notif-volume-zero` |
| R4 | Contact `Silent` | Carol; ring | No sound or vibration | Neither | PASS | `m01-carol-silent` |
| R5 | Contact `Vibrate only` | Bob; ring | Vibration only | Vibration only | PASS | `m02-bob-vibrate` |
| R6 | Contact `Ring only` | Alice; ring | Sound, no vibration | Vibrated; in this try there was no sound either | FAIL | `m03-alice-ringonly` |
| R7 | Contact vibration | Dan: Heartbeat; ring | That pattern | `dumpsys vibrator_manager`: 110/110/110/550 ms from `dev.smartdialer`, usage RINGTONE | PASS | `m04-dan-custom` |
| R8 | Choices are kept | Force-stop, reopen | Same | `4 changed`, same values | PASS | `057-sounds-persisted` |
| R9 | Volume key silences | Locked, ringing, volume down | Quiet, still ringing | Vibration and ringtone stopped; `SILENCE`; still ringing; ring volume unchanged | PASS | `full-before-reboot.log` 08:59:38 |
| R10 | Phone on silent | Ringer silent; unknown and contact | Nothing | Nothing; banner shown | PASS | `q01-silent-mode-unlisted`, `q02-silent-mode-contact` |
| R11 | Phone on vibrate | Ringer vibrate; unknown and `Ring only` contact | Vibration, no sound | As expected (vibrate mode overrides the person's choice by design) | PASS | `q03-vibrate-mode-unlisted`, `q04-vibrate-mode-ringonly` |
| R12 | Do Not Disturb priority, caller not allowed | New number | Quiet | `DND suppressed`; nothing | PASS | `d01-dnd-first` |
| R13 | Do Not Disturb total silence | `set_dnd none`; new number | Quiet | Nothing | PASS | `d10-dnd-none` |

### Gestures (simulated sensors)

| # | Check | Steps | Expected | Actual | Result | Evidence |
|---|---|---|---|---|---|---|
| G1 | Flip to silence | `adb emu sensor`: face up, ring, face down and covered | Silenced, still ringing | Vibration and ringtone stopped, `SILENCE`, still ringing | PASS | `g01-flip-silence` |
| G2 | Already face down | Face down before ringing, then covered | Not silenced | Kept vibrating | PASS | `g02-already-facedown` |
| G3 | Pocket protection | Covered, locked; swipe both ways; uncover; swipe | Ignored while covered | `Something covers the phone, so touches are ignored`; answered after uncovering | PASS | `g03-pocket-covered`, `g05-pocket-answered` |

### Portraits, names, stability

| # | Check | Steps | Expected | Actual | Result | Evidence |
|---|---|---|---|---|---|---|
| P1 | Add a portrait | Pushed test image, photo picker, Alice | Saved | Preview and framing shown | PASS | `072-portrait-added` |
| P2 | Portrait on a locked incoming call | Ring 555-0101 | Picture full screen with name | Picture full screen, `Alice`. The banner fault is row 53 | PASS | `p02-portrait-locked-12s` |
| P3 | Portrait caller, phone in use | Ring while on launcher (full-screen option off) | Banner | Banner | PASS | `p03-portrait-unlocked` |
| N1 | Contact name on call screen | Ring Dan, answer | Name | `Dan Testman` | PASS | `n01-dan-locked-ringing`, `n02-dan-incall` |
| N2 | Contact name in notifications | Banner, ongoing and missed for contacts | Name | Number only (`555-0104`, `555-0101`) | FAIL | `p03-portrait-unlocked`, `c25b-shade`, `s04b-spam-shade` |
| L1 | Crashes and ANRs | Crash buffer, full logcat (before and after the reboot), exit reasons, dropbox | None | No crash or ANR; exits are force-stops, user requests, permission changes | PASS | `crash-before-reboot.log`, `full-before-reboot.log`, `full-after-reboot.log`, `exit-info.log` |
| X1 | No call is answered by itself | Locked, asleep, DND priority, ring 555-0182, touch nothing | Keeps ringing | Answered after 7 s by the app (`ICA.aC(ds)`), 0.4 s after a screen dump attached. No adb input was sent. About 12 later locked rings, 6 trying to repeat it, did not | FAIL | `d08-dnd-locked-first` (log and screenshot), `repro-5550184.log` |

## Repeated checks

Numbers are those of the previous run.

| # | Check | Steps | Expected | Actual | Result | Evidence |
|---|---|---|---|---|---|---|
| 1 | Banner, phone in use | Launcher and app open; ring | Banner with Decline and Answer | As expected | PASS | `b01-unlisted-baseline`, `r1-banner-over-app` |
| 2 | Banner Answer | Tap Answer | Active, call screen | As expected | PASS | `r2-after-banner-answer` |
| 3 | Banner Decline | Tap Decline | Rejected, nothing left | `REQUEST_REJECT`; no missed notification | PASS | `r3b-after-decline` |
| 4 | Locked, screen off | Sleep, ring | Wakes, full screen | As expected | PASS | `n01-dan-locked-ringing` |
| 5 | Locked, screen on | Ring | Full screen | As expected | PASS | `r5-locked-awake` |
| 6 | No lock, screen off | Ring | Wakes, full screen | As expected | PASS | `r6-nolock-screenoff` |
| 7 | Swipe to answer | Short drag, full swipe, locked and unlocked | Only the full swipe answers | As expected (short drag tried locked) | PASS | `g05-pocket-answered`, `r7-unlocked-fullscreen` |
| 8 | Swipe to decline | Locked and unlocked | Rejected | Both | PASS | `full-before-reboot.log` 08:29 to 08:31 |
| 9 | Mute and unmute | Tap twice | Microphone follows | `dumpsys audio` mic mute true then false | PASS | `c20-muted` |
| 10 | Keypad tones | 1 2 3 * 0 # | Six tones | 6 START and 6 STOP DTMF; `123*0#` | PASS | `c21-keypad` |
| 11 | Speaker off and on | Tap Speaker | Output changes | Only a speaker exists; button greyed | BLOCKED: one output | `c22-speaker` |
| 12 | Audio output list | Keypad | Current output ticked | Speaker, ticked | PASS | `c21-keypad` |
| 13 | Hold and resume, repeated | 10 requests on one call | Alternates | All 10 followed; no drop | PASS (app) | `c23-hold` |
| 14 | Second call, screen in front | Ring during a call | `1 other call` | As expected | PASS | `t14-second-incoming` |
| 15 | Second call away from app, decline | Banner Decline | First unaffected | As expected | PASS | `t15b-after-decline` |
| 16 | Answer second call | Swipe or banner | First held, second active | 11 of 15; 4 times the modem dropped the call on the request | PASS (app) | `t16-two-calls`, `t16-drop.log` |
| 17 | Swap | 3 times | Calls change places | 3 of 3 | PASS | `t17-swap3` |
| 18 | Merge | 9 tries | One conference | 6 of 9; 3 times the modem returned no calls | PASS (app) | `t18-merged` |
| 19 | Conference keypad, hold, resume | Keypad, Hold, Hold | All act | Keypad and hold worked. Resume sent `REQUEST_UNHOLD`, then the modem ended both (`REMOTE`); not retried | BLOCKED: simulator | `t19b-conf-hold`, `t19-conf-drop.log` |
| 20 | One party leaves conference | `gsm cancel` one, 3 times | Screen follows modem | Modem reported no calls | BLOCKED: simulator ends both | `t20-conf-one-left` |
| 21 | Keypad with two calls | Keypad, 5 | Tones on front call | As expected | PASS | `t21-two-keypad` |
| 22 | `Muted - Unmute` with two calls | KEYCODE_MUTE | Button appears | Telecom mute not changed by the key | BLOCKED: no way to mute here | `t16d-banner-answer2` |
| 23 | End with two calls | End call | Front ends, held returns | As expected | PASS | `t23-after-end-front` |
| 24 | End a conference | End call | All disconnected | Both `LOCAL`, notifications gone | PASS | `t24-after-end` |
| 25 | Return to the call | Notification body, in-app button, Back, status chip | Each works | All; chip shows Hang Up pop-up | PASS | `c25c-return-from-notification`, `c25e-after-return`, `c25g-chip-tapped` |
| 26 | Hang up from notification | Tap Hang Up | Ends | `LOCAL`, notification gone | PASS | `c26-after-notification-hangup` |
| 27 | Caller hangs up | Unlocked and locked | Screen and notification close | Both | PASS | `r27-after-remote-end`, `c27-locked-after-remote` |
| 28 | One missed caller | Miss 555-0196 | Number, `Missed call`, Call back | As expected | PASS | `m28-missed-shade` |
| 29 | Two callers with own counts | Miss 0195, 0196, 0195 | 0195 shows 2 | **0195 shows `Missed call`**, dated at the first miss; log has 2 unseen rows | FAIL | `m30-expanded`, `m29-shedding.log` |
| 30 | Tap notification body | Tap 0196 | Keypad filled; only it seen | As expected | PASS | `m30-after-body-tap` |
| 31 | Call back | Tap on 0155 (4 missed) | Real call; seen | Dialing; its missed rows `new=0` | PASS | `m31-callback-dialing` |
| 32 | Swipe away, unlocked | Swipe 0167 | Only it seen | As expected | PASS | `m32-after` |
| 33 | Swipe away, locked | One caller; then a group of 20 | All come back silently, unseen | One caller returned (`missed_calls_again`, unseen). **After swiping the group of 20, only 12 were up; the rows stayed unseen** | FAIL | `m33d`, `m33-after-swipe2`, `m33-locked-swipe.log` |
| 34 | After reboot | 2 unseen, `adb reboot` | Return | Both returned | PASS | `dumpsys notification` after boot (output not saved) |
| 35 | Notifications revoked, unlocked | Ring, answer, miss | Screen opens; call usable | Opened and answered; no missed notification | PASS | `n35-revoked-unlocked` |
| 36 | Revoked, locked | Ring, swipe decline | Full screen | As expected | PASS | `n36-revoked-locked-dan` |
| 37 | Permission restored | Grant, ring, miss | Banner and missed return | Both, including a call missed meanwhile | PASS | `n37-restored-banner` |
| 38 | Incoming channel off | Role away, switch off, role back, ring | Screen opens itself | Opened | PASS | `n38-channel-off`, `n38-channel-off-ringing` |
| 39 | Channel restored | Role away, switch on, role back | Banner | Importance 4, banner | PASS | `n39-banner` |
| 40 | Do Not Disturb priority, phone in use | New number, again; starred contact | First quiet, allowed ones ring | First quiet. **Repeat callers (5 tries, one also starred) silent: no sound or vibration** although Telecom says `DND not suppressed` | FAIL | `d02-dnd-repeat`, `d04-dnd-repeat-new-2`, `d05-dnd-starred` |
| 41 | DND, locked, suppressed caller | New number, asleep | Stays dark | Woke, full-screen call | FAIL | `d08-dnd-locked-first` |
| 42 | DND, locked, repeat caller | Ring again | Full screen and ringer | **Full screen, no ringer, no vibration** | FAIL | `d09-dnd-locked-repeat` |
| 43 | Keypad Call | 555-0134, Call | Calling, Hold off | As expected | PASS | `c43-dialing` |
| 44 | Far end answers | `gsm accept` | Timer | Modem sent no state change | BLOCKED: simulator | `c55-dialing` |
| 45 | End after answer, from app | End call | Ends | `REQUEST_DISCONNECT` | PASS | `full-before-reboot.log` 08:49:57 |
| 46 | End after answer, far end | `gsm cancel` | Back to empty keypad | As expected | PASS | `c46-after-far-end` |
| 47 | Long-press 1 calls voicemail | Hold 1 | Voicemail called | Not tried: the previous run found a number outside 555-01xx (not re-read) | BLOCKED: test rule | |
| 48 | Long-press 1, phone permission off | Revoke, hold 1, grant | Explains, no call | `Not called. The phone permission is off`; flags restored | PASS | `c48-longpress-no-permission` |
| 49 | Long-press 1 with digits | 555, hold 1 | No call | `5551` | PASS | `c49-longpress-digits` |
| 50 | `tel:` dial request | Plain and formatted | Keypad filled | 5550134, +14155550155 | PASS | `c50-dial`, `c50b-dial-formatted` |
| 51 | `tel:` link in web page | Tap link in WebView tester | Smart Dialer keypad | Android chooser offers it; `Just once` filled keypad; no call | PASS | `c51d-after-link`, `c51e-keypad-filled` |
| 52 | Layout: banner | Light and dark | No clipping or overlap | No fault | PASS | `sheet-light`, `sheet-dark` |
| 53 | Layout: incoming full screen | Light and dark | No clipping or overlap | **Ringer's `Incoming call` banner covers the top, hiding the name** (clears later) | FAIL | `p01-portrait-locked`, `n01-dan-locked-ringing` |
| 54 | Layout: second incoming | Both | No fault | No fault | PASS | `L-dark-03-second-incoming`, `t18b-incoming` |
| 55 | Layout: calling | Both | No fault | No fault | PASS | `sheet-light`, `sheet-dark` |
| 56 | Layout: in call | Both | No fault | No fault | PASS | same |
| 57 | Layout: muted | Both | No fault | No fault | PASS | same |
| 58 | Layout: in-call keypad | Both | No fault | No fault | PASS | same |
| 59 | Layout: on hold | Both | No fault | No fault | PASS | same |
| 60 | Layout: two calls | Both | No fault | No fault | PASS | same |
| 61 | Layout: conference | Both | Group or unnamed picture | Unnamed person | PASS | `t18-merged`, `L-dark-10-conference` |

## Failures: logs and likely causes

Causes come from reading the code; no fix was built or tried.

### R1, R2, R3, R6, 53: the ringtone is handed to a notification

```text
07:48:15.172 requestAudioFocus() from uid 1000 (telecom) USAGE_NOTIFICATION_RINGTONE flags=0x4
07:48:15.566 requestAudioFocus() from uid 10157 (dev.smartdialer) USAGE_NOTIFICATION_RINGTONE
07:48:15.579 W SmartDialerRinging: Ringing: SoundRefused
07:48:16.012 new player uid 10121 (systemui) usage=USAGE_NOTIFICATION
```

- Telecom holds locked ringtone focus, so the app's request is refused every time.
- `feature/sound/.../device/AndroidPlayback.kt:85-87` reports `Refused`; `ring/AppRinger.kt:230-231` then **stops the app's own player** if the backup notification was posted.
- The player itself works despite the refusal: with notifications revoked (no backup possible) it showed `state:started ... mutedState:none` (`n35-revoked-unlocked`, `n36-revoked-locked-dan`).
- The backup (`device/AndroidRingBackups.kt:53-70`) posts the default ringtone on a high-importance channel. So the choice is lost (R1), Android plays it on the notification stream (R3), it often does not play it at all (R2; probably Android's limits on repeated notifications, not proven), and its banner covers the call screen (53).
- `ring/AppRinger.kt:253` vibrates whenever the backup is used, ignoring `Ring only` (R6).

### 40, 42: allowed callers are silent under Do Not Disturb

```text
08:09:09.891 DND_PRE_CHECK_COMPLETED, false
08:09:09.924 Ringer: ... shouldRingForContact=true          (no app player, no vibration)
dumpsys audio while ringing:  mode (internal) = NORMAL   mode (external) = SILENT
settings global mode_ringer = 2
```

Likely cause: in priority mode this phone reports the external ringer mode as Silent. `AndroidPlayback.kt:145-146` reads that value and `ring/RingPlan.kt:43` then returns no sound and no vibration, even when `AppRinger.kt:146-151` has just found the caller allowed. The previous run, with Android ringing, let a repeat caller through. Do Not Disturb was set with `cmd notification set_dnd priority`; the quick-settings switch was not tried. Emergency callbacks go through the same line, `RingPlan.kt:43` (not tested).

### N2: numbers instead of names

`phone/CallNotifications.kt:249-254` builds the caller name from the number only, and `phone/MissedCalls.kt:206-209` titles the missed notification the same way. Neither looks in the contacts.

### 29, 33: missed-call notifications are dropped or stale

```text
E NotificationService: Package enqueue rate is 5.06. Shedding 0|dev.smartdialer|10|5550188
W NotificationManager: Shedding notify (update) ... tag=5550190 ... rate limit (5.0) exceeded
```

`phone/MissedCalls.kt:178-181` re-posts up to 20 callers (`:38`) at once on every broadcast, oldest first, so the newest comes last. Locked swipes re-post one per caller in the same burst. Android drops posts over 5 per second. No log line named the caller of row 29, so that link is likely, not proven. After a `Clear all`, 32 older unseen missed rows had no notification (partly the limit of 20).

### 41: locked phone wakes under Do Not Disturb

Same as the previous run: `phone/CallAlerts.kt:96-104` opens the screen for any locked or sleeping phone. BACKLOG.md records this as chosen.

### X1: unprompted answer

```text
08:11:08.567 TC@48: SET_RINGING
08:11:15.553 uiautomator dump starts (the test's own screen reader)
08:11:15.937 CallSequencingController: answerCall ... ICA.aC(ds)
08:11:15.949 TC@48: REQUEST_ACCEPT
```

The request came from this app's call service. No notification action or adb key or tap preceded it. Possible, unproven: the answer handle's accessibility click or Enter key (`feature/calls/.../ui/SwipeToAnswer.kt:138-150`), or someone touching the emulator window. Needs a log line on each answer path before it can be judged.

## Smaller observations (not counted)

- The `Spam` history filter lists blocked calls of any reason and leaves out a listed number that rang (`HomeState.kt:31`).
- The ringing banner gives no spam warning; only the call screen does.
- The call-screening notice sits above the page title and Back button.
- `Return to call` still covers the search field (`MainActivity.kt:127`).
- `Reply` on a ringing call is not enabled, yet Settings offers `Text replies, For declining a call`.
- One swipe on a second incoming call (08:36:59) did nothing; a later one answered.
- Missed notifications pile up (26 at once). Android also limits notifications per app.

## Not tested

Real hardware, audio by ear, two SIMs, PIN lock, hidden or verified numbers, any emergency path; country rules, time-of-day schedules, `Screen` and `Take message` rule actions; screening role without the dialer role; caller-name lists; `For everyone` ring settings, `Start quiet, get louder`, built-in and added sound files, a ringtone set in Android contacts; Do Not Disturb alarms-only; Single tap answering and other in-call layouts; GIF or video portraits and portraits during a call.

## Phone state afterwards

No call. App on Home, Smart Dialer as dialer, call screening role removed (none before), swipe lock off, dark mode off, Do Not Disturb off, ringer normal, ring and notification volume 5, permissions and their flags as before, channel importances as before, sensors at rest values. The phone was rebooted once.

Changed and restored: dialer role (several times), permissions, full-screen app op, lock, ringer mode, Do Not Disturb, notification volume, night mode, incoming channel, sensors. In the app: block rules, blocked numbers, `Block likely spam`, per-contact sounds and the portrait.

Left behind:

- The five test contacts, and call log entries from this run. Missed calls up to 08:56 were marked read with `adb` for row 33, and others by dismissing notifications.
- The imported spam list `sd-test-spam.csv` (no remove control was found): 555-0110, -0111 and 415-555-0112 stay listed and are blocked.
- `/sdcard/Download/sd-test-spam.csv` and `/sdcard/Pictures/sd-test-portrait.png`.
- The app now records that its two setup questions were asked.
- During the run a test script by mistake loaded an older scratchpad file also named `probe.py` (about 08:16 to 08:19). It restarted the app and tapped rows on sample preview pages until stopped. The call log showed no call from it.

## Retest at 3b65942

Run 2026-12-01, about 10:40 to 11:21, on `emulator-5584` (AVD `OnePlus_15`, Android 17, API 37). APK `main` at `3b65942`, installed 10:41:29 with `adb install -r`, SHA-256 on the phone `b08c805aeefa...` (same as the file). No build, no uninstall, no `pm clear`, no Gradle task, no source change, no commit. Only 555-01xx numbers. Line numbers are for `3b65942`.

**18 PASS, 2 FAIL, 1 BLOCKED** (21 checks).

- **Android 17 audio hardening: ringing was reliable in every hardened case tried.** No ring was muted by hardening.
- **The app's own ringer can still be silently muted, by Do Not Disturb** (failures 40 and 42, still open). The player starts, Android mutes it, and the app takes it for ringing.
- 64 of 64 sampled calls that should have sounded outside Do Not Disturb had a sound.
- 39 locked rings with nothing tapped: none was answered. The only `REQUEST_ACCEPT` in the saved per-call logs is a banner `Answer` tapped on purpose (11:10:11).

Evidence is in `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\retest\logs` (`.txt` samples, `.log` logcat per call) and `...\retest\shots` (`.png`). The driver is `...\retest\scripts\rt.py`. A reboot of the computer or a cleanup can clear that folder.

### Audio hardening

`cmd audio set-enable-hardening throw` does nothing on this image: it exits 0 and `dumpsys audio` keeps `mHardeningOverride=0` (so does any unknown subcommand). The command that works is `cmd audio set-hardening throw` (`mHardeningOverride=3`). It was used here. Before: 0. Restored with `cmd audio clear-hardening`. The reboot also resets it, so it was set again afterwards.

Evidence for the 8 rings under `throw`:

- Logcat for the app's ringtone tracks: `AF::AfPlaybackCommon: creating track with enforcement level 2 reason NONE shouldHarden 1`. No `AudioHardening` line. `## Hardening enforcement` in `dumpsys audio` stayed empty.
- `dumpsys audio`: player of uid 10157, `state:started`, `usage=USAGE_NOTIFICATION_RINGTONE`, `mutedState:none`, `deviceIds:[2]` (speaker); `event:muted updated source:none` through a 29 s ring.
- `dumpsys media.audio_flinger`: track active, `PortMuted false`, `InternalMute false`.
- App ops: `CONTROL_AUDIO` used and allowed in states `top`, `fgsvc` and `fg`.

Limits: level 2 also appears with the override cleared (`h10`), so it does not show what `throw` changed natively. Nothing was made to be muted by hardening as a control. Sound was not heard by ear, and no real phone was used.

| # | Check (hardening `throw`) | Actual | Result | Evidence |
|---|---|---|---|---|
| H1 | Banner, unlocked, another app in front; warm, then after `am kill` | Unmuted ringtone and vibration | PASS | `h01-cold-banner` (process warm despite the name), `h02-cold-unlocked` |
| H2 | Locked: after `am kill`, and a 29 s ring | Unmuted to the end | PASS | `h03-cold-locked`, `h04-warm-locked-long` |
| H3 | Notifications revoked: unlocked and locked (cold) | Unmuted; granted again, same flags | PASS | `h05-revoked-unlocked`, `h06-revoked-locked` |
| H4 | After `adb reboot`: locked, then banner after `am kill` | Unmuted | PASS | `h07-after-boot-locked`, `h09-boot-cold-banner` |
| H5 | Control: a ring that hardening does mute | Not produced | BLOCKED: no safe way tried | |

### Earlier failures and new checks

| # | Check | Actual | Result | Evidence |
|---|---|---|---|---|
| R2 | A ringtone on every call | 64 of 64, including 12 back to back unlocked and 24 locked | PASS | `u-summary`, `x-summary` |
| 40 | DND priority, phone in use: repeat and starred callers | First caller quiet (right). **Repeat (2) and starred callers: player muted, no vibration** | FAIL | `d02-unl-repeat`, `d03-unl-starred`, `d05-unl-repeat2` |
| 42 | The same, locked | Screen opens. **Muted, no vibration** (repeat 2, starred 1) | FAIL | `d07-lck-repeat`, `d08-lck-starred`, `d10-lck-repeat2` |
| R3 | Notification volume 0, ring volume 5 | Rings and vibrates, locked and unlocked | PASS | `v11` to `v13` |
| X1 | No call is answered by itself | 39 locked rings, 24 in one series with a screen reader dump during 12: none answered | PASS (not seen; cause was never proven) | `x-summary`, `x-*.log` |
| R1 | Chosen ringtone with notifications on | Dan on Andromeda: Vorbis, 3000 ms (the length of `ANDROMEDA.ogg`), locked and unlocked; others the 3800 ms `Chime` | PASS | `m01-dan-locked`, `m02-dan-unl`, `dumpsys media.metrics` |
| N2 | Names in notifications | Banner (also cold, `+1 415-555-0105`), locked, ongoing and missed show the name | PASS | `n01-erin-cold-banner`, `n02-alice-banner`, `n03-alice-incall` |
| 29 | Missed count per caller | 0197, 0198, 0197: `2 missed calls` and `Missed call`; no shedding | PASS | `m29.log`, `m29-shade` |
| 33 | Swipe 20 missed notifications, locked | Twice: 20 cancelled, 20 posted again; unseen rows unchanged (85, then 86); no shedding | PASS | `m33-events.log`, `m33-2-events.log` |
| R6 | Contact `Ring only` | Sound, no vibration, locked and unlocked | PASS | `r01-alice-unl`, `r02-alice-locked` |
| 53 | Second banner over the incoming screen | None; channel `sound_backup_ringtone` is deleted | PASS | `x-09`, `m01-dan-locked-name` |
| T1 | `Ring through silent` (Carol), DND off | Silent, vibrate and ring volume 0: alarm-usage sound and vibration. Others: silent stays quiet, vibrate only vibrates | PASS | `t01` to `t06`, `t08` |
| A1 | `Reply` on a locked ringing screen | Four texts and `Back to the call`; a text rejected the call and an SMS to 5550193 is in the sent box. Delivery cannot be checked | PASS (app) | `c20-reply-choices` |
| A2 | `Add call` | Keypad opened; first call held, second dialing. `End call` ended the front call; the virtual modem then dropped the held one (`REMOTE`) | PASS (app) | `c05-two-calls`, `c-addcall.log` |
| A3 | `Note` during a call | Typed text stays on closing and reopening; one row saved in `notes`, timed at the call | PASS | `c02-note-typed` |
| S1 | Blocked-spam notification | 555-0110, -0111: silent, `1 spam call blocked`, then `2 spam calls blocked`, low importance; tap opens `Spam and blocking` | PASS | `k01-spam1`, `k03-shade`, `k04-blocking-page` |

### Failures 40 and 42: commands, log and likely cause

```text
adb -s emulator-5584 shell cmd notification set_dnd priority
netsim gsm call 5550182      # first time: quiet, as it should be
netsim gsm cancel 5550182
netsim gsm call 5550182      # repeat caller
adb -s emulator-5584 shell dumpsys audio
adb -s emulator-5584 shell dumpsys vibrator_manager
adb -s emulator-5584 shell dumpsys appops
netsim gsm cancel 5550182
netsim gsm call 5550102      # starred contact
netsim gsm cancel 5550102
# locked: adb -s emulator-5584 shell "locksettings set-disabled false; input keyevent KEYCODE_SLEEP", then the same calls
adb -s emulator-5584 shell cmd notification set_dnd off
```

`netsim` is `%LOCALAPPDATA%\Android\Sdk\emulators\latest\bin\netsim.exe`.

```text
Telecom: DND not suppressed
player piid:679 uid 10157 usage=USAGE_NOTIFICATION_RINGTONE state:started mutedState:opPlayAudio
11:00:29.876 | ignored_app_ops | usage: RINGTONE | dev.smartdialer
Zen Audio Restriction Mode:
  op: PLAY_AUDIO, usage: USAGE_NOTIFICATION_RINGTONE: mode: ignore,
      exceptions: [com.android.systemui, com.android.dialer, com.android.server.telecom, android]
  op: VIBRATE, usage: USAGE_NOTIFICATION_RINGTONE: the same
```

The earlier cause is fixed: the app now reads the ringer switch correctly and starts both. What stops them:

- Under this priority mode Android ignores sound and vibration of ringtone usage from every package but the four listed. Being the default dialer does not add `dev.smartdialer`.
- `feature/sound/.../device/AndroidPlayback.kt:22` (used at `:94`) plays with `USAGE_NOTIFICATION_RINGTONE`; `:147` vibrates with `USAGE_RINGTONE`.
- `ring/RingPlan.kt:58` gives an allowed caller that ordinary plan. `Ring through silent` does not help (`:55`, only for a silent switch or volume 0): Carol, as a repeat caller, was muted too (`t07-dnd-carol-first`).
- `ring/AppRinger.kt:238` and `:244-248` only ask `isPlaying`. A muted player is playing, so no fallback runs and no problem is reported.
- `android/app/.../ringing/AppRinging.kt:318` and `:327` (the last-resort ringer) use the same usages, so it should be muted too (not exercised).

Untested ideas: for a caller Android lets through under DND, use alarm usage (works only where DND allows alarms), or have a system process play the ringtone. Not tried: DND that allows calls from everyone, the quick-settings switch, a real phone (its exception list may differ).

### Smaller observations (not counted)

- Row 41 is unchanged (listed as a choice): a caller Do Not Disturb suppresses still wakes a locked phone (`d06`, `d09`).
- Sound usually started within 0.7 s of `SET_RINGING`, but took 1.4 to 3.6 s in six sampled calls (locked, newly started, or first after the install). Worst: 3.6 s, cold with notifications revoked, while the call screen was drawing (`Skipped 94 frames`). Likely, not proven: the ringer starts on the main thread (`AppRinger.kt:127`).
- The contact's call history page did not show the new note.
- `cmd media_session volume --stream 5 --set 0` left the volume at 5; `cmd audio set-volume 5 0` was used (`v01` to `v03` therefore ran at 5).
- No crash, ANR or Smart Dialer warning in the saved logs; the crash buffer was empty. The 256 KB logcat buffer rotates, so only the per-call logs are complete.

### Phone state after the retest

No call. App on Home, build `3b65942` left installed, Smart Dialer as dialer, no call screening role (as before), screen lock disabled, Do Not Disturb off, ringer normal, ring and notification volume 5, alarm volume 6 (not changed), hardening override 0, notification permission granted with its earlier flags, all contact sounds `Same as everyone`. Rebooted once (10:47).

Changed and restored: hardening override, screen lock, Do Not Disturb, ringer mode, ring and notification volume, `POST_NOTIFICATIONS`, sounds for Alice, Carol and Dan.

Left behind: call log entries from this run; 86 unseen missed calls and their notifications (earlier runs included); one sent SMS to 5550193; the note `Retest note 3b65942` on Alice's 11:10 call; the `calls_blocked_spam` channel.

## Retest at 2c049b0

Run 2026-12-01 from about 12:10, on `emulator-5584` (AVD `OnePlus_15`, Android 17, API 37). Debug APK built from `main` at `2c049b0` with `tools\gradle.ps1 --offline assembleDebug assembleDebugAndroidTest`, installed 12:09:44 with `adb install -r`, SHA-256 on the phone `5186dcfadae1...` (same as the file). No uninstall of the app, no `pm clear`, no Gradle device task, no app source change (two test files were fixed, see [device-tests.md](device-tests.md)), no commit. Only 555-01xx numbers were rung or called by hand; the instrumented Telecom tests used invented `+1 202-555-01xx` ones. Line numbers are for `2c049b0`.

Evidence is in `C:\Users\mreca\AppData\Local\Temp\claude\5eadf6a26782eae5\e8256dbf-c5c2-4cd6-9561-409f13a880b1\scratchpad\a947\logs` (`.txt` samples, `.log` logcat per call, `matrix-*.jsonl`) and `...\a947\shots`; the drivers are in `...\a947\scripts` (`drv.py`, `dnd.py`, `judge.py`, `loud.py`, `gaps.py`, `timing.py`). A reboot of the computer or a cleanup can clear that folder.

**77 PASS, 6 FAIL, 1 BLOCKED** (84 checks: Do Not Disturb 62 and 3; new features 15, 3 and 1).

Failures, most severe first:

| Rank | Check | Failure |
|---|---|---|
| 1 | E1 | Every call is treated as a possible emergency callback: recording and captions are refused on ordinary calls |
| 2 | E2 | A contact set to `Silent` rings and vibrates (same cause) |
| 3 | N1 | The bottom navigation bar shows only `Home`: Keypad and Messages cannot be opened from it |
| 4 | 40, 42 | Do Not Disturb with alarms off: some allowed calls close together are silent and still |
| 5 | 40, 42 | The same path with notification volume 0 is silent (vibration only) |
| 6 | 40, 42 | The same path follows the notification volume, so it can be much louder than the ring volume |

### Failures 40 and 42: callers Do Not Disturb lets through

**62 PASS, 3 FAIL** (65 checks). Fixed where alarms are allowed (the default) or where every caller and repeat callers may get through. **Still failing in some conditions when alarms are off**, on the path where Android rings from the app's notification.

Judged from `dumpsys audio` (a started player and its `mutedState`), `dumpsys vibrator_manager` (the current vibration and its owner) and the track gain in `dumpsys media.audio_flinger`. Nothing was heard by ear and no real phone was used.

Matrix, 54 of 54 as [telecom.md](../planning/telecom.md) says: three policies, unlocked and locked, ringer ring, vibrate and silent, and three callers (a new number, the same number again, starred Bob). Ring and notification volume 5, alarm volume 6.

| Policy (priority Do Not Disturb) | New number | Repeat and starred: ringer ring | Ringer vibrate | Ringer silent |
|---|---|---|---|---|
| P1: alarms on, starred and repeat callers | Nothing | App player, usage ALARM, `mutedState:none`, -8.7 dB; app vibration ALARM | App vibration ALARM, no sound | Nothing |
| P2: alarms off, starred and repeat callers | Nothing | `systemui` player, usage NOTIFICATION, `mutedState:none`; vibration by `android`, NOTIFICATION | Vibration only | Nothing |
| P3: alarms off, anyone and repeat callers | As for repeat | App player, usage NOTIFICATION_RINGTONE, `mutedState:none`; app vibration RINGTONE | Vibration only | Nothing |

| Check | Actual | Result | Evidence |
|---|---|---|---|
| Alarm path no louder than the ring volume (ring/alarm 5/6, 2/7, 1/7, 7/7, 7/1) | Track gain equals the ringtone's at the same ring volume (-8.7, -22, -26, 0 dB); with alarm 1 it is quieter (-30 dB) | PASS (5) | `ref-r1`, `ref-r2`, `ref-r7`, `L1` to `L4` |
| Blocked caller: spam-listed 555-0110, twice, alarms off | `DND suppressed`; no player, no vibration | PASS | `B1`, `B2` |
| Fallback does not cover the incoming screen | Channel importance 3, no second banner; locked, `CallActivity` stays in front | PASS | `P2-*.png` |
| Fallback ends with the ringing | Volume down and hang-up remove the sound, vibration and notification; so did answering by headset key | PASS | `aftersilence.py` output |
| **Fallback no louder than the ring volume** | **It plays on the notification volume.** Ring 2, notification 7: 0 dB (a ringtone at ring 2 is -22 dB). Ring 1, notification 7: -10 dB (ringtone -26 dB) | FAIL | `L5`, `L8` |
| **Fallback heard with notification volume 0, ring volume 5** | **No player at all**, vibration only; the app reports no problem | FAIL | `L7-system-r5-n0` |
| **Fallback heard and felt on calls close together** | **Android's notification cooldown** plays the first at -8.7 dB, later ones mostly 10 dB lower, and **some with no sound and no vibration** although the notification is posted (4 of 12 rings in these two series, each 7 to 10 s after the ring before began, 2 to 5 s after its hang-up). With cooldown off, 6 of 6 rang at full level | FAIL | `gaps.py`, `aftersilence.py` outputs |

Likely causes (read from the code, no fix tried):

- `feature/sound/.../device/AndroidSystemRing.kt:82-85` gives the channel the ringtone's audio attributes, but Android plays this notification as usage NOTIFICATION. So it follows the notification volume and the notification vibration setting (inferred from the player's usage and stream, `ST=5`).
- `AndroidSystemRing.kt:61-72` returns true once posted and `ring/AppRinger.kt:199-201` reports a problem only when it returns false, so a silent post goes unnoticed.
- The cooldown is Android's (`settings system notification_cooldown_enabled`, unset, so on). It was set to 0 for one control series and deleted again.
- The fallback also uses the default ringtone, not the person's (as designed).

```powershell
. .\tools\android-env.ps1
$netsim = "$env:ANDROID_HOME\emulators\latest\bin\netsim.exe"
# Turn off "Alarms" first: Settings, Modes, Do Not Disturb, Alarms & other interruptions.
adb -s emulator-5584 shell "cmd audio set-volume 2 2; cmd audio set-volume 5 7; cmd notification set_dnd priority"
& $netsim gsm call 5550183; & $netsim gsm cancel 5550183      # new caller: quiet
& $netsim gsm call 5550183                                    # repeat caller: rings on the notification volume
adb -s emulator-5584 shell "dumpsys audio | grep state:started; dumpsys media.audio_flinger | grep ' yes '"
& $netsim gsm cancel 5550183
adb -s emulator-5584 shell cmd audio set-volume 5 0           # then call again: vibration only
# Cooldown: with volume 5, call, cancel, wait 3 s and call again, a few times in a row.
adb -s emulator-5584 shell "cmd audio set-volume 2 5; cmd audio set-volume 5 5; cmd notification set_dnd off"
```

### Time from call to sound

Ten calls from starred Bob under the default priority mode (alarm path). Calls 1, 2, 6 and 7 followed `am kill`. "Call" is the device time just before `netsim gsm call` was started, so it includes the simulator.

| Calls | Phone | From the call to the sound (s) | From `SET_RINGING` (s) |
|---|---|---|---|
| 1 to 5 | In use | 2.01, 1.09, 0.97, 2.42, 1.10 | 0.30, 0.35, 0.40, 0.76, 0.31 |
| 6 to 10 | Locked and asleep | 4.67, **9.36**, 1.41, 1.17, 1.01 | 3.59, **6.65**, 0.88, 0.73, 0.61 |

Median 1.29 s from the call, 0.68 s from `SET_RINGING`. The slow ones are a locked, newly started app: in call 7 vibration began 2.5 s after `SET_RINGING` and the sound 4 s later, while the app logged `Skipped 227 frames`. Likely, not proven: the player's start waits for the busy main thread (`device/AndroidPlayback.kt:102` and `:113`). Six more locked cold calls took 1.6 to 2.6 s from `SET_RINGING`, with Do Not Disturb on or off alike (not counted above).

### New features by hand

| # | Check | Actual | Result | Evidence |
|---|---|---|---|---|
| W1 | Favorites widget placed from the widget list | Shows Bob, the only favorite | PASS | `w07` |
| W2 | Tap Bob in it | Call to 555-0102 starts, call screen opens | PASS | `w11` |
| W3 | Recent calls widget placed | Shows the history; new calls appear without a restart | PASS | `w08` |
| W4 | Tap an entry in it (555-0156) | Call starts | PASS | `w16` |
| K1 | Speed dial: hold unset key 2, choose Bob; open the list | Picker opens; list shows Bob on key 2; `Remove` clears it | PASS | `w19` |
| K2 | Hold key 2 | Call to Bob starts | PASS | `w20` |
| B1 | `Export everything` through the system picker, to Downloads | `The file was written.`; 65,899 bytes starting `SDEXPORT`, no test name or number in plain text | PASS | `w24` to `w26` |
| B2 | Remove the speed dial, then `Import a backup`, merge, through the picker | `The backup was merged.`; speed dial back; call history count unchanged | PASS | `w27` to `w29` |
| V1 | Contacts, `Export contacts (vCard)`, picker | `contacts.vcf` with 5 cards, names and numbers right | PASS | `w30` |
| C1 | `Captions` on a call: on and off | Panel opens, says why it cannot be used and that nothing is kept; closes again | PASS | `w13` |
| C2 | Captions writing words | Not reachable: every call is refused (E1); also no speech model imported and no call sound on the virtual modem | BLOCKED | |
| P1 | Photo portrait (photo picker), ring Alice locked and unlocked | Full screen picture with name, both | PASS | `PT-alice-*` |
| P2 | Typography portrait `Poster`, ring Dan locked and unlocked | Full screen lettering with name, both | PASS | `PT-dan-*` |
| H1 | Settings, Hearing and speech | TTY: supported; real-time text: no support reported | PASS | `w21` |
| H2 | Its two rows that open Android screens | Phone app `TTY mode` (Off, not changed) and Android `Accessibility` open; Back returns | PASS | `w22` |
| D1 | Note typed during a call, then `Discard call record` on its notes | Asks and lists what goes; `Keep` keeps; `Discard` removes the note (search finds nothing); call history unchanged (422 rows) | PASS | `w39` to `w42` |
| E1 | Any call: dialing, answered and ringing, contact and unknown | `Not recording. Emergency calls and callbacks are never recorded` on every one (555-0101, -0102, -0104, -0156); captions the same | FAIL | `w12`, `w15`, `PT-*` |
| E2 | Contact Carol set to `Silent`; ring 555-0103 | Ringtone unmuted and vibration, both from the app | FAIL | `E1-silent-carol` |
| N1 | Home and keypad pages, phone in portrait | Only `Home` in the bar, filling its whole width; Keypad and Messages are gone. They were there at `3b65942` (`retest\shots\c07-home.png`). The keypad was opened with a dial request instead | FAIL | `w17`, `w18` |

#### E1 and E2: commands and cause

```powershell
. .\tools\android-env.ps1
$netsim = "$env:ANDROID_HOME\emulators\latest\bin\netsim.exe"
& $netsim gsm call 5550156
adb -s emulator-5584 shell input keyevent KEYCODE_HEADSETHOOK    # answer, then open the call screen
& $netsim gsm cancel 5550156
# In the app: Carol's contact page, Sound and vibration, Silent.
& $netsim gsm call 5550103
adb -s emulator-5584 shell "dumpsys audio | grep state:started; dumpsys vibrator_manager | grep -A14 CurrentVibration"
& $netsim gsm cancel 5550103                                      # afterwards set Carol back to Same as everyone
```

Cause, from the code:

- `app/src/main/kotlin/dev/smartdialer/phone/LiveCall.kt:113-123`: line 118 reads `emergency.standing` before the call's first decision is stored on line 120. With no decision, `phone/StickyEmergency.kt:19-20` answers `Possible` and keeps that for the rest of the call. `LiveCalls.add` (`LiveCalls.kt:116-118`) makes this the first thing done to every call.
- Came with `90e195a`, so `3b65942` had it too; `Silent` was not tried again there. `CallEmergencyStateTest.kt` tests `StickyEmergency` alone, not this order.
- What follows from it: recording and captions refused (`recording/LiveRecording.kt:773`, `:806`); `Silent` and requests to ring silently overridden (`feature/sound/.../ring/RingPlan.kt:61-69`); the Do Not Disturb hold never applies (`phone/CallAlerts.kt:37-38`), which is probably why row 41 still wakes a locked phone. Rules that silence a call and the assistant were not tried.

#### N1: cause

Likely, not proven by a fix: `app/src/main/kotlin/dev/smartdialer/AppShell.kt:227` gives the bar `Modifier.fillMaxWidth()` (added in `a36c5ab`). That minimum width reaches each item, so the first fills the bar and the others are pushed off screen: `uiautomator dump` shows one selected item at `[0,2580][1272,2772]`. `HingeShellTest` sees the same oversized item (see [device-tests.md](device-tests.md)).

```powershell
adb -s emulator-5584 shell am start -n dev.smartdialer/.MainActivity
adb -s emulator-5584 shell "uiautomator dump /sdcard/ui.xml; grep -o 'selected=.true.[^>]*' /sdcard/ui.xml"
```

### Smaller observations (not counted)

- A caller Do Not Disturb suppresses still wakes a locked phone (row 41; see E1).
- The note taken during an outgoing call was found by search, but the contact's call history showed `No recording` and no way to open it.
- The widget list previews both widgets as an empty card with the description only.
- Not tried: backup `Replace` (it would overwrite the saved data), vCard import, widgets after a permission is taken away or while locked.

### Phone state after this run

No call. Home screen, with the app's build `2c049b0` left installed (data kept, first install time unchanged), Smart Dialer as dialer, no call screening role (as before), screen lock disabled, Do Not Disturb off with its earlier choices (alarms and media on, starred and repeat callers; Android's report of the policy now also lists the older flags `SCREEN_OFF` and `SCREEN_ON`, which it did not before, though the saved rule's visual effects read the same), ringer normal, ring and notification volume 5, alarm volume 6, notification cooldown unset, log buffer back to 256 KB, app permissions as before, five test contacts as before, all contact sounds `Same as everyone`, no portrait saved, no speed dial, no home-screen widget. Not rebooted. The instrumented tests ran in between; see [device-tests.md](device-tests.md).

Changed and restored: Do Not Disturb and its alarm and caller choices, ringer mode, the three volumes, screen lock, notification cooldown, log buffer size, Carol's sound, Alice's and Dan's portraits, speed dial key 2, the two widgets.

Left behind: call log entries and missed-call notifications from this run (including three `+1 202-555-015x` rows from the Telecom tests); `smart-dialer-backup` (encrypted with the test passphrase in `core/storage/src/test/.../StorageTest.kt:33`) and `contacts.vcf` in `/sdcard/Download`. The note typed for D1 was discarded.
