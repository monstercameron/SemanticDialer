# Android Smart Dialer: plan

Draft, 2026-12-01.

## Goal

A dialer that looks and works like Google's Phone app on Pixel, then adds as many of
Pixel's call features as the hardware allows, running on the device where practical.

## Decided

- Personal use only.
- Written from scratch and licensed MIT. Other projects are references; see
  [REFERENCES.md](REFERENCES.md) for what may be copied.
- Every feature drawn in the mockup is in scope.
- Moving between phones, and backup: one encrypted file, exported and imported by hand. It carries
  portraits, ringtones, vibration melodies, blocking and recording rules, places and call notes.
  Contacts stay in Android's own store. Folder syncing may come later using the same format.
  Recordings and full transcripts are included by default, with a box to leave them out.
  Still to design: choosing between replacing and merging on import (proposed).
- When a phone cannot do something (no call audio, no speech into calls, or Shizuku not running),
  the affected features pause, say why and how to fix it, and offer ordinary actions instead. No
  loudspeaker workaround for now; it may be tested later without depending on it.
- Recording that needs consent is announced by the app itself, and staying on the line afterwards is
  taken as acceptance (see [DECISIONS.md](DECISIONS.md)). Nobody taps "agreed" or "declined".

## Order of work

Decided: the whole UI first, then features enabled one at a time. [BUILD-LIST.md](BUILD-LIST.md)
is the order to follow, and [DECISIONS.md](DECISIONS.md) answers the design questions. The phase
sections further down keep the detailed checks for each area; they no longer set the order.

## Assumptions to confirm

- The main phone is a OnePlus 15 (confirmed). Google Fi is taken from earlier research and not confirmed.
- The layouts also target the RedMagic 12 Pro and the Galaxy Z Fold 8 (closed and open).

## Files

| File | Contents |
|---|---|
| [mockup/](mockup/README.md) | Clickable design mockup of every page (Vite and React) |
| [PRIORITIES.md](PRIORITIES.md) | Must-have, nice-to-have and skipped features |
| [BUILD-LIST.md](BUILD-LIST.md) | UI first, then the features to enable, in order |
| [DECISIONS.md](DECISIONS.md) | Design decisions, marked as yours or Claude's |
| [FEATURES.md](FEATURES.md) | Each numbered feature and the apps that have it |
| [APPS.md](APPS.md) | Each app: price, license, status, source |
| [GAPS.md](GAPS.md) | Which open-source apps have each feature planned for phases 1-5 |
| [REFERENCES.md](REFERENCES.md) | Which projects we may copy from and which are for ideas only |
| [data/matrix.csv](data/matrix.csv) | Feature by app grid, for a spreadsheet |
| [data/marks.csv](data/marks.csv) | Source link and note behind every mark |
| `research/` | Raw research data; edit this, then run `python tools/build_inventory.py` |
| [data/priorities.csv](data/priorities.csv) | Priority choices; edit this to change them |

## Step 1: feature inventory (first pass done)

Left to do:

- [x] Rank the top 20 features (see [PRIORITIES.md](PRIORITIES.md)).
- [ ] Rate the remaining features as needed.
- [ ] Re-check weaker evidence (`*`) for the must-have features.
- [ ] Sort the "Other features seen" table into numbered features or drop them.
- [ ] Check features on installed apps where sources were thin (OnePlus, Xiaomi, vivo).

## Phase 0: prove the foundations

- [ ] Run the audio check on the phone and save the output:
      `adb shell dumpsys media.audio_policy | Select-String TELEPHONY`
- [ ] Write a minimal call app of our own and install it, keeping the stock dialer.
- [ ] Test incoming (locked and unlocked), outgoing, Bluetooth, dual SIM and Wi-Fi calling.
- [ ] With Shizuku, test that both sides of a call can be captured.
- [ ] Test whether generated speech reaches the other caller.

Screening, taking messages, recording and transcripts are must-haves, so these audio tests
decide whether the plan works as written.

**Exit:** calls are reliable on each of the three phones, and we know on which ones capture and
speech injection work.

## Phase 1: daily-driver dialer with a Pixel-style UI

Features: F001-F006, F010-F013, F016, F030-F034, F102-F104, F110, F111, F115, F120-F123.
Must-haves here: portraits as photos, GIFs or videos (F030, F031), flip to silence, and no
internet permission.

- [ ] Keep the internet permission out of the app and make the build fail if it appears.
- [x] Design the screens (see the mockup).
- [ ] Build the screens from the mockup.
- [ ] Portraits: assign per person, frame once for every screen shape, copy the file into app storage.
- [ ] Typography portraits, generated from the name, for anyone without a picture.
- [ ] Place tags (F123): saved places on the phone; tag each call, store the place name rather than
      coordinates, and allow tagging to be turned off.
- [ ] Check which location permissions are needed to read the place during a call, including with
      the app in the background.
- [ ] Check that the state or country can be found offline (bundled boundaries, or the network
      country, which gives no state).
