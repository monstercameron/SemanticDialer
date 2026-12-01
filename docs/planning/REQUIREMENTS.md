# Requirements and test matrix

Snapshot: 2026-12-01, about 04:07. Sources: BUILD-LIST.md, PLAN.md, DECISIONS.md (overrides the
mockup), PRIORITIES.md, data/priorities.csv, FEATURES.md, `mockup/src/`, `android/`.
Nothing was built, run or installed for this document. Statements about tests and phones come from
reading files. "Virtual phone checked" is what BUILD-LIST.md reports.

Code was changing while this was written. Real call screens, saved data, the new
recording notice and an Australia rule were committed during the review (up to `8482e09`) and
**are counted**. Recheck states after the next passing build.

## 1. How to read this

**State**

| State | Meaning |
|---|---|
| done | Works for real in the app. Listed test gaps can remain |
| partial | Some of it works on real calls or the device, or its core logic exists with unit tests |
| preview | Screens or logic on sample data or simulated status only |
| none | No working code (a dead or "Not enabled yet" button counts as none) |

**Where it can be verified** (a feature lists every level it needs)

| Code | Place |
|---|---|
| PC | Unit test on the computer (JVM) |
| VP | Virtual phone (instrumented test or manual) |
| RP | Only a real phone shows it |
| HW | Needs a car or watch |

**Tests**: U = unit, I = integration (instrumented, on VP unless marked RP), M = manual steps.
Criteria marked `*` are **my proposal**; no source states them, so confirm them.

**Paths**: `app/`, `core/`, `feature/` are under `android/`, shortened to file names after the module.

## 2. Recording consent (your latest change)

A spoken notice, then recording if the person stays on the line. No manual yes. DECISIONS.md,
PLAN.md, BUILD-LIST.md and the code now say this.

| ID | Requirement | Test | Seen in code |
|---|---|---|---|
| R1 | No audio or transcript is saved until the notice has finished with the call still up; hold or playback failure does not count as finished | PC, RP | Preview only: a 4 s timer stands in (`NOTICE_PREVIEW_MILLIS`) |
| R2 | A call that ends during the notice leaves nothing recorded | PC, RP | RecordingNoticeTest |
| R3 | Choices: no notice (every side one-party only), notice then record, do not record. The notice cannot be turned off elsewhere | PC | LocationConsentPolicy.kt, LocationConsentPolicyTest |
| R4 | Strictest of your place, number guess and a region you set. Disputed counts as everyone; unknown or unreadable data never loosens | PC | Partly; see F124 bug and X05 |
| R5 | If the phone cannot speak the notice, recording that needs it stays off with the reason; screening and Take a Message pause | PC, RP | `canSpeakNotice` **defaults to true**; must be false for real calls until a test passes* |
| R6 | The assistant's opening carries the notice, even in one-party places. "Do not record": screening rings normally, Take a Message asks for a text or callback | PC, RP | ScreeningPage.kt (sample) |
| R7 | The Record button during the notice cancels it; pressing again starts over | PC | RecordingNoticeTest |
| R8 | A changed region, place or participant (merge, added call, swap) requires a new notice* | PC, RP | Region and place only; participants not handled |
| R9 | A never-record place wins over everything | PC | LocationConsentPolicyTest |
| R10 | The record says the notice was given, when, and that they stayed; never that they agreed | PC, VP | Sample records |
| R11 | No recording, even with a notice, when Australia is involved on any side; no setting overrides it (DECISIONS) | PC, RP | `RECORDING_OFF_COUNTRIES`, LocationConsentPolicyTest |

Not legal advice: whether staying on the line is enough in each region is not checked.

## 3. Matrix

Pri: M must, N nice, - unrated (in scope because it is drawn, in the build list or in a PLAN phase).

