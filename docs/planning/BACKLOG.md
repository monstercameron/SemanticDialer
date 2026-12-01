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
- [x] People are identified by contact lookup key or number on real data (history by `PersonId`,
      messages by `MessageId`), and a renamed contact's new key is followed
      (`followRenamed`; `FollowRenamedTest`, `ContactViewModelTest`).
- [ ] The sample preview still keys its invented people by name: it goes with `AppState`.
- [x] A caller Do Not Disturb keeps out no longer gets the call screen opened, unless the call may be
      an emergency callback (`CallAlerts.heldByDoNotDisturb`; `CallAlertsTest`). Android 13 does not
      say whom it keeps out, so there the screen still opens.

## Wiring notes from the contract wave

- [x] Platform adapters place calls only through `OutgoingCallRouter`; the app's second copy of the
      rules is gone (`SampleRouteCallsTest.onlyTheRoutersPhonesAskAndroidForACall`,
      `OutgoingCallRouterTest`).
- [x] `AppGraph` gives `SystemTimeSource` Android's elapsed-time clock.
- [x] Callers of the recording policy pass "unreadable" when the chosen place cannot be found, so a
      deleted place cannot drop a never-record setting.
- [x] `CallAudioInjector` takes no recording grant by design (`CallAudio.kt`): nothing is captured
      through it, and capture needs the grant given after the notice
      (`NoticeRecordingControllerTest`). `CallAudioChunk` (PCM with a side) and `AudioChunk` (engine
      samples) are different forms.
- [x] Rules: "Hang up" with blocking off still rings, now by decision and said on the screening page
      (`spamChoiceNote`; `AssistantViewModelsTest`). Country rules match +1 by area code, and Russia
      or Kazakhstan after +7 (`OrderedRulesEngineTest.countryRules`).
- [x] The old consent logic in `core:ui` is deleted; only `core:domain` decides
      (`LocationConsentPolicyTest`).
- [x] A bare national Australian number (`04...` and the fixed forms) is not recorded while any part
      of the user's region is unknown (`LocationConsentPolicyTest`, DECISIONS.md).

## Real database follow-ups

- [x] The app opens real storage once, gives recording `ConsentReadings`, and calls `acknowledge`
      from the screen that reports unreadable data.
- [x] A lost key or unreadable database shows its own screen with backup import, the keypad and going
      on without it (`Notices.kt`; `SavedDataLostTest`, `AppBackupFilesTest`).
- [x] Voice messages: call `addMessage` during the call, then `finishMessage`.
- [x] A withdrawal before a write is saved takes the write back, and `finishRecording` only closes an
      open entry, once (`ConsentTests`). Transcript corrections need no proof, by decision
      (DECISIONS.md).
- [x] Retention runs when the app starts, after calls and daily in a platform job.
- [ ] Portrait file deletion (recheck).
- [x] Search no longer keeps all text in memory: it reads and opens a page at a time.
- [ ] Time that search on a phone with thousands of calls ([performance](performance.md)).

## Build and engine follow-ups

- [x] Android lint passes (`:app:lintDebug`).
- [x] Only arm64-v8a ships (`app/build.gradle.kts`), the model store gets `ModelCoordinator.loaded`
      (`AppGraph`), and importing Parakeet includes `silero_vad.onnx` (`ModelCatalogTest`).
- [x] LiteRT's foreground-service permissions are reviewed: the two it asks for are ones the app
      declares for its own call and import services (release manifest merger report).
- [x] RECORD_AUDIO is declared (used for the greeting only).

## Location wiring

- [x] `CurrentPlace.find`, `ConsentInput.located` and call place tags are wired.
- [x] Background location: the places and recording rules pages explain and ask for "Allow all the
      time" when a saved place has a position.

## App wiring after the screen moves

- [x] Places: `LocalPlacesDevice` is provided and background location is requested.
- [x] Sound is wired: the service rings (`DialerInCallService`, manifest, silent channel,
      foreground first), Ringtones and Vibration are on, built-in tones have audio, picked files are
      copied, and ring-through-silent and contact ringtones work (`CallRingingTest`,
      `AppRingerTest`, `GeneratedTonesTest`, `PickedSoundsTest`).
- [ ] Portraits: implement `PortraitMediaStore` over `AndroidPortraitMedia` per origin and provide
      `LocalPortraitMedia`; move `CallPortrait.kt` to `core:ui` and draw it full-bleed on calls (name
      for pictures, motion with pause, `matchColors`, `nameAtBottom`, `fullScreen`, `keepDuringCall`).
      No video sound, contact-picture option or per-screen framing; media files are not encrypted.
- [x] Settings ports, real rules and settings stores and the passphrase rule are in
      (`AppSettingsPorts`, `ForegroundModelStore`, `AppBackupFilesTest`,
      `MIN_BACKUP_PASSPHRASE`).
- [ ] The sample Home Shizuku banner cannot be cleared from Setup: preview only; Home dismisses it.
- [x] Everyday: `dialRequest` is cleared (`SampleRouteBridgeTest`), sample pages cannot reach the
      phone (`SampleRouteCallsTest`), and video, favorite and delete results, the lazy segmented list
      and the fixed words in `core:ui` are done.
- [ ] Everyday still lacks the history menu (it says "not enabled"), a screening reason, note
      provenance, contacts' email addresses, and a `CallId` from placing a call (Android returns none).
- [x] Screening is wired (`CallScreeningLink`, `AppCallData`, `ScreeningRoleNotice`, `AppRinging`;
      `AppCallDataTest`, `InCallCoordinatorTest`, `CallRingingTest`).
