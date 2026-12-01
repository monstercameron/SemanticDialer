# Backlog found while building

Items reported by the audits and build agents that are not yet fixed. Feature-by-feature status is
in [REQUIREMENTS.md](REQUIREMENTS.md); the build order is in [ARCHITECTURE.md](ARCHITECTURE.md).

## Safety and privacy

- [ ] Real recording must treat "can speak the notice" as unproven (false) until a probe on the
      phone says otherwise. `canSpeakNotice` is true only for the preview.
- [ ] Real calls must never use the preview's timed notice (`NoticeEffect`).
- [ ] If saved recording rules or places cannot be read, block recording instead of falling back to
      the looser defaults.
- [ ] Opening the Screening preview saves a consent record.
- [ ] Device-to-device transfer may copy stored data without its Keystore key; set data
      extraction rules.
- [ ] The exported activity accepts screenshot extras in release builds.
- [ ] People are identified by display name (history and message deletions, per-person settings).
- [ ] A ringing call opens the call screen on a locked phone even when Do Not Disturb would block
      that caller (chosen so a callback is never hidden). Once contacts access exists, respect Do Not
      Disturb for blocked callers.

## Wiring notes from the contract wave

- [ ] Platform adapters place calls only through `OutgoingCallRouter` (emergency rules).
- [ ] `AppGraph` gives `SystemTimeSource` Android's elapsed-time clock.
- [ ] Callers of the recording policy pass "unreadable" when the current place cannot be found, so a
      deleted place cannot drop a never-record setting.
- [ ] `CallAudioInjector` takes no recording grant: the caller of the injector must give the notice
      first. `CallAudioChunk` may duplicate the speech package's `AudioChunk`.
- [ ] Rules: "Hang up" for spam rings when blocking is off; country rules skip +1 and +7.
- [ ] The old consent logic in `core:ui` (preview) still has the number gaps fixed in `core:domain`;
      delete it when screens move to the domain policy.
- [ ] A bare national `04...` number with an unknown user region is still notice-then-record.

## Real database follow-ups

- [ ] The app opens real storage once, gives recording `ConsentReadings`, and calls `acknowledge`
      from the screen that reports unreadable data.
- [ ] A lost Keystore key leaves no repositories: the app needs a clear fallback screen.
- [ ] Voice messages: call `addMessage` during the call, then `finishMessage`.
- [ ] A consent withdrawal between the last check and the commit is not detected; transcript
      corrections need no proof; `finishRecording` works after withdrawal (decide if that is right).
- [ ] No retention enforcement, no portrait file deletion, and search keeps all text in memory.

## Build and engine follow-ups

- [ ] Android lint fails with 5 errors: missed-call cancellation permission check
      (`MissedCalls.kt`), two `LocalContext` resource reads (`Keypad.kt`), a missing
      `uses-feature` for telephony in the manifest, and a byte-order mark in `NumberLists.kt`.
- [ ] Ship only arm64-v8a; pass `ModelCoordinator.loaded` to the model store; importing Parakeet
      includes `silero_vad.onnx`; LiteRT adds foreground-service permissions (review).
- [ ] The app will need RECORD_AUDIO when audio features are wired.

## Location wiring

- [ ] Wire `CurrentPlace.find`, `ConsentInput.located` and `placeTag`; without `located` the
      policy can loosen when the location is unknown.
- [ ] Background location during a call needs "Allow all the time" unless an app screen or a
      location foreground service is active; the in-call service does not count. Decide which.

## App wiring after the screen moves

- [ ] Places: provide `LocalPlacesDevice` (`PlacesDevice(AndroidLocationSource, CurrentPlace(...,
      NetworkCountryGuesser), canSpeakNotice)`); background location is not requested.
- [ ] Sound: call the ringer from the call service (declare `IN_CALL_SERVICE_RINGING`, silent
      channel, ring on ringing, silence on request, stop on leave; foreground first on Android 17);
      enable Ringtones and Vibration. Built-in tones have no audio yet; picked files are not copied;
      ring-through-silent and contact system ringtones are missing.
- [ ] Portraits: implement `PortraitMediaStore` over `AndroidPortraitMedia` per origin and provide
      `LocalPortraitMedia`; move `CallPortrait.kt` to `core:ui` and draw it full-bleed on calls (name
      for pictures, motion with pause, `matchColors`, `nameAtBottom`, `fullScreen`, `keepDuringCall`).
      No video sound, contact-picture option or per-screen framing; media files are not encrypted.
- [ ] Settings: provide `LocalSettingsPorts` (model store with a foreground service for long
      imports, `BackupFiles` over the export, voice list); real rules and settings stores. Decide the
      backup passphrase policy. The sample Home Shizuku banner can no longer be cleared from Setup.