| ID | Feature | Pri | Step | State | Verify |
|---|---|---|---|---|---|
| F001 | Recents / call history | M | B3 | preview | PC VP RP |
| F002 | History grouping, filters, search | - | B3 | preview | PC VP |
| F003 | Keypad dialing | M | B1 | preview | PC VP RP |
| F004 | T9 contact search | M | B3 | preview | PC VP |
| F005 | Favorites | - | B3 | preview | PC VP |
| F006 | Speed dial | - | B3 | none | PC VP RP |
| F007 | Contacts: list, create, edit | - | later | none | PC VP |
| F010 | Dual-SIM choice | - | B3 | preview | PC RP |
| F011 | Hold, call waiting, swap | - | B1 | partial | PC VP RP |
| F012 | Conference merge | - | B1 | partial | PC RP |
| F013 | Audio routing | - | B1 | partial | PC VP RP HW |
| F014 | Video calling | - | none | none | RP |
| F016 | Quick-reply SMS on decline | - | B1 | preview | PC VP RP |
| F018 | Typed notes | N | B14 | preview | PC VP |
| F030 | Full-screen caller portrait | M | B5 | preview | PC VP RP |
| F031 | Photo, GIF, video themes | M | B5 | preview | PC VP RP |
| F032 | Swipe to answer | - | B1 | partial | VP RP |
| F033 | Flip to silence | M | B4 | preview | PC VP RP |
| F034 | Pocket protection | - | B4 | preview | PC RP |
| F050 | Caller names from imported list | N | B21 | preview | PC VP |
| F052 | Reverse lookup (offline) | N | B21 | preview | PC VP |
| F053 | Spam warning | M | B9 | preview | PC VP |
| F054 | Verified caller | - | B9 | partial | PC RP |
| F055 | STIR/SHAKEN indicator | - | B9 | partial | PC RP |
| F057 | Offline spam database | - | B9 | preview | PC VP |
| F060 | Manual blocklist | - | B8 | preview | PC VP RP |
| F061 | Block unknown / hidden | - | B8 | preview | PC VP RP |
| F062 | Automatic spam blocking | M | B9 | preview | PC VP RP |
| F063 | Prefix and country rules | M | B8 | preview | PC VP |
| F065 | Schedules, repeat callers | M | B8 | preview | PC VP |
| F070 | Automatic screening | M | B17 | preview | PC RP |
| F071 | Manual screening | M | B16 | preview | PC RP |
| F072 | Live screening transcript | M | B16 | preview | PC RP |
| F073 | Take a message | M | B15 | preview | PC RP |
| F074 | Custom greetings | M | B15 | preview | PC VP RP |
| F079 | Manual recording | M | B12 | preview | PC RP |
| F080 | Automatic recording rules | M | B12 | preview | PC RP |
| F081 | Live transcription | M | B13 | preview | PC RP |
| F082 | Transcripts of recordings | M | B13 | preview | PC VP RP |
| F083 | Summaries, next steps | M | B14 | preview | PC RP |
| F085 | Translation | N | B23 | none | undesigned |
| F086 | Type-to-speak | N | B18 | preview | PC RP |
| F090 | Visual voicemail | N | B22 | none | RP |
| F091 | Voicemail transcription | N | B22 | none | PC RP |
| F102 | No internet permission | M | A | done | PC |
| F103 | No ads | - | all | done | PC |
| F104 | Open source (MIT) | - | all | done | PC |
| F110 | Appearance / Material You | - | B4 | partial | PC VP RP |
| F111 | Dark mode | - | B4 | done | PC VP |
| F113 | Watch | M | B20 | none | HW |
| F114 | Android Auto | M | B20 | none | HW |
| F115 | Accessibility | - | all | partial | VP RP |
| F120 | Own ringtones | M | B6 | preview | PC VP RP |
| F121 | Per-person ringing | M | B6 | preview | PC VP RP |
| F122 | Vibration melodies | M | B7 | preview | PC RP |
| F123 | Place tags | M | B10 | preview | PC VP RP |
| F124 | Location recording rules | M | B12 | partial | PC VP RP |
| X01 | Default phone app and setup | M* | B1 | partial | VP RP |
| X02 | Real call screen | M* | B1 | partial | PC VP RP |
| X03 | Call notifications | M* | B1 | none | VP RP |
| X04 | Emergency call safety | M* | B1 | none | PC VP RP |
| X05 | Saved data on the phone | - | A/B | partial | PC VP |
| X06 | Export and import file | - | B11 B19 | preview | PC VP RP |
| X07 | Import models and lists | - | B9 B13 | preview | PC VP RP |
| X08 | Capability checks, pause, feature switches | - | B2 | preview | PC RP |
| X09 | UI foundation and adaptive layout | - | A1-A9 | partial | PC VP RP |
| X10 | Sample and real data separation | - | B | partial | PC VP |

X rows have no FEATURES.md number. `M*` = a must-have feature cannot work without it.

**Counts (67):** done 4, partial 14, preview 39, none 10.

## 4. Shared test setup (T0, needed before most I tests)

- Existing JVM tests (not run here): SchemeTest 2, ConsentTest 9, RecordingNoticeTest 6,
  CallTextTest 8, ToneSenderTest 3, StorageTest 15 (with fakes). No `androidTest` folder anywhere;
  `gradle/libs.versions.toml` has JUnit only.
- Needed: AndroidX test runner and Compose UI test (downloads need your approval); a seeded virtual
  phone (contacts, call log); `tools/fake-call.ps1` for incoming calls; fakes for call, clock, sensor,
  audio, speech and file access so rules run on the PC.
- Manual runs record phone, Android version, build, date and pass/fail per step.
- Never call emergency numbers. Keep the stock dialer installed.

## 5. Core calling

### F001 Recents / call history (preview)
- Accept: real call log, newest first, grouped by day, with type, time, count, SIM; updates within 2 s of a call ending*; deleting asks first; a saved record keeps its own number, name and length.
- Now: `feature/everyday` Home.kt, History.kt, `SampleData.recents`; delete is saved (`core/ui` People.kt). No call-log access.
- U: grouping, counts, day boundaries, hidden numbers. I: seeded log is shown; delete removes rows. M: make, miss and reject calls; compare with stock app.
- Needs: READ/WRITE_CALL_LOG, X01.

### F002 History grouping, filters, search (preview)
- Accept: type and place filters combine; a removed place or tagging off shows all; per-person history shows recordings and messages inline; empty state.
- Now: Home.kt `TypeFilters`, place chips; History.kt.
- U: filter combinations. I: UI test over seeded data. M: each filter, rotate, fold.
- Needs: F001, F123.

