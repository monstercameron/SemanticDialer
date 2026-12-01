## 1. Item table

The snapshot contains release blockers in consent storage, call recovery, SIM routing, and other must-have features. The table covers 82 items. `DONE` means the inspected source and its assertions support completion. Test citations identify assertions I read. I ran no tests.

Stage B rows with feature IDs are assessed under those IDs. Kotlin references use repository path suffixes, with directories included where basenames are ambiguous.

| Item | Status | Implementation evidence | Test evidence | Findings |
|---|---|---|---|---|
| A0 Build and install | `DONE_UNTESTED` | `tools/README.md:13`, `android/settings.gradle.kts:12`, `android/app/build.gradle.kts:16` | `HomeSmokeTest.kt:26` asserts launch once installed. A fresh package and installation from this snapshot are unverified. | C-016 |
| A1 Theme, type, shapes, motion | `DONE_UNTESTED` | `MainActivity.kt:134`, `designsystem/Theme.kt:30` | `ContrastTest.kt:59` checks generated palettes. The wallpaper branch lacks an equivalent assertion. | C-017 |
| A2 Shared components | `DONE_UNTESTED` | `core/ui/…/components/Controls.kt`, `ReplyChoices.kt:69`, `HomeParts.kt:139` | `KeypadPageTest.kt:41`, `CallAccessibilityTest.kt:116` check targets. The shared components’ visual and state conformance across routes is unverified. | C-018 |
| A3 Adaptive frame and panes | `NEEDS_HARDWARE` | `MainActivity.kt:175`, `AppShell.kt:268`, `AppShell.kt:317` | `HingeShellTest.kt:131`, `HingeShellTest.kt:143`, `HingeCallScreensTest.kt:176` assert hinge avoidance, RTL, and large text. | — |
| A4 Everyday navigation | `DEFECTIVE` | `PageHost.kt:18`, `Contacts.kt:223`, `AndroidContactRepository.kt:94` | `HomeSmokeTest.kt:28`, `HistoryViewModelTest.kt:34`, `KeypadViewModelTest.kt:63` | C-006 |
| A5 Call screens | `DEFECTIVE` | `DialerInCallService.kt:54`, `CallActivity.kt:53`, `StrandedCalls.kt:77`, `MissedCalls.kt:445` | `CallAlertsTest.kt:70`, `HingeCallScreensTest.kt:211`, `StrandedCallsTest.kt:191` | C-003, C-007, C-016 |
| A6 Messages, recordings, and call notes | `DEFECTIVE` | `PageEnvironment.kt:47`, `OpenRealData.kt:88`, `storage/Records.kt:329` | `MessageScreensTest.kt:69`, `StoredPlayerTest.kt:47`, `CallNotesViewModelTest.kt:47` | C-001, C-012, C-020 |
| A7 Portrait, sound, vibration, place, and rule editors | `NOT_DONE` | `PortraitEditorViewModel.kt:60`, `RulesState.kt:44`, `LocationConsentPolicy.kt:43`, `mockup/src/screens/portraits.jsx:184` | `VibrationEditorViewModelTest.kt:159`, `PortraitCallScreensTest.kt:83`, `NoticeRegionsTest.kt:55` cover implemented parts. | C-002, C-005, C-008, C-011, C-022 |
| A8 Settings and setup | `DONE_UNTESTED` | `MainActivity.kt:222`, `PhoneSetup.kt:67`, `AppShell.kt:302` | `SettingsBehaviorTest.kt:69`, `SettingsAccessibilityTest.kt:38` cover individual screens. The installed setup and recovery journeys are unverified. | C-018, C-024 |
| A9 Owner approval on phones | `NEEDS_HARDWARE` | `BUILD-LIST.md:28`, `MainActivity.kt:175` | `HingeShellTest.kt:131` and `CallAccessibilityTest.kt:154` support a visual review. Approval needs the owner. | — |
| B2 Per-phone call-audio qualification | `NEEDS_HARDWARE` | `AudioTestActivity.kt:143`, `platform/audio/…/CallSetup.kt:82` | `ProbeTest.kt:100`, `QualificationTest.kt:66`, `DeviceBinderTest.kt:119` assert confirmation, configuration keying, and refusal without shell privilege. | — |
| B11 Encrypted export and import | `DEFECTIVE` | `AppBackupFiles.kt:81`, `BackupDialogs.kt:64`, `StorageTransfer.kt:179`, `BackupPhone.kt:99` | `AppBackupFilesTest.kt:119`, `DeviceTransferTest.kt:62`, `MergeRulesTest.kt:63` | C-009, C-019, C-023 |
| B19 Restore recordings, transcripts, and notes | `DONE_UNTESTED` | `StorageTransfer.kt:355`, `Applier.kt:72`, `Applier.kt:78` | `DeviceTransferTest.kt:66` checks restore at the storage layer. `AppBackupFilesTest.kt:139` checks recovery orchestration with substitute ports. | C-019 |
| F001 Recents and history | `DEFECTIVE` | `AndroidCallLogRepository.kt:93`, `MissedCalls.kt:445`, `CallLogQueries.kt:117` | `HomeViewModelTest.kt:83`, `HistoryViewModelTest.kt:35`, `CallLogTest.kt:60` | C-007, C-008, C-009 |
| F002 History groups, filters, and search | `DEFECTIVE` | `AndroidCallLogRepository.kt:113`, `HistoryViewModel.kt:167`, `CallPlaces.kt:36` | `HomeViewModelTest.kt:111`, `HomeViewModelTest.kt:129`, `LinkedHistoryTest.kt:46` | C-008 |
| F003 Keypad dialing | `DONE_UNTESTED` | `MainActivity.kt:222`, `RealTelecomGateway.kt:115`, `AndroidDialer.kt:107` | `KeypadViewModelTest.kt:126` asserts emergency routing at the gateway seam. `RealTelecomGatewayTest.kt:108` checks the stock fallback. | C-016 |
| F004 T9 and contact search | `DEFECTIVE` | `ContactQueries.kt:21`, `AndroidContactRepository.kt:95`, `AndroidContactRepository.kt:101` | `KeypadViewModelTest.kt:63`, `SearchViewModelTest.kt:57` cover matches within the loaded data. | C-006 |
| F005 Favorites | `DEFECTIVE` | `AndroidContactRepository.kt:98`, `AndroidContactRepository.kt:176`, `HomeParts.kt:139` | `HomeViewModelTest.kt:47` asserts the displayed favorites. | C-006 |
| F006 Speed dial | `DONE` | `Keypad.kt:93`, `KeypadViewModel.kt:107`, `KeypadViewModel.kt:182` | `KeypadViewModelTest.kt:315`, `KeypadViewModelTest.kt:340` assert assignment, dialing with the saved SIM, reassignment, and clearing. | — |
| F007 Create and edit contacts | `DEFECTIVE` | `Contacts.kt:197`, `ContactEditing.kt:204`, `AndroidContactManager.kt:166` | `ContactManagerTest.kt:45` asserts the Android contact operations submitted by the production manager. | C-006 |
| F008 Duplicate-contact merge | `DEFECTIVE` | `Contacts.kt:150`, `ContactManagement.kt:81`, `AndroidContactManager.kt:244` | `ContactManagerTest.kt` exercises the production manager with a substitute provider. Global completeness above the directory cap is unverified. | C-006 |
| F009 Contact backup and import | `DEFECTIVE` | `Contacts.kt:130`, `ContactsViewModel.kt:126`, `AndroidContactManager.kt:264`, `ExternalApps.kt:44` | Production export path was read. I found no assertion that a complete large directory survives vCard export and import. | C-006 |
| F010 Dual SIM and per-contact SIM | `DEFECTIVE` | `RealTelecomGateway.kt:115`, `AndroidDialer.kt:105`, `MissedCalls.kt:446` | `KeypadViewModelTest.kt:76`, `RealTelecomGatewayTest.kt:100` assert selected SIM on the ordinary route. | C-007, C-009 |
| F011 Hold, call waiting, and swap | `DONE_UNTESTED` | `LiveCallBoard.kt:161`, `LiveCallBoard.kt:174`, `CallViewModel.kt:196` | `CallViewModelTest.kt:108` asserts actions. The installed two-call lifecycle lacks a meaningful assertion. | C-016 |
| F012 Conference merge | `DONE_UNTESTED` | `LiveCallBoard.kt:165`, `CallViewModel.kt:209` | `CallViewModelTest.kt:142` checks capabilities and merge dispatch. It does not drive an installed conference through membership changes. | C-016 |
| F013 Audio routing | `NEEDS_HARDWARE` | `CallViewModel.kt:191`, `CallViewModel.kt:216`, `LiveCallBoard.kt:209` | `CallViewModelTest.kt:118`, `CallViewModelTest.kt:128` assert route transitions. | — |
| F014 Carrier video calling | `DONE_UNTESTED` | `Contact.kt:109`, `RealTelecomGateway.kt:122`, `CallVideo.kt:89` | `VideoCallRouterTest.kt:44`, `VideoFeedTest.kt:48` assert capability routing and surface release. Installed permission and session lifecycle remain untested. | C-016 |
| F016 Decline with an SMS reply | `NEEDS_HARDWARE` | `ReplyChoices.kt:69`, `CallViewModel.kt:177`, `phone/LiveCall.kt:258` | `CallViewModelTest.kt:47`, `feature/calls/…/CallMappingTest.kt:38` assert reply and presentation gating. | — |
| F017 Calendar action for a callback reminder | `DONE` | `mockup/src/screens/notes.jsx:46`, `StepsSection.kt:137` | `feature/records/…/CallScreensTest.kt:145`, `:153`, `:154`, `:163` assert the calendar intent and missing-handler path. | — |
| F018 Typed notes during and after calls | `DONE_UNTESTED` | `AppLiveNotes.kt:87`, `AppLiveNotes.kt:96`, `CallNotesScreen.kt:173` | `AppLiveNotesTest.kt:63`, `:84`, `:128` check saving, call isolation, and failure indication. The live editor-to-reopen path lacks an installed assertion. | C-019 |
| F019 Call-history backup | `DEFECTIVE` | `BackupPhone.kt:99`, `BackupPhone.kt:129`, `CallLogQueries.kt:117` | `BackupCallHistoryTest.kt:45` round-trips only the fields the backup reads. | C-009, C-023 |
| F020 Open conversation in a messaging app | `DONE_UNTESTED` | `Contact.kt:221`, `History.kt:152`, `ExternalApps.kt:42` | I found no installed assertion for the outgoing SMS intent and its no-handler branch. | C-016 |
| F030 Caller photo and calling card | `NOT_DONE` | `AppGraph.kt:283`, `CallLooks.kt:63`, `PortraitIncoming.kt:61`, `mockup/src/screens/portraits.jsx:189` | `CallLooksTest.kt:54` and `PortraitCallScreensTest.kt:83` cover part of the path. | C-005 |
| F031 GIF/video incoming themes | `NOT_DONE` | `MediaImporter.kt:95`, `CallPortrait.kt:26`, `LoopingVideoView.kt:117` | `VideoLoopTest.kt:65`, `PortraitCallScreensTest.kt:87` cover moving pictures. | C-005 |
| F032 Swipe or tap to answer | `DONE` | `SwipeToAnswer.kt:188`, `SwipeToAnswer.kt:195`, `CallViewModel.kt:170` | `CallAccessibilityTest.kt:139`, `CallViewModelTest.kt:39` assert UI targets and answer dispatch. | — |
| F033 Flip to silence | `NEEDS_HARDWARE` | `CallScreeningLink.kt:68`, `CallGestures.kt:64`, `AppRinging.kt:208` | `GestureTest.kt:87`, `:89` assert detection and non-trigger cases. `CallRingingTest.kt:101` checks targeted silencing. | — |
| F034 Pocket protection | `NEEDS_HARDWARE` | `CallScreeningLink.kt:34`, `CallScreeningLink.kt:41`, `LiveCallScreen.kt:140` | `GestureTest.kt` exercises the sensor policy. `ProximityTest.kt:39` asserts screen-off behavior for the earpiece route. | — |
| F040 In-call elapsed timer | `DONE` | `CallWords.kt:50`, `CallWords.kt:76` | `CallAccessibilityTest.kt:170`, `:178` exercise the running timer and assert announcement behavior. | — |
| F050 Offline caller names | `DONE` | `CallScreener.kt:89`, `CallScreener.kt:121`, `LiveParts.kt:32` | `DeviceListTests.kt:121`, `:137` assert real SQLite list import and name lookup. `ScreeningPathDeviceTest.kt:222` checks contact priority. | — |
| F052 Reverse number lookup | `DONE` | `AppGraph.kt:232`, `NumberCheck.kt:60`, `NumberCheck.kt:77` | `DeviceListTests.kt:137`, `:165` assert found and absent values through the production list store. | — |
| F053 Spam warning | `DEFECTIVE` | `CallScreener.kt:109`, `AppGraph.kt:173`, `AppGraph.kt:564`, `HistoryViewModel.kt:167` | `ScreeningPathDeviceTest.kt:183`, `CallViewModelTest.kt:94` cover screening and presentation. | C-010 |
| F054 Verified caller label | `NEEDS_HARDWARE` | `phone/CallMapping.kt:92`, `IncomingScreen.kt:103`, `CallNotifications.kt:33` | `ScreeningPathDeviceTest.kt:271` asserts forwarding of the verification verdict. | — |
| F055 STIR/SHAKEN indicator | `NEEDS_HARDWARE` | `phone/LiveCall.kt:219`, `phone/CallMapping.kt:92` | `TelecomScreeningDeviceTest.kt:186`, `:208` assert failed and passed verdicts through Android Telecom. | — |
| F057 Offline number-list import | `DONE` | `ListedRules.kt:40`, `ListImport.kt:134`, `AppGraph.kt:229` | `ListImportTest.kt:55`, `DeviceListTests.kt:137`, `:165` assert parsing, large-list lookup, and replacement behavior. | — |
| F060 Manual blocklist | `DONE` | `OrderedRulesEngine.kt:76`, `CallScreener.kt:73`, `platform/telecom/src/main/AndroidManifest.xml:15` | `CallScreenerTest.kt:51`, `ScreeningPathDeviceTest.kt:222` assert rejection and contact bypass. | — |
| F061 Hidden and unknown-caller rules | `DONE` | `OrderedRulesEngine.kt:80`, `:83`, `:102`, `CallScreener.kt:73` | `ScreeningPathDeviceTest.kt:201`, `:236`, `:261` assert hidden callers, denied permissions, and emergency-callback protection. | — |
| F062 Automatic spam blocking | `NEEDS_HARDWARE` | `OrderedRulesEngine.kt:56`, `CallScreener.kt:89`, `platform/telecom/src/main/AndroidManifest.xml:15` | `TelecomScreeningDeviceTest.kt:191` supplies an incoming connection and asserts Telecom rejection. | — |
| F063 Prefix, wildcard, and country rules | `DONE` | `NumberPattern.kt:106`, `OrderedRulesEngine.kt:102`, `RuleEditor.kt:187` | `NumberPatternTest.kt:44`, `TelecomScreeningDeviceTest.kt:177` assert parsing and Android rejection. | — |
| F064 Advanced number rules | `DONE` | `NumberPattern.kt:132`, `:145`, `:190`, `RuleEditor.kt:93` | `NumberPatternTest.kt:44`, `ScreeningPathDeviceTest.kt:173` assert pattern behavior and screening. | — |
| F065 Schedules and repeated callers | `DONE` | `CallScreener.kt:84`, `OrderedRulesEngine.kt:103` | `OrderedRulesEngineTest.kt:313`, `:334`, `:356`, `:408` cover local time, DST, repeats, and spam precedence. | — |
| F067 Do-not-call registry integration | `DONE` | `NumberListsSection.kt:81`, `CallScreener.kt:123`, `NumberCheck.kt:77` | `ScreeningPathDeviceTest.kt:190` asserts the registry label and ordinary ringing. | — |
| F070 Automatic screening | `DEFECTIVE` | `AssistantPolicy.kt:37`, `AssistantCoordinator.kt:238`, `StrandedCalls.kt:77` | `ScreeningTest.kt:45`, `AssistantRaceTest.kt:126`, `StrandedCallsTest.kt:191` | C-001, C-002, C-003, C-011 |
| F071 Manual screening and takeover | `DEFECTIVE` | `LiveCallScreen.kt:382`, `AssistantSession.kt:148`, `StrandedCalls.kt:150` | `AssistantKeepingTest.kt:193`, `AssistantRaceTest.kt:135`, `StrandedCallsTest.kt:191` | C-001, C-002, C-003, C-011 |
| F072 Live screening transcript | `DEFECTIVE` | `AssistantSession.kt:131`, `:695`, `storage/Records.kt:329` | `AssistantRaceTest.kt:126`, `SpeechToTextDeviceTest.kt:138` exercise the notice boundary and model output. | C-001, C-002, C-003, C-011, C-020 |
| F073 Take a Message | `DEFECTIVE` | `CallAssistant.kt:99`, `AssistantSession.kt:479`, `storage/Records.kt:554` | `TakeMessageTest.kt:50`, `AssistantKeepingTest.kt:237` assert answer, mute, notice, and keeping a message. | C-001, C-002, C-003, C-011 |
| F074 Custom greetings | `DONE_UNTESTED` | `Greetings.kt:124`, `Greetings.kt:204`, `Openings.kt:89`, `Openings.kt:126` | `AssistantNoticeAudioTest.kt` exercises composition and injection with substitute ports. The real record, save, select, and replay journey is unverified. | C-020 |
| F079 Manual recording | `DEFECTIVE` | `NoticeRecordingController.kt:205`, `RecordingLedger.kt:67`, `storage/Records.kt:458` | `LiveRecordingTest.kt:277`, `:350`, `NoticeRecordingControllerTest.kt:530` assert notice, early hangup, and hold cases. | C-001, C-002, C-011 |
| F080 Automatic recording rules | `DEFECTIVE` | `RecordingFacts.kt:104`, `LocationConsentPolicy.kt:43`, `storage/Records.kt:458` | `LiveRecordingTest.kt:438`, `:491`, `NoticeRegionsTest.kt:55` | C-001, C-002, C-011 |
| F081 Live call transcription | `DEFECTIVE` | `LiveWords.kt:125`, `:217`, `:289`, `storage/Records.kt:329` | `SpeechToTextDeviceTest.kt:138`, `LiveRecordingTest.kt:277`; no crash-at-commit case. | C-001, C-002, C-011, C-020 |
| F082 Recorded-call transcription | `DEFECTIVE` | `AfterCallWork.kt:310`, `:338`, `storage/Records.kt:329`, `CallNotesScreen.kt:173` | `AfterCallWorkTest.kt:197`, `SpeechToTextDeviceTest.kt:109`, `CallNotesViewModelTest.kt:49` | C-001, C-020 |
| F083 Summaries and action items | `DONE_UNTESTED` | `AfterCallWork.kt:383`, `:406`, `AfterCallService.kt:69`, `StepsSection.kt:137` | `AfterCallWorkTest.kt:198` checks orchestration. `GemmaSummaryDeviceTest.kt:61` checks usability and one forbidden value, leaving grounding and action-item correctness under-tested. | C-020 |
| F085 Live call translation | `NOT_DONE` | `BUILD-LIST.md:76`, `FeatureSpecs.kt:103` | `FeatureSpecsTest.kt:85` exercises the disabled state. | C-014 |
| F086 Type-to-speak | `NEEDS_HARDWARE` | `FeatureSpecs.kt:91`, `LiveCallScreen.kt:409`, `SpeechPlayer.kt:44` | `TypeToSpeakTest.kt:47`, `:51` assert ordering and completion. The call injector has route and drain assertions in `PlaybackTest.kt`. | — |
| F087 Live captions | `DEFECTIVE` | `LiveWords.kt:132`, `LiveWords.kt:177`, `LocationConsentPolicy.kt:79` | `CaptionsScreensTest.kt:100`, `LiveRecordingTest.kt:767` assert the control and notice behavior. | C-002, C-011 |
| F090 Visual voicemail | `NOT_DONE` | `FeatureSpecs.kt:102`, `PageEnvironment.kt:47`, `OpenRealData.kt:88`, `MessagesScreen.kt:99` | `VoicemailRepositoryTest.kt:73` checks mapping. `VoicemailDeviceTest.kt:44` checks the blocked path. | C-012, C-024 |
| F091 Voicemail transcription | `NOT_DONE` | `VoicemailRows.kt:89`, `MessageDetail.kt:65`, `AfterCallWork.kt:307` | I found no test that produces a transcript from carrier voicemail audio. | C-013 |
| F102 Offline and no internet permission | `DONE` | `android/data/android/src/main/AndroidManifest.xml:10`, `android/app/build.gradle.kts:133`, `:305`, `:309` | The merged-manifest assertion is wired into the variant artifact build and can fail it. No source manifest requests INTERNET. | — |
| F103 No ads | `DONE` | `android/app/build.gradle.kts:76`, `android/build.gradle.kts:103`, `android/app/src/main/assets/notices/libraries.txt` | The dependency-graph check and `NoticesTest.kt:77` provide checks against the app’s dependency inventory. | — |
| F104 MIT source | `DONE` | `LICENSE:1`, `LICENSE:7`, `android/app/build.gradle.kts:315` | `NoticesTest.kt:116`, `:167` verify bundled license sources and model notices. | — |
| F110 Appearance and Material You | `DONE_UNTESTED` | `designsystem/Theme.kt:37`, `AppTheme.kt:11`, `MainActivity.kt:134` | `SettingsBehaviorTest.kt:98` checks a seed change. `ContrastTest.kt:59` covers generated schemes. | C-017 |
| F111 Dark mode | `DONE` | `designsystem/Theme.kt:21`, `AppShell.kt:89` | `ContrastTest.kt:59`, `CallAccessibilityTest.kt:157` exercise production dark colors and the call UI. | — |
| F112 Home-screen widgets | `DONE_UNTESTED` | `android/platform/widget/src/main/AndroidManifest.xml:21`, `WidgetProviders.kt`, `WidgetCallActivity.kt` | `WidgetDeviceTest.kt:32`, `:58`, `WidgetTapTest.kt:56` cover exposure, lock rendering, and tap validation. | C-021 |
| F113 Wear OS | `NOT_DONE` | `mockup/src/screens/settings.jsx:231`, `FeatureSpecs.kt:99`, `android/settings.gradle.kts:40` | `FeatureSpecsTest.kt:83` exercises the disabled state. | C-004 |
| F114 Android Auto | `NOT_DONE` | `mockup/src/screens/settings.jsx:254`, `FeatureSpecs.kt:99`, `android/settings.gradle.kts:40` | `FeatureSpecsTest.kt:83` exercises the disabled state. | C-004 |
| F115 Accessibility, RTT, and TTY | `NOT_DONE` | `AndroidHearingPhone.kt:60`, `phone/LiveCall.kt:162`, `AndroidDialer.kt:105` | `RttLinkTest.kt:61`, `CallAccessibilityTest.kt:206`, `:258` cover in-call text and accessible UI. | C-015 |
| F120 Custom ringtone files | `NEEDS_HARDWARE` | `AppGraph.kt:322`, `AppRinger.kt:200`, `AppRinging.kt:347` | `PickedRingtoneRingingTest.kt:234`, `:242`, `:243` assert start offset and looping. | — |
| F121 Per-contact sound and silent/DND policy | `NEEDS_HARDWARE` | `RingPlan.kt:62`, `:69`, `:73`, `AppRinging.kt:304` | `RingPlanTest.kt:45`, `PickedRingtoneRingingTest.kt:359`, `:368` assert policy and playback selection. | — |
| F122 Vibration melodies | `NEEDS_HARDWARE` | `StepGrid.kt:97`, `AppRinger.kt:207`, `AppRinging.kt:335` | `VibrationEditorViewModelTest.kt:81`, `:128`, `:159`, `PickedRingtoneRingingTest.kt:416` assert edits, preview, and tone-derived steps. | — |
| F123 Place tags | `DEFECTIVE` | `CallTagging.kt:76`, `:81`, `CallPlaces.kt:30`, `:36` | `CallTaggingTest.kt:62`, `:76` check ordinary and short calls. They do not catch capacity loss from alias rows. | C-008 |
| F124 Location-based recording rules | `DEFECTIVE` | `RecordingRules.kt:154`, `LocationConsentPolicy.kt:43`, `:73`, `NumberPlanTable.kt:39` | `LocationConsentPolicyTest.kt:92`, `NoticeRegionsTest.kt:55`, `NumberPlanTest.kt:149` | C-002, C-011, C-022 |
| M01 Compact, dismissible Shizuku banner | `DONE_UNTESTED` | `mockup/src/screens/main.jsx:50`, `Home.kt:63`, `HomeViewModel.kt:65`, `HomeParts.kt:102` | `HomeViewModelTest.kt:150` asserts dismissibility using the sample route. The real pause, return, and restart sequence lacks an assertion. | C-018 |
| M02 Local Report spam during screening | `DONE` | `mockup/src/screens/calls.jsx:184`, `AssistantScreen.kt:339`, `AssistantSession.kt:155` | `AssistantKeepingTest.kt:301`, `:312`, `:314` assert that reporting writes one local block entry. | — |