- [ ] Check what Android allows for full-screen incoming calls while the phone is in use.
- [ ] Ringing: declare `METADATA_IN_CALL_SERVICE_RINGING` so the dialer plays the ringtone itself,
      and respect silent mode and Do Not Disturb.
- [ ] Per person: Android contacts have a `CUSTOM_RINGTONE` field; store vibration and ring mode
      in the app.
- [ ] Vibration melodies: check on each phone whether strength control is supported
      (`hasAmplitudeControl`); fall back to on and off.

**Exit:** used as the default dialer for two weeks without a missed or broken call.

## Phase 2: identification and blocking

Features: F053-F055, F057, F060-F065, F067.

- [ ] Rules: blocklist, unknown callers, prefixes, schedules, repeated callers.
- [ ] Show the carrier's caller verification result.
- [ ] Choose spam data sources that can be imported as files, and check their terms.

**Exit:** rules work with the screen off, and contacts and emergency callbacks are never blocked.

## Phase 3: recording and notes

Features: F079-F083, F124. Needs call capture from phase 0.

- [ ] Recording through Shizuku, manual and rule-based.
- [ ] On-device transcription, then summaries, with models imported as files.
- [ ] A visible recording indicator and a consent notice.
- [ ] Recording rules by location (F124), shipped together with recording, never after it:
      apply the strictest of both ends, treat disputed and unknown cautiously, and where a notice is
      needed or chosen, start recording only after it.
- [ ] Verify every entry in `mockup/src/regions.js` against current law, ideally with legal review.
      Each entry now records the sources it was compared with on 2026-12-01 (`CHECKS` in that file).
      That is not a legal review: many rest on summaries several years old, and Australia, India,
      Mexico and Singapore are unconfirmed. DECISIONS.md lists where sources differ.
- [x] Add a complete area-code dataset, and treat the number only as a guess (mobile numbers move).
      Complete against the numbering administrator's report of 2026-12-01
      (`data/numbering-nanpa.json`); new codes need a later refresh.
- [ ] A region set on a contact can only make the rule stricter (decided). Judge both the region
      guessed from the number and the region you set, and keep the stricter result. An unknown
      guess stays cautious.
- [ ] Mockup: change the contact override to match; it currently replaces the guess.
- [ ] Mockup: stop notes typed during a call with an unlisted sample contact saving to Ada's call.
- [ ] Consent rule (decided): where any side needs everyone's consent, or a rule is unknown, the app
      speaks a notice such as "This call is about to be recorded. If you don't agree, please hang up
      now." Save no audio or transcript until it has finished and the other party is still on the
      line. If the call ends during the notice, record and keep nothing. The notice cannot be turned
      off there; "Do not record" is the only other choice.
- [ ] The consent record says the notice was given, when, and that they stayed on the line. It never
      says they agreed.
- [ ] Speak the notice into the call (depends on phase 0). Confirm that it played to the end, was not
      cut off by hold or a playback failure, and that the call is still active before recording. On a
      phone that cannot do this, keep that recording off and say why.
- [ ] Screening and Take a Message follow the same rule (decided). The assistant's opening gives the
      notice; recording and transcript start after it if the caller stays. Neither asks for a yes.
- [ ] Where the rule is "Do not record" (decided): screening says it will not record, then rings the
      phone normally. Take a Message says it cannot record a message, asks the caller to text or call
      back, and ends the call. Keep only that a call came in.
- [ ] Check, ideally with legal review, whether staying on the line after a notice is enough in each
      region. Not checked; this is information, not legal advice.
- [ ] Call notes page: editable summary, next steps, typed and timed notes, highlights, and a
      searchable transcript that plays from any line (designed in the mockup).

**Exit:** a clear two-sided recording and a usable transcript.

## Phase 4: assistant

Features: F070-F074 (must-have), F086 (nice-to-have), F087.

Order: take a message, manual screening, automatic screening, then type-to-speak. Everything that
speaks to the caller depends on speech injection from phase 0.

**Exit:** each feature works on real calls and hands back to the user at any moment.

## Phase 5: watch and car

Features: F113, F114. Both are must-haves.

- [ ] Check what a third-party default dialer gets in Android Auto and on Wear OS without extra work.
- [ ] Build only what is missing, including a watch app if needed.

**Exit:** calls can be answered and ended from the watch and the car.

## Later or not planned

- **Skipped:** Hold for Me, phone-menu navigation and in-call scam detection.
- **Later:** contact management extras, widgets, typed call notes (nice-to-have), caller ID lookup,
  visual voicemail and translation (all nice-to-have).
- **Not planned:** features that need our own user network or telephone service (who viewed me,
  wait-time estimates, AI placing calls, second number), built-in SMS, and changes to the
  phone's noise processing.

Phase numbers in `FEATURES.md` come from the `PLAN` table in `tools/build_inventory.py`.

## Open decisions

See [DECISIONS.md](DECISIONS.md). Still unconfirmed: that calls are in English, which watch you
use, and which of the three phones you have in hand now.

## Rules

- Keep the stock dialer installed. Never test with emergency numbers.
- Follow consent law before recording or transcribing anyone.
- Copy no code from apps with no license or a proprietary one (including Rivo).
