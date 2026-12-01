# Backlog found while building

Items reported by the audits and build agents that are not yet fixed. Feature-by-feature status is
in [REQUIREMENTS.md](REQUIREMENTS.md); the build order is in [ARCHITECTURE.md](ARCHITECTURE.md).

## Safety and privacy

- [x] Real recording treats "can speak the notice" as false until a probe on the phone says
      otherwise. `canSpeakNotice` is true only for the preview.
- [x] Real calls never use the preview's timed notice (`NoticeEffect` is gone).
- [x] Saved recording rules or places that cannot be read block recording.
- [x] The Screening preview saves its consent record in the sample data only.
- [x] Data extraction rules keep everything out of cloud backup and device transfer.
- [x] Screenshot extras are read in debug builds only.
- [x] Hawaii was listed one-party, against DECISIONS.md; it now needs the notice. A test pins the
      listed places.
- [x] On real data, automatic recording and message taking are off until switched on. Choices
      saved by an earlier build keep what they held.
- [ ] People are identified by display name (history and message deletions, per-person settings).
- [ ] A ringing call opens the call screen on a locked phone even when Do Not Disturb would block
      that caller (chosen so a callback is never hidden). Once contacts access exists, respect Do Not
      Disturb for blocked callers.

## Wiring notes from the contract wave

- [ ] Platform adapters place calls only through `OutgoingCallRouter` (emergency rules).
- [x] `AppGraph` gives `SystemTimeSource` Android's elapsed-time clock.
- [x] Callers of the recording policy pass "unreadable" when the chosen place cannot be found, so a
      deleted place cannot drop a never-record setting.
- [ ] `CallAudioInjector` takes no recording grant: the caller of the injector must give the notice
      first. `CallAudioChunk` may duplicate the speech package's `AudioChunk`.
- [ ] Rules: "Hang up" for spam rings when blocking is off; country rules skip +1 and +7.
- [ ] The old consent logic in `core:ui` (preview) still has the number gaps fixed in `core:domain`;
      delete it when screens move to the domain policy.
- [ ] A bare national `04...` number with an unknown user region is still notice-then-record.

## Real database follow-ups

- [x] The app opens real storage once, gives recording `ConsentReadings`, and calls `acknowledge`
      from the screen that reports unreadable data.
- [ ] A lost Keystore key leaves no repositories: the app needs a clear fallback screen.
- [x] Voice messages: call `addMessage` during the call, then `finishMessage`.
- [ ] A consent withdrawal between the last check and the commit is not detected; transcript
      corrections need no proof; `finishRecording` works after withdrawal (decide if that is right).
- [x] Retention runs when the app starts, after calls and daily in a platform job.
- [ ] Portrait file deletion (recheck), and search keeps all text in memory.

## Build and engine follow-ups

- [x] Android lint passes (`:app:lintDebug`).
- [ ] Ship only arm64-v8a; pass `ModelCoordinator.loaded` to the model store; importing Parakeet
      includes `silero_vad.onnx`; LiteRT adds foreground-service permissions (review).
- [x] RECORD_AUDIO is declared (used for the greeting only).

## Location wiring

- [x] `CurrentPlace.find`, `ConsentInput.located` and call place tags are wired.
- [x] Background location: the places and recording rules pages explain and ask for "Allow all the
      time" when a saved place has a position.

## App wiring after the screen moves

- [x] Places: `LocalPlacesDevice` is provided and background location is requested.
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
- [ ] Records: define how a `FileRef` is opened (records assumes a path under `filesDir`, the app
      adds sealed recordings and voicemail); records has its own copy of the audio player (move its
      semantics into core:ui). Recording delete and playing all of a call's recordings are done.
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

- [x] Recording: history rows link to recordings (matched by number and time), with delete and
      play-all on the call's notes; a failed location refresh drops the old position.
- [ ] Recording: no-notice recording needs a saved regional place plus location; models run in the
      main process.
- [x] Assistant: after the process ends mid-call, the next one rings the user with the microphone
      off, shows the call, and ends it if nobody comes.
- [ ] Assistant: the call log shows assistant-answered calls as answered; any external unmute counts
      as takeover; brief ringing may precede automatic screening.
- [ ] Spoken recording notice and voice are English only; the app module has no Spanish yet.
- [x] Place tags, the background-location request and the third-party notices screen.
- [ ] Media (portraits, ringtones, greetings) is not encrypted.
- [ ] Assistant wiring: implement `AssistantArchive`, `AssistantHistory` and `UserAlert`; the audio
      recorder accepts the assistant's audio; app recording skips calls the assistant owns; injectors
      share `SpeechTurns`; per-person greetings do not exist (only the contacts greeting).
- [x] Sample previews add and delete no real file, and Setup shows no real controls in them.
- [x] Voicemail is wired (list among messages, state, call voicemail, playback, read, confirmed
      delete). It appears only when Android's voicemail store has something.
- [ ] Voicemail: the phone and carrier checks in docs/voicemail.md; no notification, no on-phone
      transcription.
- [ ] Watch and car (B20) are not built.

## Third-party obligations

- [x] Notices screen (Setup): every released library with its declared license, the models, and the
      license texts available from files. `checkNoticesRelease` keeps the list current.
- [ ] Not available from any file here, so not shown: copyright lines for Shizuku, ONNX Runtime and
      Moonshine; the texts for code built into Moonshine (Eigen MPL-2.0 and others); the CC BY 4.0
      text. Needed before the app is given to others.
- [ ] Do not ship Kokoro's `espeak-ng-data` (GPL-3.0). Without it, numbers and unknown words are
      reportedly skipped: normalize text first or choose another voice path.
- [ ] Moonshine's library asks for INTERNET: remove it in manifest merging and keep the build check.
- [ ] LiteRT-LM pulls proprietary Play libraries: exclude them and prove summaries still run.

## Quality

- [ ] Keypad keys can shrink below 48 dp and clip at large text sizes.
- [ ] Shape animations ignore the reduced-motion setting.
- [ ] At least 357 interface strings are not in resources; some displayed text drives logic.
- [ ] Mockup: in-call notes for sample people without a record are saved to Ada's call.

## Found while closing gaps

- [ ] Recovery of a stranded assistant call relies on Android binding the call service again after
      the process ends, and on the call keeping its creation time. Not tried on a phone.
- [ ] Place tags assume the call log dates a call by its creation or connection time. Check on a
      phone that tags show in the history.
- [ ] Place tags are not in the export file.
- [ ] A location refresh that fails during a recording now brings a new notice (or stops it where a
      never-record place is saved). Without "Allow all the time" this may happen often.
- [ ] Setting up visual voicemail has no link to the source app's settings page.
- [ ] Strings added to `app` (notices screen) have no Spanish, as the module has none.
- [ ] The daily retention job and the new screens have not run on a virtual or real phone.

## Verification gaps

- [ ] Hold dropped some calls on the virtual phone; resume and speaker-off are unverified.
- [ ] Nothing has run on a real phone.