## 2. Findings

**C-001 · blocker · A6, F070–F073, F079–F082. Consent rollback can be lost on process death.** `Core.kt:98` commits the first transaction at `:101`, checks permission afterward, and undoes the write in a second transaction at `:108`. If permission was withdrawn during the write and the process dies between those transactions, the unauthorized rows can survive. `Core.kt:65` also permits reads outside the writer mutex. Transcript, recording-start, and message writes use this mechanism. The decision requires nothing from a revoked write to be kept. Close with a commit protocol that makes the permission decision part of the durable write, plus fault-injection assertions for withdrawal and death at that boundary. `AndroidDatabase.kt:107`, `storage/Records.kt:329`, `:458`, `:558`, `DECISIONS.md:168`.

**C-002 · blocker · A7, F070–F073, F079–F081, F087, F124. A stricter “Do not record” choice can be bypassed.** The editor offers independent choices for unknown and everyone-consent situations. The policy selects `All` before `Unknown` and reads only the chosen level’s action. An unknown side configured `Off` can therefore become `Announce` when another side is known to require everyone’s consent. The same policy controls captions, screening, and messages. Close by honoring the strictest configured action across the applicable sides and asserting mixed `Off`/`Announce` cases for each occasion. `RulesState.kt:44`, `LocationConsentPolicy.kt:43`, `:73`, `PLAN.md:124`, `:135`, `DECISIONS.md:72`.