### F003 Keypad dialing (preview)
- Accept: Call places a real call; long-press 0 gives `+`; digits, `*`, `#`, long numbers work; `tel:` links prefill and never auto-call; keypad is reached from other apps' dial requests.
- Now: Keypad.kt shows "Preview only. No call is placed." and opens the sample in-call page, even when default phone app. `MainActivity.openKeypad` prefills dial requests.
- U: `tel:` parsing (pauses, extensions, junk). I: intent prefill; `placeCall` invoked. M (RP): call a second phone by Wi-Fi and cellular.
- Needs: CALL_PHONE, X01, X04.

### F004 T9 contact search (preview)
- Accept: typed digits match the start of any name word or part of a number, accents ignored; best matches first*; under 100 ms with 2,000 contacts*; name search page too.
- Now: `feature/everyday` Matching.kt (real logic, sample contacts, 3 shown), Search.kt. Latin letters only; no tests.
- U: matching, accents, hyphens, country code, non-Latin names. I: against seeded contacts. M: type partial names.
- Needs: READ_CONTACTS.

### F005 Favorites (preview)
- Accept: star toggles and survives restart; shown as scrolling row (grid option); same as Android's starred contacts*.
- Now: Contact.kt toggle, `PeopleStore.favorites` override keyed by name.
- U: layout choice, override. I: star in system Contacts appears. M: toggle both ways.
- Needs: READ/WRITE_CONTACTS.

### F006 Speed dial (none)
- Accept: assign a number to keys 2-9; long press calls it; edit and clear; 1 reaches voicemail*.
- Now: nothing (only long-press 0; key 1 shows a voicemail icon that does nothing). No mockup design.
- U: assignment store. I: long press places call. M (RP): call through a key.
- Needs: F003, a design decision, X05.

### F007 Contacts: list, create, edit (none)
- Accept: A-Z list of real contacts; New contact and Edit open an editor (system editor is enough*) and changes appear.
- Now: Contacts.kt and Contact.kt list sample people; New, Edit say "Not enabled yet". Email is invented.
- U: sectioning. I: editor intent and refresh. M: add, edit, delete.
- Needs: contacts permission. Priority unconfirmed (PLAN calls extras "later"). F008, F009 are not included.

### F010 Dual-SIM choice (preview)
- Accept: choose SIM per call and a per-person default; chooser appears when Android asks; SIM name shown.
- Now: Contact.kt dialog "SIM 1/2", saved. Real screen says it cannot show a SIM choice (`CallActivity.status`).
- U: default selection, missing SIM. I: fake two phone accounts. M (RP, two SIMs or eSIM): incoming and outgoing on each.
- Needs: READ_PHONE_STATE, two active SIMs.

### F011 Hold, call waiting, swap (partial)
- Accept: hold/resume reflects the real state; disabled when unsupported; second incoming call can be answered or declined; swap works; ending one keeps the other; a muted microphone can be unmuted from every layout.
- Now: `app/phone` RealCallScreen.kt, LiveCalls.kt, CallText.kt (hold, swap, several calls). Untested on any phone; hold was unreliable on the VP with the earlier screen (BUILD-LIST).
- U: CallTextTest covers front call and swap; add button enablement. I: fake InCallService calls. M (RP): two real callers, locked and unlocked.
- Needs: X02, carrier call waiting.

### F012 Conference merge (partial)
- Accept: Merge shown only when Android allows; members listed; ending works; splitting if the carrier allows*.
- Now: RealCallScreen.kt `Several` merges and lists members; no split on real calls. Untested.
- U: merge enablement, members. I: fake conference. M (RP + two other phones).
- Needs: F011, carrier support, R8.

### F013 Audio routing (partial)
- Accept: shows only available outputs and the current one; earpiece, speaker, wired, Bluetooth switch; mute; keypad tones reach the far end and always stop.
- Now: mute, speaker, route list and tones (LiveCalls.kt, ToneSender.kt, `CallKeypadScreen`). Untested on any phone; Bluetooth shown without device name.
- U: CallTextTest routes, ToneSenderTest. I: fake audio state. M (RP): wired, Bluetooth headset, car; menu system tones.
- Needs: X02; device names may need BLUETOOTH_CONNECT.

### F014 Video calling (none)
- Accept: undefined. A button that starts a carrier video call, or remove it*.
- Now: Video button "Not enabled yet" (Contact.kt; also in mockup). Not in the build list.
- Tests: decide first. Needs: carrier support, your decision.

### F016 Quick-reply SMS on decline (preview)
- Accept: Reply offers editable messages; sends the chosen one and declines; disabled for hidden numbers.
- Now: preview "Reply" only declines; on real calls it says "Not enabled yet" (LiveCallScreens.kt).
- U: eligibility. I: reject-with-message on fake call. M (RP): receive the text.
- Needs: X02; check whether `Call.reject` with a message avoids SEND_SMS.

## 6. Incoming call, portraits, gestures