- [ ] Everyday: `SampleRouteBridge` must clear `dialRequest`; the sample keypad still uses
      `KeypadDialer` so real and emergency calls never reach the simulated phone (keep that true).
      Missing: video, history menu, screening reason, note provenance, email, results for favorite and
      delete writes, a `CallId` from placing a call, a lazy segmented list; `core:ui` hardcodes
      "Back", "Clear" and "Likely spam".
- [ ] Screening: the app depends on `:platform:telecom`; implements `CallModuleOwner` (lazy
      `CallModule`, throwing when blocking choices are unreadable); calls `inCallSession` and
      forwards call events; shows signals; honours `touchBlocked`; calls `noteDialing`; requests the
      screening role; passes `silentRingingRequested` to the ringer.
- [ ] Ringer gaps: ignores audio focus refusal; no contact ringtone; ignores the tone start time;
      **ring mode Silent also silences emergency callbacks** (must always ring).
- [ ] Records: define how a `FileRef` is opened (records assumes a path under `filesDir`); provide
      real notes, message and recording repositories to the app; recording delete UI and playing a call's
      other recordings; records has its own copy of the audio player (move its semantics into core:ui).
- [ ] Audio: the app supplies `LiveAudioCalls`, `MicrophoneMute`, `AudioLedger`, file deletion, a
      foreground service and the Shizuku MIT notice; add a Shizuku-permission pause reason; quiet
      screening is not built. **Owner to confirm:** the per-phone probe measures call loudness during a
      real call without a recording grant (nothing is kept).
- [ ] Shared components: pass `Avatar(spam = true)` where a caller is spam (everyday and call
      screens lost the spam styling); `ToggleControl(toggles = false)` for Keypad, Add call and Type to
      speak; use `Page.titleRes` on the places page.
- [ ] Spam styling: the app provides `LocalSpamNumbers` (everyday) and `LiveCallScreen(spam = ...)`
      from `InCallSession.signals.likelySpam`; repositories and sample data carry no spam flag;
      blocked calls and record and sound avatars are not marked.
- [ ] The sample "cannot speak notice" switch still lives in `AppState`.

## After the first wiring (open)

- [ ] Recording: link recordings to call-history rows and add a delete button; no-notice recording needs
      a saved regional place plus location; a failed location refresh keeps the old position (check this
      cannot loosen rules); retention runs only while the app lives; models run in the main process;
      verify the Shizuku MIT copyright line and add the other libraries' notices.
- [ ] Assistant: process death mid-call may strand the caller (on restart, ring the user or end the
      assistant); the call log shows assistant-answered calls as answered; any external unmute counts
      as takeover; brief ringing may precede automatic screening.
- [ ] Spoken recording notice and voice are English only; the app module has no Spanish yet.
- [ ] No place tagging, background-location request, media encryption or third-party notices.
- [ ] Assistant wiring: implement `AssistantArchive`, `AssistantHistory` and `UserAlert`; the audio
      recorder accepts the assistant's audio; app recording skips calls the assistant owns; injectors
      share `SpeechTurns`; per-person greetings do not exist (only the contacts greeting).
- [ ] Removing a ringtone in the sample preview deletes the real copied file.
- [ ] Voicemail: wire `AndroidVoicemailRepository` (`CombinedMessages`, inbox states, audio uri in
      the records player, mark read, delete); enable the feature only after phone and carrier checks.
- [ ] Voicemail list (B22) and watch and car (B20) are not built.

## Third-party obligations

- [ ] Show third-party notices: sherpa-onnx (Apache-2.0) and ONNX Runtime (MIT) ship no license
      files in the AAR; Parakeet needs CC BY 4.0 attribution; Moonshine needs its MIT notice.
- [ ] Do not ship Kokoro's `espeak-ng-data` (GPL-3.0). Without it, numbers and unknown words are
      reportedly skipped: normalize text first or choose another voice path.
- [ ] Moonshine's library asks for INTERNET: remove it in manifest merging and keep the build check.
- [ ] LiteRT-LM pulls proprietary Play libraries: exclude them and prove summaries still run.

## Quality

- [ ] Keypad keys can shrink below 48 dp and clip at large text sizes.
- [ ] Shape animations ignore the reduced-motion setting.
- [ ] At least 357 interface strings are not in resources; some displayed text drives logic.
- [ ] Mockup: in-call notes for sample people without a record are saved to Ada's call.

## Verification gaps

- [ ] Hold dropped some calls on the virtual phone; resume and speaker-off are unverified.
- [ ] Nothing has run on a real phone.