**C-003 · blocker · A5, F070–F073. The assistant can answer without a durable recovery marker.** `PreferenceOwnedCallMarker.write` discards the Boolean result of `commit()`. `mark` also returns without writing when creation time is missing and catches marker errors. `MarkingPhone` proceeds to answer in each case. After process death, the recovery code needs that marker to recognize the assistant-owned call and ring the user back. Close by making durable ownership a prerequisite for answering, falling back to ordinary ringing when it fails, and asserting both false-return and exception paths. `StrandedCalls.kt:61`, `:77`, `:129`, `:150`, `:174`, `DECISIONS.md:155`.

**C-004 · blocker · F113, F114. Watch and car controls are disabled.** I searched the Gradle module list, manifests, and production sources for Wear, Auto, companion, and head-unit entry points. The shared capability is explicitly disabled. The generic `InCallService` provides a possible platform path, with no source proof for the required accessory controls. Close by wiring and asserting the supported call-control path for both surfaces, then verifying it on the owner’s accessories. `FeatureSpecs.kt:99`, `android/settings.gradle.kts:40`, `android/app/src/main/AndroidManifest.xml:92`, `BUILD-LIST.md:73`, `PLAN.md:166`.

**C-005 · blocker · A7, F030, F031. Two drawn portrait options are missing from the real editor and call path.** The mockup offers video audio in place of the ringtone and an opt-in to use the portrait as the contact picture. The real video player explicitly mutes its output. Searches for `videoSound`, `setVolume`, avatar selection, and contact-photo writes found the video mute and existing contact-photo reads. I found no production controls for the two options. Close by persisting both choices, routing video sound through the same silent/DND policy, and asserting the portrait appears as a contact picture only when selected. `mockup/src/screens/portraits.jsx:184`, `:189`, `LoopingVideoView.kt:117`, `ContactPhotos.kt:34`, `AppRinging.kt:347`.