### F030 Full-screen caller portrait (preview)
- Accept: saved portrait shows on real incoming calls, locked and unlocked, framed per screen shape (phone, Fold closed/open); falls back to typography; full-screen-while-in-use switch (else banner); optional during-call backdrop; call buttons identical for contacts.
- Now: `feature/portraits` editor and gallery, `core/ui` PortraitArt.kt, IncomingPages.kt; only Typography and Preset types; saved.
- U: card defaults, crop math. I: card chosen by caller number; screenshot per size. M (RP): call from the person, locked/unlocked.
- Needs: X02, X03, F004-style number matching, USE_FULL_SCREEN_INTENT.

### F031 Photo, GIF and video themes (preview)
- Accept: pick a file, copy into app storage, frame (drag, zoom), video picks start moment and loops; plays without delaying the ringing screen*; video sound option replaces ringtone and obeys silent/DND; "use as contact picture"; reduced motion shows a still; missing file falls back.
- Now: file button disabled ("not available yet", PortraitEditor.kt). The video-sound and use-as-contact-picture switches exist only in the mockup.
- U: framing transforms, import validation, size limits. I: import each type; delete original. M (RP): each type on a locked ring.
- Needs: B3; system file picker; platform GIF decoder; a video player (Media3 or platform); WRITE_CONTACTS for contact picture.

### F032 Swipe to answer (partial)
- Accept: swipe right answers, left declines, short drag snaps back; Single tap option applies to real calls; TalkBack actions.
- Now: designed control used for real calls (`IncomingCallScreen`, saved `answerStyle`). Untested on any phone.
- U: threshold. I: Compose gesture test, both styles. M (RP): answer locked; pocket touches.
- Needs: X02.

### F033 Flip to silence (preview)
- Accept: turning face down while ringing silences sound and vibration within 1 s*; call keeps ringing; works locked and screen off; no trigger if already face down at start*; off switch.
- Now: switch saved (DataPages.kt Gestures); no sensor code.
- U: orientation state machine with recorded samples. I: virtual sensor events. M (RP): flip on table, in pocket, locked.
- Needs: F120 (app owns ringing) or `silenceRinger`; accelerometer.

### F034 Pocket protection (preview)
- Accept: while proximity is covered on a ringing screen, answer/decline ignore touch; hardware keys still work; off switch.
- Now: switch only.
- U: gating logic. I: fake sensor. M (RP): in pocket.
- Needs: X02, proximity sensor.

## 7. Identification and blocking

Shared engine: one pure decision function (call, contacts, rules, lists, clock) behind a
`CallScreeningService`; no code exists yet.

### F050 Caller names from imported list (preview)
- Accept: unknown caller in the list shows name and source; contacts win; offline.
- Now: "Caller names" import is simulated (`feature/settings` DataPages.kt).
- U: lookup, precedence. I: import then fake call. M: import your file.
- Needs: X07, number normalization, a data source and its terms.

### F052 Reverse lookup, offline (preview)
- Accept: entering or opening a number shows the list match or "not found". UI not designed beyond caller names.
- Now: nothing beyond the F050 simulation. U: lookup. I: search flow. M: known and unknown numbers.
- Needs: F050; drop if it adds nothing*.

### F053 Spam warning (preview)
- Accept: listed numbers labelled "Likely spam" on ringing screen and history; switch; contacts never labelled.
- Now: switch saved (BlockingPages.kt); sample "Likely spam" row.
- U: match, contact exemption. I: fake listed call. M: import, then call.
- Needs: F057.

### F054 Verified caller and F055 STIR/SHAKEN (partial, partial)
- Accept: show passed or failed as Android reports it; show nothing when not checked; never invent a business name. Both share one indicator.
- Now: `verificationText` in CallText.kt, shown on real incoming calls; preview text is static. No effect on rules yet.
- U: CallTextTest. I: fake call details if possible, else RP. M (RP): a verified call on your carrier.
- Needs: carrier support.

### F057 Offline spam database (preview)
- Accept: import a file; show count, source, date; bad rows counted and skipped; re-import replaces atomically; lookup under 100 ms at 100,000 rows*.
- Now: simulated import, "41,200 numbers" is invented.
- U: parser, hostile files, lookup. I: large import, kill midway. M: import real list.
- Needs: file picker, data source terms, X05.

### F060 Manual blocklist (preview)
- Accept: block from contact, history, message and settings; unblock; blocked call does not ring, appears in history; works screen off and after restart.
- Now: list and unblock, saved. **No way to add a number**: "Block number" only opens the settings page (Contact.kt).
- U: matching formats. I: screening service with fake call. M (RP): block your second phone.
- Needs: X01, BlockedNumberContract or own store.

### F061 Block unknown, hidden, non-contacts (preview)
- Accept: hidden and non-contact options; contacts and emergency callbacks never blocked.
- Now: "Block hidden numbers" switch; non-contacts as a rule type.
- U: presentation types, exemptions. I: fake hidden call. M (RP): withheld-number call.
- Needs: READ_CONTACTS, X04.

### F062 Automatic spam blocking (preview)
- Accept: listed spam is blocked when on; stays in history; silent (no alert); one tap to allow.
- Now: switch saved, default on.
- U: decision. I: fake listed call. M (RP).
- Needs: F057, F060.