- [x] Ringer: ring mode Silent never silences a possible emergency callback (`RingPlanTest`,
      `AppRingerTest`); contact ringtones and the tone start time work. Playing without audio focus
      is intended (`Ringer.kt`).
- [x] Records: sealed audio is opened through `SealedAudio` (`VoicemailAudioTest`), there is one
      audio player (`StoredPlayerTest`), and recording delete and playing all recordings are done.
- [x] Audio: the app supplies the calls, mute, ledger, file deletion, foreground service and Shizuku
      notice (`AppAudioCalls`, `CallAudioService`; `RecordingWiringTest`, `RecordingLedgerTest`).
- [ ] Shizuku not allowing the app has no pause reason of its own (shown as a missing permission
      with the Shizuku fix), and quiet screening is not built. **Owner to confirm:** the per-phone
      probe measures call loudness during a real call without a recording grant (nothing is kept).
- [x] Shared components: spam avatars on everyday and call screens, `toggles = false`
      (`ControlGrid.kt`) and the places page title are done.
- [x] Spam styling: the app provides `LocalSpamNumbers` and the call screen's marks
      (`PageEnvironment`, `CallActivity`; `LikelySpamTest`).
- [ ] Record and sound avatars carry no spam mark.
- [ ] The sample "cannot speak notice" switch still lives in `AppState`: preview only, goes with it.

## After the first wiring (open)

- [x] Recording: history rows link to recordings (matched by number and time), with delete and
      play-all on the call's notes; a failed location refresh drops the old position.
- [ ] Recording: no-notice recording needs a known region on every side (kept: it is the stricter
      rule); models run in the main process (performance work).
- [x] Assistant: after the process ends mid-call, the next one rings the user with the microphone
      off, shows the call, and ends it if nobody comes.
- [ ] Assistant: the call log kind is Android's, so assistant-answered calls show as answered; any
      outside unmute counts as takeover; brief ringing may come first. Needs a phone.
- [ ] Spoken recording notice and voice are English only; the app module has no Spanish yet.
- [x] Place tags, the background-location request and the third-party notices screen.
- [ ] Media (portraits, ringtones, greetings) is not encrypted: players read plain app-private files.
- [x] Assistant wiring is done, with shared `SpeechTurns` (`AssistantKeepingTest`,
      `RecordingWiringTest`). Greetings are one for everyone and one for contacts, by decision.
- [x] Sample previews add and delete no real file, and Setup shows no real controls in them.
- [x] Voicemail is wired (list among messages, state, call voicemail, playback, read, confirmed
      delete). It appears only when Android's voicemail store has something.
- [ ] Voicemail: the checks in docs/voicemail.md need a phone and carrier; no notification and no
      on-phone transcription are built.
- [ ] Watch and car (B20): the path through Android is wired; the checks in
      docs/watch-and-car.md need your watch and car. No watch app and no car screen are built.

## Third-party obligations

- [x] Notices screen (Setup): every released library with its declared license, the models, and the
      license texts available from files. `checkNoticesRelease` keeps the list current.
- [x] ONNX Runtime and Moonshine copyright lines and the MPL and CC BY 4.0 texts are shown
      (`licenses/`, `NoticesTest`).
- [ ] Not available from any file here: Shizuku's copyright line, and texts for KissFFT and other code
      built into Moonshine and sherpa-onnx (`assets/notices/about.txt`). Needed before the app is
      given to others.
- [x] Kokoro's `espeak-ng-data` (GPL-3.0) is never imported, and text is normalized first
      (`SherpaKokoroEngineTest`, `FileModelStoreTest`, `TextNormalizerTest`).
- [x] Moonshine's INTERNET request is removed in manifest merging (`engine/speech` manifest); the
      `checkOffline` and `forbidInternet` build tasks prove it.
- [x] LiteRT-LM's Play libraries are excluded (`engine/summary`; `checkOffline`, `forbidPlay`).
- [ ] That summaries still run without them is unproven: it needs `GemmaSummaryDeviceTest` on a device.

## Quality

- [ ] Keypad keys can shrink below 48 dp and clip at large text sizes.
- [ ] Shape animations ignore the reduced-motion setting.
- [ ] At least 357 interface strings are not in resources; some displayed text drives logic.
- [ ] Mockup only: in-call notes for sample people without a record are saved to Ada's call
      (`callFor`); the app saves notes by call id.

## Found while closing gaps

- [ ] Recovery of a stranded assistant call relies on Android binding the call service again after
      the process ends, and on the call keeping its creation time. Not tried on a phone.
- [ ] Place tags assume the call log dates a call by its creation or connection time. Check on a
      phone that tags show in the history.
- [x] Place tags are not in the export file, by decision (DECISIONS.md).
- [ ] A location refresh that fails during a recording brings a new notice or stops it (decided in
      DECISIONS.md). How often that happens without "Allow all the time" needs a phone.
- [ ] Visual voicemail setup has no link to the source app's settings: its address is read
      (`VoicemailState.NotWorking.settings`) but no page opens it.
- [ ] Strings added to `app` (notices screen) have no Spanish, as the module has none.
- [ ] The daily retention job and the new screens have not run on a virtual or real phone.

## Verification gaps

- [ ] Hold dropped some calls on the virtual phone; resume and speaker-off are unverified.
- [ ] Nothing has run on a real phone.
- [ ] The saved-data screen, Do Not Disturb holding the call screen and following a renamed contact
      have computer tests only.