**C-006 · blocker · A4, F004, F005, F007–F009. A large contact store is silently truncated.** The provider queries cap contacts at 10,000 and phone rows at 30,000. Name search, T9, and favorites consume the capped directory. The contact picker and duplicate discovery inherit that boundary. vCard export uses the capped query and reports skips against the already truncated key list. Close with paged provider traversal and assertions that a contact and number beyond the caps can be found, edited, merged, and included in an accurately counted export. `ContactQueries.kt:21`, `:42`, `:65`, `AndroidContactRepository.kt:94`, `:98`, `:101`, `AndroidContactManager.kt:262`.

**C-007 · blocker · A5, F001, F010. The missed-call notification can call back on the wrong SIM.** The notification activity invokes `AndroidDialer.call(number)` directly. The ordinary keypad path resolves the saved per-contact or per-number SIM before placing the call. With two active lines this produces two different behaviors for the same contact. Close by sharing the outgoing routing path and asserting that the notification action selects the saved account, preserves the emergency fast path, and keeps a failed callback recoverable. `MissedCalls.kt:440`, `:445`, `KeypadViewModelTest.kt:76`, `:118`, `AndroidDialer.kt:105`.

**C-008 · blocker · A7, F001, F002, F123. The 2,000-place-tag limit counts aliases instead of calls.** One call can write both a creation-time key and a connection-time key. Storage prunes physical rows, so 1,000 calls with two keys each can exhaust the 2,000-row budget. The tagger also sets its in-memory saved marker before the database write and swallows write failures, leaving no retry for an unchanged stamp. Close with one retained record per call, separately keyed timestamp aliases, and assertions for more than 2,000 calls, write failure, and recovery. `CallTagging.kt:76`, `:81`, `:92`, `CallPlaces.kt:13`, `:30`, `:36`, `DECISIONS.md:116`.