### F063 Prefix and country rules (preview)
- Accept: rules checked top to bottom after built-in "Always allow contacts"; reorder, edit, delete; actions Block, Screen, Take message, Silence, Allow; the match count comes from the real log; Screen/Take message fall back with a reason when unavailable.
- Now: BlockingPages.kt editor and reorder, saved (`core/ui` Settings.kt `CallRule`); "would have matched 3" is fixed text.
- U: order, E.164 prefixes, countries sharing codes. I: rule drives fake call. M: add rule, call.
- Needs: F060, number parsing (libphonenumber or own table).

### F065 Schedules and repeat callers (preview)
- Accept: Any, Nights 22:00-07:00, Work 09:00-17:00, Custom with editable hours; time-zone and DST safe; second call within 5 minutes allowed.
- Now: rule time and repeat saved. **Custom has no hours to edit** (`RuleTime`, `CallRule`). Work days undefined.
- U: boundaries, overnight, DST, repeat window. I: injected clock. M: call twice.
- Needs: F063, call log.

## 8. Assistant, recording, notes

All of F070-F086 depend on X08 audio test results. R1-R9 apply. Real call audio cannot be tested on a VP.

### F070 Automatic screening (preview)
- Accept: unknown callers follow Screen / Ask me / Ring (default Ask me); spam follows its own choice; contacts never; take over or hang up at any moment; failure falls back to ringing.
- Now: `feature/settings` AssistantPages.kt, saved; ScreeningPage.kt sample.
- U: policy table, takeover state machine. I: fake call + fake audio. M (RP): unknown number each setting.
- Needs: F071, F073, X08.

### F071 Manual screening (preview)
- Accept: Screen is the first incoming button; notice spoken; reply chips (four plus Report spam) are heard; Answer/Hang up always work; do-not-record rule: says so and rings normally.
- Now: ScreeningPage.kt sample with the new notice; on real calls the button says "Not enabled yet".
- U: stages incl. R2, R5, R6. I: fake speech in/out. M (RP + second phone): each path, hang up mid-notice.
- Needs: F072, speaking into calls, Shizuku, voice model or system voice.

### F072 Live screening transcript (preview)
- Accept: caller words appear within 3 s*; switch hides it; nothing kept before notice ends; "Save screening audio" off by default.
- Now: scripted bubbles. U: line ordering, partial results. I: recorded audio into recognizer. M (RP).
- Needs: capture, streaming speech model (Moonshine), X07.

### F073 Take a message (preview)
- Accept: answers declined calls and missed calls after 25 s (switchable); greeting and notice; hang-up during notice keeps no content; message listed with unread mark, playback, transcript, Call back, Text, Block, Delete; paused with reason if unavailable; rings normally on failure.
- Now: AssistantPages.kt settings; `feature/records` Messages.kt sample list, delete saved, playback simulated.
- U: timing, state machine. I: fake call to stored message. M (RP): miss, decline, hang up early, long silence, maximum length*.
- Needs: F074, F082, speaking and capture, X03. Check carrier voicemail timer does not answer first*.

### F074 Custom greetings (preview)
- Accept: record, play, re-record, or type text; one for everyone plus optional contacts one; the recording notice is added to yours, never replaces it.
- Now: simulated timer and text, saved ("no sound is recorded or played").
- U: which greeting applies. I: record and play a file. M (RP): caller hears it clearly.
- Needs: RECORD_AUDIO, speaking into calls, voice.

### F079 Manual call recording (preview)
- Accept: Record button obeys R1-R9; indicator while recording; stop and resume; both sides audible; file private to the app and playable; survives process death without corruption*; kept until deleted.
- Now: ConsentCard.kt, CallSession.kt (state only). Record on real calls says "Not enabled yet".
- U: state machine. I: fake capture to file. M (RP, each phone): record, listen to both sides, Bluetooth, speaker.
- Needs: Shizuku or other capture (unproven), F124, X05, storage and encryption of audio (undecided).

### F080 Automatic recording rules (preview)
- Accept: unknown numbers, all contacts, selected contacts, per-contact "Always record"; location rules come first; retention default Never.
- Now: RecordingSettings in AssistantPages.kt, saved. Contact "Always record: Off" is a fixed row linking there.
- U: rule precedence table. I: fake call starts per rule. M (RP).
- Needs: F079, F124, F004 matching.

### F081 Live transcription (preview)
- Accept: opens only on tap; speakers labelled; only while recording; falls behind no more than 5 s*; call stays responsive.
- Now: LiveTranscriptPage.kt scripted.
- U: merge of two streams. I: audio files through model. M (RP): 20-minute call, battery and heat.
- Needs: F079, Moonshine runtime (its own library; not sherpa-onnx per models/stt/MANIFEST.md).

### F082 Transcripts of recordings (preview)
- Accept: two-sided transcript after the call; search across notes and transcripts (also from Search); play from any line; correct, highlight, restore original; copy as text; delete removes audio and text; resumes if interrupted*.
- Now: `feature/records` CallNotes*.kt, Recordings.kt, `feature/everyday` Search.kt; clipboard copy is real; playback simulated; edits saved.
- U: search, corrections, export text. I: file to transcript; playback seek. M: long call, search, copy.
- Needs: F079, Parakeet via sherpa-onnx (CC BY 4.0 attribution), X07.

### F083 Summaries and next steps (preview)
- Accept: produced on the phone; labelled; editable, restore original; steps tick, add, "Add to calendar" opens the calendar; notification opens the after-call page; unrecorded call says there is none; failure leaves transcript intact.
- Now: invented summaries (AfterCallPage.kt, CallNotesSections.kt); calendar is a message only.
- U: output parsing, empty and long transcripts. I: model run with time and memory limits; calendar intent. M (RP): judge accuracy on real calls.
- Needs: F082, LiteRT-LM and Gemma file (2.6 GB, untested), X03.

### F086 Type-to-speak (preview)
- Accept: typed line is spoken to the caller, in order, can be stopped; shown in transcript; paused with reason if unavailable.
- Now: LiveTranscriptPage.kt adds lines to the screen.
- U: queue. I: fake injector. M (RP): intelligibility, delay.
- Needs: speaking into calls, voice (Kokoro or system).

### F018 Typed notes (preview)
- Accept: note during and after any real call, autosaved; timed notes on recorded calls; contact note; all searchable; survives restart.
- Now: InCallPages.kt, AfterCallPage.kt, `PeopleStore.notes`, `looseNotes`, saved on sample data. Loose notes are keyed by name, one per person.
- U: save, order, per-call identity. I: restart. M: type during a real call.
- Needs: X02, X05. Does not need recording. The real-call Note button says "Not enabled yet".

### F085 Translation (none)
- Accept: to be designed. No tests yet. Needs: F081, F086, your design decision, models.

### F090 Visual voicemail (none)
- Accept: first prove it works without network access; then list, play, delete; otherwise keep a working "Call voicemail" button.
- Now: dead "Call voicemail" row and empty filter (Messages.kt).
- U: message parsing. I: none until feasibility known. M (RP): carrier voicemail.
- Needs: carrier support. **May conflict with F102.**

### F091 Voicemail transcription (none)
- Accept: transcript on each voicemail, on-device. U/I: as F082 on voicemail audio. M (RP).
- Needs: F090, F082.

## 9. Privacy, appearance, platform

### F102 No internet permission (done)
- Accept: merged manifest of every variant and module lacks INTERNET and every build path fails if it appears.
- Now: `app/build.gradle.kts` `ForbidInternetPermission`; manifest requests no permissions. **Gap: hooked only to `assemble*`; install and bundle tasks may bypass it (not run).**
- U: Gradle test of the task with a bad manifest. I: inspect the APK permissions. M: App info on phone shows no network. Recheck after any library or a watch module.

### F103 No ads (done) and F104 Open source (done)
- Accept: no ad or analytics library; MIT LICENSE; copied code recorded; library and model notices shipped.
- Now: `libs.versions.toml`, LICENSE, REFERENCES.md. No in-app notices yet (needed once models or Apache libraries ship).
- U: dependency allow-list check*. M: review before each new library.

### F110 Appearance (partial) and F111 Dark mode (done)
- Accept: wallpaper colors, seed colors, color styles, CMF second color; System/Light/Dark; favorites row/grid, in-call four/pills, answer style; applied to real call screen; saved.
- Now: `core/designsystem` Theme.kt, ThemeSettings.kt, AppearancePage.kt; PreferenceSettings saves. VP checked (BUILD-LIST A1). CallActivity.kt applies theme, answer style and in-call layout to real calls (untested); system font.
- U: SchemeTest, persistence in StorageTest. I: theme screenshot per mode. M (RP): change wallpaper, restart, call while dark.

### F113 Watch (none)
- Accept: answer and decline from the watch; screen-on-phone button if drawn design is kept; no loss when disconnected.
- Now: mockup concept only; no Android page. First check what Wear OS gives without a watch app.
- U: command mapping. I: virtual watch if this PC supports it (unverified). M (HW).
- Needs: your watch model, X03; a watch app may need Google Play services (check F102).

### F114 Android Auto (none)
- Accept: incoming call appears in car; answer and decline; audio through car.
- Now: mockup concept only. Check default-dialer behaviour before building.
- U: none likely. I: Desktop Head Unit with a real phone. M (HW).
- Needs: X02, F013, a car or head unit.

### F115 Accessibility (partial)
- Accept: TalkBack completes answer, decline, in-call controls, dialing; targets at least 48 dp; usable at 200% text; reduced motion respected; state changes announced.
- Now: semantics present; findings in `docs/planning/a11y-audit.md` (36 dp keys, fixed key height, motion). RTT/TTY: none.
- U: none. I: Compose accessibility checks, font-scale screenshots. M: TalkBack pass (VP, then RP).
- Needs: decision on RTT/TTY.

## 10. Sound and places

### F120 Own ringtones (preview)
- Accept: built-in tones and own audio file (copied in); start offset only; "start quiet"; app plays ringing for real calls, respects silent, vibrate and DND, stops on answer, decline, silence; missing file falls back; never silent by failure.
- Now: `feature/sound` pickers saved; "Add a sound file ... Not available yet"; no audio. System still rings (DialerInCallService.kt).
- U: selection, fade curve. I: playback and ringer modes. M (RP): every ringer mode, headset, Bluetooth, second call.
- Needs: `METADATA_IN_CALL_SERVICE_RINGING`, file picker, X02.