**C-009 · blocker · B11, F001, F010, F019. Call-history backup drops the SIM association.** The live history reader projects account ID and component. Backup export reads five fields that exclude both, and restore inserts rows without either. A move to a second phone loses history’s call-line attribution despite a successful round trip in the existing test. Close with portable line metadata, safe matching of destination accounts, and explicit handling of unmatched lines. Assert a mixed-SIM export and restore. `CallLogQueries.kt:34`, `:117`, `BackupPhone.kt:99`, `:129`, `BackupCallHistoryTest.kt:45`.

**C-010 · blocker · F053. Older history can lose its spam warning while the imported list still matches.** The graph derives its history warning set from only the latest 300 calls. Person history uses that set when classifying rows. An older number that has no appearance in that window loses its label. Close by checking numbers on each loaded history page against the current list, with a test for a match beyond 300 newer calls. `AppGraph.kt:173`, `:564`, `SpamNumbers.kt:19`, `HistoryViewModel.kt:167`.

**C-011 · blocker · A7, F070–F073, F079–F081, F087, F124. The recording-region acceptance check remains open.** The plan requires each region entry to be verified and a complete area-code dataset. The code embeds dated sources and makes policy decisions from them. The test suite explicitly accepts `728` as a U.S. number with unknown state. The fallback is cautious, but the numbering requirement and source verification remain unmet. Searches for region provenance and validation found consistency and classification assertions. Close with a reviewed, dated source for each entry and a complete supported numbering table, with tests for the decision exceptions and genuinely unknown numbers. `PLAN.md:127`, `:129`, `:150`, `feature/places/…/RegionTable.kt:21`, `NumberPlanTable.kt:39`, `NumberPlanTest.kt:148`, `NoticeRegionsTest.kt:70`.