### F121 Per-person ringing (preview)
- Accept: per person tone, vibration, mode (both, ring, vibrate, silent) or same as everyone; "ring through silent" opt-in, off by default; DND always wins.
- Now: ContactSound in SoundPages.kt, `PersonSound`, saved by name. **Ring-through-silent control not drawn or coded.**
- U: effective-setting table. I: fake call per person. M (RP).
- Needs: F120, number matching; contacts `CUSTOM_RINGTONE` interplay.

### F122 Vibration melodies (preview)
- Accept: six built-ins; create by drawing, tapping, or follow-ringtone; edit, delete (users fall back); plays on ring and preview, loops, stops; on/off fallback without strength control.
- Now: Editor.kt (draw and tap work, saved); no vibration; follow ringtone disabled.
- U: pattern to waveform, delete fallback, tap capture. I: vibrator calls with fake. M (RP, each phone): feel each.
- Needs: VIBRATE, F120.

### F123 Place tags (preview)
- Accept: add, edit, delete places (none preloaded); each call tagged with place name, not coordinates; tagging off; state/country found offline; unknown location handled; never-record switch.
- Now: `feature/places`; five sample places; "You are here (simulated)"; no location access.
- U: radius, overlap, unknown. I: mock locations including background. M (RP): move between places, locked.
- Needs: fine and background location, offline boundary data, X05.

### F124 Location recording rules (partial)
- Accept: R3-R5, R8, R9, R11; real current region and full numbering plan; per-region "require everyone"; rules screen with sources and "not legal advice"; saved rule that cannot be read means do not record.
- Now: `core/ui` Places.kt `evaluate`, RegionTable.kt (63 rows: 41 one, 11 all, 5 mixed, 6 unknown), ConsentTest. 15 area codes only; place chosen by hand.
- **Bug seen:** `guessFromNumber` ignores `+` and country code, so a foreign number starting like an area code (for example +503) is guessed as a US one-party state, which can allow recording with no notice. The mockup handles `+`; `regionGuess` in CallText.kt guards only the call-screen label. For the same reason a +61 number is
  "unknown" (notice, then record) instead of Australia (never record).
- U: full table, foreign and malformed numbers, unreadable settings. I: mock location + fake call. M: verify each region entry against current law (PLAN).
- Needs: F123, numbering data, your review.

## 11. Cross-cutting requirements

### X01 Default phone app and setup (partial)
- Accept: app requests the role itself; checklist shows true status of role, permissions, Shizuku, audio test, models; calls work without the assistant; switching back is easy.
- Now: manifest DIAL filters and InCallService; role set by adb only; `SetupPages.kt` status is invented.
- U: status mapping. I: role grant and denial. M (RP): grant, deny, revoke, reboot.

### X02 Real call screen (partial)
- Accept: every call state shown (ringing, dialing, SIM choice, active, held, ending); contact name; over lock screen after cold start; return-to-call; end always reachable; survives rotate and fold; no sample data.
- Now: `app/phone` CallActivity.kt and RealCallScreen.kt with the designed incoming, in-call, keypad and several-call layouts; number only, no SIM chooser. Screen, Take message, Reply, Record, Add call, Type to speak, Note say "Not enabled yet". New screens untested on any phone.
- U: CallTextTest. I: fake InCallService calls. M (RP): 30 calls locked/unlocked/Bluetooth/Wi-Fi with no failure*; PLAN exit is two weeks of daily use.

### X03 Call notifications (none)
- Accept: incoming (full-screen when locked, banner when in use), ongoing with end, missed, new message; spam and summaries silent; correct with permission denied.
- Now: no notification code; service starts the activity directly. Mockup `notifications` page not ported.
- U: which event notifies. I: channel and actions. M (RP): while in another app, locked, DND.
- Needs: POST_NOTIFICATIONS, USE_FULL_SCREEN_INTENT.

### X04 Emergency call safety (none)
- Accept: emergency numbers can always be dialed from the keypad and lock screen; never blocked, screened, recorded-by-prompt or delayed; callbacks bypass rules*.
- Now: no handling. **The keypad cannot place any call, so the app must not be default dialer on a real phone** (BUILD-LIST).
- U: rule exemptions using Android's emergency check on fake numbers. I: dial path with a fake. M: never dial emergency numbers; review plus system emergency dialer reachability only.

### X05 Saved data (partial)
- Accept (DECISIONS Storage): private items AES-GCM with a Keystore key; settings plain; backup off; unreadable rows kept; upgrades never drop; no plaintext in logs or index; lost key reported.
- Now: `core/storage`; BUILD-LIST says part checked on VP. Android backends (`SqliteRows`, `KeystoreCipher`, `JsonFormat`, `PreferenceSettings`) have no tests. Sample data only. People keyed by display name.
- U: StorageTest. I: real Keystore round trip, process kill, upgrade, damaged file, size and speed with 5,000 calls*. M: change, force stop, reopen.
- Also (DECISIONS): if a saved recording rule, place or region cannot be read, recording must stay off. Not implemented as far as seen. An old saved `Ask` choice is now unreadable and falls back to the default.

### X06 Export and import file (preview)
- Accept: one encrypted file with portraits, ringtones, melodies, rules, places, notes, recordings and transcripts (box to leave out); ask merge or replace, merge preselected; wrong passphrase or damaged file changes nothing; second phone restores (B19: recordings too).
- Now: DataPages.kt, "No file was written/read".
- U: format, versioning, merge rules, tamper. I: export, wipe, import. M (two phones).
- Needs: passphrase decision (a Keystore key cannot move), file picker, B5-B10.

### X07 Import models and number lists (preview)
- Accept: pick file; verify type, size, checksum; report space; replace and delete; nothing downloads.
- Now: simulated buttons. Files sit in `models/` on the PC only; none loaded or run (MANIFESTs).
- U: validation. I: import large file, low space. M (RP): speed and memory per model.
- Needs: runtimes (sherpa-onnx, Moonshine, LiteRT-LM); licenses.

### X08 Capability checks, pause, feature switches (preview)
- Accept: per phone, test capture and speaking (B2); each feature has a switch; off shows "Not enabled yet" and a marked sample; unavailable shows reason, fix and ordinary actions; Shizuku banner one line, dismissible until restart; no loudspeaker workaround.
- Now: **no feature switches found**; "Not enabled yet" is a toast in `feature/everyday`; Shizuku and audio test are booleans.
- U: capability state table. I: Shizuku absent, stopped, running. M (RP, each phone): run the audio test and save results.
- Needs: Shizuku, your phones, a second phone to listen.

### X09 UI foundation and adaptive layout (partial)
- Accept: all designed pages reachable; bottom bar, rail, two panes at the right sizes; Home start; three tabs; hinge avoided; back works; state kept on fold.
- Now: `app` AppShell.kt, ShellLayout.kt; VP checked by screen size (A3-A8); hinge estimate untested. No Notifications, Watch or Car pages.
- U: `layoutFor` table, Navigator. I: screenshots per device and font size. M: A9, your look on each device.

### X10 Sample and real separation (partial)
- Accept: sample and real never share a list or database; sample clearly marked; review tools absent from your real build*.
- Now: "Sample data" label, `sample-data.db`. Review tools are not build-gated; keypad opens a sample call even when default dialer; settings file has no sample/real split.
- U: origin rules. I: real page shows no sample name. M: search every page for sample people before real use.

## 12. Not in scope here

Excluded (skipped or not planned): F021, F058, F066, F075, F076, F077, F078, F084, F088, F106, F107.

Numbered, but unrated, undrawn and not in the build list or clearly required, so **no criteria
written; confirm**: F008, F009, F017, F019, F020, F022, F035, F036, F037, F038, F039, F040, F051,
F056, F068, F089, F092, F100, F101, F105, F112, F116, F117; also F064, F067, F087 (inside PLAN phase
ranges but nothing designed). F015 and F059 need a network, which F102 rules out. All have no code
found. PLAN lists widgets and contact extras as "later".

## 13. Cannot be verified without your hardware

| What | Hardware | Features |
|---|---|---|
| Capture and speaking into calls | OnePlus 15, Fold 8, RedMagic 12 Pro, each; second phone | F070-F074, F079-F083, F086, R1, R2, R5, R6, R8, X08 |
| Carrier behaviour | SIM(s) and service | F010-F012, F014, F016, F054, F055, F061, F090, F091 |
| Reliable real calls, lock screen, power saving | Each phone, daily use | F001, F003, F011, F030-F032, F060, F062, X01-X04 |
| Audio outputs | Wired and Bluetooth headset, car | F013, F079, F120 |
| Sensors, vibration, ringer | Each phone | F033, F034, F120-F122 |
| Real location in background | Phone carried between places | F123, F124 |
| Hinge and fold | Galaxy Z Fold 8 | F030, X09 |
| Model speed, memory, battery | Each phone | F081-F083, F086, X07 |
| Watch | Your watch | F113 |
| Car | Car or head unit (head-unit simulator needs a real phone) | F114 |
| Move to another phone | Two phones | X06 |

If only the OnePlus 15 is available, the other phones stay unverified.

## 14. Open questions for you

1. Is staying on the line enough for you everywhere, including disputed, unknown and non-US places? Will you get legal review, or set more regions than Australia to "Do not record"?
2. Is the notice wording final and English only? Should it repeat after a merge or added call (R8)?
3. Which phones, SIMs, carrier (Google Fi unconfirmed), watch and car or head unit do you have? Who can be the test caller?
4. Will you run Shizuku after each restart? If a phone cannot capture or speak, is losing those must-haves there acceptable?
5. Which spam and caller-name files will you use, and are their terms acceptable?
6. Export: passphrase required? What if it is forgotten?
7. Visual voicemail may need network: drop it, or keep only "Call voicemail"?
8. Which of section 12 do you want? Keep Video (F014), reverse lookup (F052), RTT/TTY, a speed dial design?
9. Work-hours rules: which days? What may Custom edit?
10. Recordings: encrypt audio, and any storage limit? If encrypted search is too slow, is a plain private index acceptable (ARCHITECTURE.md)?
11. May the sample database, with anything you typed into it, be discarded when real data starts?
12. Do you accept the model licenses and the 2.6 GB summary model?