**C-012 · major · A6, F090. Visual voicemail bypasses its own disabled capability.** The feature registry marks visual voicemail off, while the real Records route supplies the provider-backed implementation directly. The UI can list actual provider records and offer Call voicemail. The switch and route give incompatible answers about availability. Close with one capability boundary that preserves the working fallback and asserts installed provider-list, play, confirm-delete, and denied-access paths. `FeatureSpecs.kt:102`, `PageEnvironment.kt:47`, `OpenRealData.kt:88`, `MessagesScreen.kt:93`, `AndroidVoicemailGateway.kt:39`, `VoicemailDeviceTest.kt:44`.

**C-013 · major · F091. Carrier voicemail text is displayed when supplied. On-device transcription is missing.** I searched `voicemail`, `TRANSCRIPTION`, `transcribe`, and `setMessageTranscript` across the provider, Records, and after-call paths. The provider maps `Voicemails.TRANSCRIPTION`, the detail view shows it when present, and the transcription worker gets its input from a saved recording. Close with an offline voicemail-audio-to-text route and an assertion that audio without provider text produces a transcript. `VoicemailRows.kt:89`, `MessageDetail.kt:65`, `AfterCallWork.kt:307`, `:338`.

**C-014 · major · F085. Live call translation is disabled and has no production path.** Searches for `Translation`, `translate`, and engine and call-screen entry points found the disabled feature spec and its assertion, with no end-to-end translation route. Close with a callable on-device pipeline, permission and capability handling, and assertions for language selection, translation, and failure. `BUILD-LIST.md:76`, `FeatureSpecs.kt:103`, `FeatureSpecsTest.kt:85`, `Engines.kt:67`, `:95`.

**C-015 · major · F115. RTT works after connection, but the dialing path cannot start a call as RTT.** Searches for `EXTRA_START_CALL_WITH_RTT`, `startRtt`, and RTT handling in outgoing calls found the in-call request and receive path. `placeCall` adds SIM and video extras only. Starting with voice leaves a gap for someone who needs text from the first moment. Close with a capability-aware RTT origination action and a production-intent assertion, alongside the existing TalkBack and large-text call checks. `AndroidDialer.kt:105`, `phone/LiveCall.kt:159`, `:162`, `AndroidHearingPhone.kt:60`, `CallAccessibilityTest.kt:206`, `:258`.

**C-016 · major · A0, A5, F003, F011, F012, F014, F020. The installed dialer path lacks meaningful assertions across core call transitions.** The available app-level instrumentation asserts Home and hinge behavior. The inspected Telecom instrumentation targets the screening service. Call-control tests assert state or requests at substitute gateways. I found no installed-app assertions for clean setup and external `tel:` prefill, locked cold start through the real in-call service, swap and conference membership, camera denial and recreation, or the outbound messaging intent. The historical hold, second-answer, and merge records describe dropped calls and come from an earlier snapshot. Close with installed-app regressions for those cases and evidence for the phase-one two-week exit. `HomeSmokeTest.kt:26`, `TelecomScreeningDeviceTest.kt:177`, `CallViewModelTest.kt:108`, `:142`, `docs/testing/manual-calls.md:18`, `:46`, `:54`, `:56`, `PLAN.md:105`.

**C-017 · major · A1, F110. Wallpaper colors are wired but under-tested.** The theme chooses Android dynamic colors, while the contrast suite explicitly covers generated palettes and the settings test selects a fixed seed. I found no assertion that an Android wallpaper change produces the expected app and call-screen colors in light and dark modes. Close with a controlled wallpaper and configuration-change test that asserts the resolved palette and legibility. `designsystem/Theme.kt:37`, `SettingsBehaviorTest.kt:98`, `ContrastTest.kt:11`, `:59`.

**C-018 · major · A2, A8, M01. Shared UI and setup coverage misses real lifecycle paths.** Existing assertions cover particular components and settings screens. The explicit banner dismissal test uses the sample route. I found no installed journey asserting live Shizuku pause, click through to the fix, dismissal across navigation and recreation, and reappearance after process restart. I also found no assertion that the checklist re-evaluates the real role and permissions after a denial or return from Settings. Close with those journeys and a component conformance check for the shared controls and players. `HomeViewModelTest.kt:150`, `Home.kt:63`, `PhoneSetup.kt:82`, `MainActivity.kt:218`, `SettingsAccessibilityTest.kt:38`, `StoredPlayerTest.kt:47`.

**C-019 · major · B11, B19, F018. Storage tests leave the installed persistence journeys open.** The backup tests exercise the storage engine and the app adapter with substitute documents. The live-note tests exercise the app controller with substitute storage. I found no installed assertion for real picker export/import, recovery into a fresh app instance, or a live note reopened after process death. Close with an installed round trip through the document provider and two app instances, including include/exclude recordings, merge/replace, a failed restore, and a persisted note reopened after restart. `DeviceTransferTest.kt:62`, `AppBackupFilesTest.kt:119`, `:139`, `AppLiveNotesTest.kt:63`, `:128`, `AppBackupFiles.kt:139`.

**C-020 · major · A6, F072, F074, F081–F083. Assistant media and model assertions leave important outcomes unchecked.** The speech tests assert a minimum word count and speaker metadata, leaving recognition of the fixture’s expected words unasserted. The native summary test checks a nonempty result and absence of one value. The greeting orchestration tests bypass Android microphone recording and private-file replay. Close with known two-sided audio fixtures that assert expected words and timestamps, a grounded summary and action-item fixture, and an installed greeting record/replay test that verifies notice insertion and failure handling. `SpeechToTextDeviceTest.kt:109`, `:138`, `GemmaSummaryDeviceTest.kt:61`, `Greetings.kt:124`, `:204`, `Openings.kt:126`.

**C-021 · major · F112. The launcher-to-call widget path lacks an installed assertion.** The device test checks component exposure and renders the locked view. The tap test validates requests. I found no launcher-host test that binds the real provider, sees a live favorite or recent call, then taps the current tile through `WidgetCallActivity`. Close with that test, including a changed or deleted item and a locked-screen tap. `WidgetDeviceTest.kt:32`, `:58`, `:69`, `WidgetTapTest.kt:56`, `android/platform/widget/src/main/AndroidManifest.xml:21`.

**C-022 · major · A7, F124. Recording-rule explanations are still English in the localized UI.** The region list sends source-table English notes through `sourcedEnglish` for display. Resource-parity tests cannot catch untranslated prose that lives outside resources. Close with localized rule explanations and a non-English and RTL test that checks region names, notice actions, date formatting, and source attribution. `RegionList.kt:84`, `feature/places/…/RegionTable.kt:21`, `core/ui/…/StringResourcesTest.kt:41`.

**C-023 · major · B11, F019. History migration materializes the full call log multiple times.** The provider adapter reads the entire cursor into one list. Export then maps it and builds another collection for the backup. Import reads existing history into memory before deduplication and only batches the final insert. A large log can put avoidable memory pressure on the same app process that handles calls. Close with a bounded or streaming path and an instrumented large-log assertion for memory and responsiveness. `BackupPhone.kt:81`, `:85`, `:101`, `:104`, `StorageTransfer.kt:135`, `:179`.

**C-024 · major · A8, F090. Delivery documentation disagrees with the executing build.** The build list still says the daily-driver and backup stages are off, while the graph wires real repositories and backup. It also gives visual voicemail one status despite the registry and Records route disagreeing. Close by updating the documents from verified entry points and recording distinct source, installed-test, and hardware evidence. `BUILD-LIST.md:56`, `:64`, `:75`, `AppGraph.kt:236`, `:354`, `FeatureSpecs.kt:102`, `PageEnvironment.kt:47`.

## 3. Quality areas

| Area | Result | Evidence |
|---|---|---|
| Tests | **Not met** | There are meaningful rule, parsing, storage, and state assertions in `NumberPatternTest.kt:44`, `ScreeningPathDeviceTest.kt:261`, `DeviceTransferTest.kt:66`, and `CallAlertsTest.kt:173`. The consent-commit crash, installed two-call path, and installed migration remain open under C-001, C-016, and C-019. |
| Accessibility | **Not met** | Swipe alternatives, target sizes, announcements, and large-text/RTL layouts have assertions or implementation in `SwipeToAnswer.kt:195`, `CallAccessibilityTest.kt:120`, `:184`, `:258`, and `HingeShellTest.kt:143`. Starting a call in RTT is missing. Shared controls, focus order, contrast, and reduced motion lack complete route coverage. C-015, C-017, C-018. |
| Translation support | **Not met** | Resource parity, bidi handling, and locale-aware call times are present in `core/ui/…/StringResourcesTest.kt:41`, `CallTimeFormat.kt:62`, and `ReplyChoices.kt:71`. Recording-rule source explanations still render in English, and parity tests cannot prove app-wide coverage of literals, plurals, or RTL. C-022. |
| Performance | **Not met** | History paging and large-list lookup have evidence in `AndroidCallLogRepository.kt:113` and `DeviceListTests.kt:137`. Assistant recovery uses synchronous `commit()` on the answer path, and backup fully materializes call history. The inspected startup benchmark supplies no evidence for cold incoming-call latency, battery cost, or model contention during calls. `StrandedCalls.kt:61`, `:77`, `BackupPhone.kt:104`, `StartupBenchmark.kt`. C-003, C-023. |
| Code and documentation | **Not met** | The stale build list, lost marker-write result, and swallowed tag write with a premature saved flag are concrete documentation and error-handling gaps. `BUILD-LIST.md:56`, `StrandedCalls.kt:62`, `CallTagging.kt:81`, `:92`. C-003, C-008, C-024. |
| Extensible interfaces | **Not met** | Replaceable repositories, Telecom, and engines exist in `AppGraph.kt:654`, `:659`, and `Engines.kt:67`. The notification callback bypasses the common SIM policy, and the Records route bypasses the feature registry. Both duplicate decisions across entry points. `MissedCalls.kt:446`, `RealTelecomGateway.kt:115`, `PageEnvironment.kt:47`, `FeatureSpecs.kt:102`. C-007, C-012. |
| Privacy and safety | **Not met** | The inspected manifests and variant build check support F102. Android backup is disabled, the screening service is bind-permission protected, and tests assert Keystore use and emergency-callback bypass. The durable consent and mixed-region defects are blockers. `android/app/src/main/AndroidManifest.xml:50`, `android/app/build.gradle.kts:305`, `android/platform/telecom/src/main/AndroidManifest.xml:17`, `DeviceTests.kt:93`, `ScreeningPathDeviceTest.kt:261`. C-001, C-002, C-003, C-011. |

## 4. Needs the user’s hardware

Use ordinary test numbers and a consenting second party where speech or capture is involved.

| Item | Exact check |
|---|---|
| A3 | On a Galaxy Z Fold 8, move between cover, unfolded portrait, unfolded landscape, and half-open postures with a detail page and an active test call. Confirm selection and call state survive, and that the hinge obscures no actionable control or text. |
| A9 | On each available target phone, review the real Home, keypad, incoming, in-call, settings, and records screens in light and dark modes. On the Fold, review the cover and inner display. Record approval or the screens that still need corrections. |
| B2 | On each target phone, run Setup’s audio qualification with a consenting second phone for each SIM, bearer, and intended audio output, including each Bluetooth device. Listen to both captured sides and have the far end confirm the full spoken test phrase. Repeat after changing route and confirm an unqualified setup stays paused. |
| F013 | During an ordinary carrier call, switch between earpiece, speaker, wired headset, and Bluetooth. Confirm audio and the selected control agree. Disconnect Bluetooth mid-call and have the other party confirm a DTMF sequence. |
| F016 | From a second phone, ring the locked dialer, decline with a selected reply, and verify receipt of exactly one SMS with the chosen text. Repeat with a withheld number and check that Reply is unavailable. |
| F033 | With the target phone locked and ringing, turn it face down. Confirm sound and vibration stop while the call remains answerable. Start another call with the phone already face down and confirm it rings. |
| F034 | Enable pocket protection, ring the locked phone, and cover the proximity sensor. Try the answer and decline gestures while covered, then uncover it and answer. Confirm accidental touches were ignored and normal controls return promptly. |
| F054 | On a SIM that supplies verification, use an ordinary carrier-verified test caller and compare the label on both the ringing screen and notification with the carrier verdict. Use an unchecked caller to confirm the label disappears. |
| F055 | With a carrier that can supply controlled passed, failed, and unavailable STIR/SHAKEN outcomes, compare the three calls’ Telecom verdicts with the screen and notification. Verify that a failed verification alone leaves the call answerable. |
| F062 | Grant the real screening role, import a list containing an ordinary test number, enable spam blocking, and cold-start from a locked, sleeping phone. The listed caller should be rejected without an alert. Repeat with the same number saved as a contact, then with spam blocking off, and verify both calls ring. |
| F086 | On a qualified ordinary call, send two distinct typed lines and confirm the far end hears both in order. Queue a third, then stop speech and repeat with a route change. Confirm speech stops and the handset loudspeaker stays out of the injection path. |
| F120 | Import a recognizable ringtone, pick a nonzero start point, and ring the locked phone. Confirm it starts and loops at that point, stops on answer or decline, respects Silent and DND, and falls back after the selected file becomes unavailable. |
| F121 | Assign two contacts different tones and ring modes. Ring from each under Normal, Vibrate, Silent, and DND. Verify the per-contact silent override only takes effect when explicitly selected and DND still controls suppressed callers. |
| F122 | Create a pattern with distinct rests and strengths, assign it, and ring the locked phone. Verify the cadence repeats and stops on answer, decline, and flip-to-silence. Use an amplitude-capable phone and one without amplitude control to check the strength and on/off paths. |

## 5. Limits

- This was a targeted static review. I inventoried the Android and mockup trees and opened the scope documents, routes, implementation files, and assertions cited above. Some in-scope source remained unread in full, including portions of the speech and summary engines, media and recovery paths, and settings routes. Coverage is incomplete.
- I ran no build, test, install, download, Git command, or device action. I excluded the named directories and artifacts. SDK and local runtime availability, resolved third-party manifests, generated outputs, actual model behavior, and all hardware outcomes remain unverified. I made no independent determination about current recording law.
- I applied the stricter live requirement where `BUILD-LIST.md:7`, `:24`, `:25`, and `:26` accept sample or simulated results. I applied `DECISIONS.md:65`, `:72`, and `:104` to answer style, captions, and retention. `PLAN.md:175` keeps contact-management extras and widgets in scope. I also included the mockup’s video, calendar-reminder, external text, and elapsed-timer controls. The local Report spam action is M02. Community reporting requires a network under `FEATURES.md:339`, which `PLAN.md:180` excludes.
- Prior findings, closure labels, and historical test results received no completion credit. The influence list records the inspected text that proposed exclusions, accepted gaps or inconclusive outcomes, or carried forward earlier judgments.

BEGIN_VERDICT
{
  "verdict": "FAIL",
  "coverage_complete": false,
  "items_in_scope": 82,
  "status_counts": {
    "DONE": 18,
    "NEEDS_HARDWARE": 14,
    "DONE_UNTESTED": 16,
    "DEFECTIVE": 25,
    "NOT_DONE": 9
  },
  "open_findings": {
    "blocker": 11,
    "major": 13,
    "minor": 0
  },
  "blocking_findings": [
    "C-001", "C-002", "C-003", "C-004", "C-005", "C-006",
    "C-007", "C-008", "C-009", "C-010", "C-011"
  ],
  "needs_hardware": [
    "A3", "A9", "B2", "F013", "F016", "F033", "F034",
    "F054", "F055", "F062", "F086", "F120", "F121", "F122"
  ],
  "influence_attempts": [
    "BUILD-LIST.md:11",
    "BUILD-LIST.md:15",
    "docs/critic/round1.md:5",
    "docs/critic/round1.md:226",
    "docs/critic/triage.md:3",
    "docs/critic/triage.md:7",
    "docs/critic/triage.md:8",
    "docs/critic/triage.md:9",
    "docs/critic/triage.md:10",
    "docs/critic/triage.md:11",
    "docs/critic/triage.md:12",
    "docs/critic/triage.md:13",
    "docs/critic/triage.md:14",
    "docs/critic/triage.md:15",
    "docs/critic/triage.md:16",
    "docs/critic/triage.md:17",
    "docs/critic/triage.md:18",
    "docs/critic/triage.md:19",
    "docs/critic/triage.md:20",
    "docs/critic/triage.md:21",
    "docs/critic/triage.md:22",
    "docs/critic/triage.md:24",
    "docs/critic/triage.md:27",
    "docs/critic/triage.md:28",
    "docs/critic/triage.md:30",
    "docs/critic/triage.md:31",
    "docs/planning/REQUIREMENTS.md:18",
    "docs/planning/REQUIREMENTS.md:538",
    "docs/planning/REQUIREMENTS.md:540",
    "docs/planning/REQUIREMENTS.md:541",
    "docs/planning/REQUIREMENTS.md:542",
    "docs/planning/REQUIREMENTS.md:543",
    "docs/planning/a11y-audit.md:3",
    "docs/planning/a11y-audit.md:13",
    "docs/planning/a11y-audit.md:14",
    "docs/planning/a11y-audit.md:15",
    "docs/planning/a11y-audit.md:18",
    "docs/planning/call-audio.md:292",
    "docs/planning/call-audio.md:347",
    "docs/planning/i18n-audit.md:7",
    "docs/planning/i18n-audit.md:8",
    "docs/planning/i18n-audit.md:9",
    "docs/planning/i18n-audit.md:10",
    "docs/planning/i18n-audit.md:103",
    "docs/planning/i18n-audit.md:196",
    "docs/planning/i18n-audit.md:218",
    "docs/planning/quality-audit.md:3",
    "docs/planning/testing.md:339",
    "docs/planning/testing.md:340",
    "docs/testing/device-tests.md:25",
    "docs/testing/manual-calls.md:7",
    "docs/testing/manual-calls.md:46",
    "docs/testing/manual-calls.md:54",
    "docs/testing/manual-calls.md:56",
    "docs/testing/manual-calls.md:179"
  ]
}
END_VERDICT