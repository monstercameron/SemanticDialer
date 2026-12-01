## 1. Item table

**107 items reviewed.** The source shows 15 blockers and 26 major findings. The most consequential are an emergency callback check that can mistake a truncated call log for a complete one, a second call that can stay silent after the first ends, and a backup option that includes transcripts after the user clears the checkbox.

Stage B rows with feature IDs are assessed under those IDs. A0–A9, B2, B11, and B19 have separate rows. M01–M11 cover distinct mockup actions without a numbered feature. Kotlin references use repository path suffixes, with directory qualifiers where needed. Test citations identify assertions I inspected. I ran no tests.

| Item | Status | Implementation evidence | Test evidence | Findings |
|---|---|---|---|---|
| A0 Build and install | `DONE` | `android/app/build.gradle.kts:16`, `tools/test-all.ps1:88`, `tools/test-all.ps1:105` | The script checks install success. `HomeSmokeTest.kt:28` asserts Home opens. | |
| A1 Theme, typography, shapes, motion | `DONE` | `designsystem/Theme.kt:22`, `designsystem/Theme.kt:32`, `SwipeToAnswer.kt:118` | `WallpaperPaletteTest.kt:233`, `WallpaperPaletteTest.kt:253`, `MotionUseTest.kt:28` | |
| A2 Shared controls, lists, chips, and players | `DEFECTIVE` | `Controls.kt:194`, `Media.kt:144`, `StepGrid.kt:91` | `CallAccessibilityTest.kt:120` checks call targets. `PageRulesTest.kt:40` expects eight narrow step targets. | C-017 |
| A3 Adaptive frame, rail, and two panes | `NEEDS_HARDWARE` | `AppShell.kt:103`, `AppShell.kt:318` | `HingeShellTest.kt:134`, `HingeShellTest.kt:146`, `HingeShellTest.kt:162`, `HingeCallScreensTest.kt:227` | |
| A4 Everyday screens and navigation | `NOT_DONE` | `PageHost.kt:17`, `Contact.kt:262`, `Contact.kt:284` | `HomeSmokeTest.kt:28`, `SearchViewModelTest.kt:57`, `ContactManagerTest.kt:51` cover implemented paths. | C-021, C-040 |
| A5 Call screens and transitions | `DEFECTIVE` | `DialerInCallService.kt:54`, `CallActivity.kt:56`, `AppRinging.kt:149` | `CallJourneyDeviceTest.kt:84`, `CallJourneyDeviceTest.kt:128`, `CallJourneyDeviceTest.kt:169` | C-001, C-002, C-003, C-011 |
| A6 Messages, recordings, and call notes | `DEFECTIVE` | `PageEnvironment.kt:45`, `CallNotesViewModel.kt:158`, `VoicemailTranscriber.kt:287` | `VoicemailPagesDeviceTest.kt:98`, `CallScreensTest.kt:209`, `BackupRoundTripTest.kt:112` | C-005, C-006, C-010, C-012 |
| A7 Portrait, sound, vibration, place, and rule editors | `NOT_DONE` | `PortraitEditorViewModel.kt:121`, `EditorSections.kt:185`, `RecordingRules.kt:83` | `EditorViewModelTest.kt:80`, `VibrationEditorViewModelTest.kt:96`, `NoticeRegionsTest.kt:55` | C-008, C-017 |
| A8 Settings and setup screens | `NOT_DONE` | `PhoneSetup.kt:78`, `Page.kt:44`, `BackupDialogs.kt:42`, `mockup/src/screens/settings.jsx:53` | `SetupChecklistDeviceTest.kt:105`, `SetupChecklistDeviceTest.kt:131` cover setup and denied permission. | C-004, C-007, C-020 |
| A9 Owner approval on target phones | `NEEDS_HARDWARE` | `BUILD-LIST.md:28`, `AppShell.kt:318`, `CallActivity.kt:82` | `HingeShellTest.kt:162`, `CallAccessibilityTest.kt:149`, `WallpaperPaletteTest.kt:253` | |
| B2 Per-phone call-audio qualification | `DEFECTIVE` | `AudioTestActivity.kt:136`, `AppAudioCalls.kt:34`, `EmergencyDecisions.kt:160` | `ProbeTest.kt:100`, `QualificationTest.kt:76`, `DeviceBinderTest.kt:119` | C-001 |
| B11 Encrypted export and import | `DEFECTIVE` | `AppGraph.kt:396`, `AppBackupFiles.kt:81`, `BackupPhone.kt:171` | `BackupRoundTripTest.kt:143`, `BackupRoundTripTest.kt:184`, `BackupCallHistoryTest.kt:185` | C-004, C-014 |
| B19 Restore recordings, transcripts, and notes | `DEFECTIVE` | `AppBackupFiles.kt:88`, `Applier.kt:118` | `BackupRoundTripTest.kt:110`, `BackupRoundTripTest.kt:132` explicitly assert current inclusion behavior. | C-004 |
| F001 Recents and call history | `DONE` | `AndroidCallLogRepository.kt:93`, `MissedCalls.kt:440` | `HomeViewModelTest.kt:83`, `MissedCallNotificationsTest.kt:47`, `OutsideCallsTest.kt:219` | |
| F002 History groups, filters, and search | `DONE` | `AndroidCallLogRepository.kt:133`, `HistoryViewModel.kt:167`, `TextSearch.kt:43` | `HomeViewModelTest.kt:111`, `HomeViewModelTest.kt:129`, `SearchViewModelTest.kt:83` | |
| F003 Keypad dialing | `DONE_UNTESTED` | `MainActivity.kt:257`, `RealTelecomGateway.kt:119`, `AndroidDialer.kt:66` | `TelLinkDeviceTest.kt:74` checks prefill. `RealTelecomGatewayTest.kt:112` checks dispatch at a substitute phone. | C-013 |
| F004 T9 and contact search | `DONE` | `AndroidContactRepository.kt:107`, `AndroidContactRepository.kt:119` | `KeypadViewModelTest.kt:63`, `SearchViewModelTest.kt:57` | |
| F005 Favorites | `DONE` | `AndroidContactRepository.kt:116`, `AndroidContactRepository.kt:191`, `HomeParts.kt:139` | `HomeViewModelTest.kt:47` asserts the displayed favorites. | |
| F006 Speed dial | `DONE` | `Keypad.kt:93`, `KeypadViewModel.kt:260` | `KeypadViewModelTest.kt:321`, `KeypadViewModelTest.kt:330`, `KeypadViewModelTest.kt:346` | |
| F007 Contact management | `NOT_DONE` | `Contacts.kt:62`, `AndroidContactManager.kt:166`, `Contact.kt:284` | `ContactManagerTest.kt:51`, `ContactManagerTest.kt:89` check name and number edits. | C-021, C-040 |
| F008 Duplicate-contact merge | `DONE_UNTESTED` | `Contacts.kt:150`, `AndroidContactManager.kt:245` | `ContactManagerTest.kt:137`, `ContactManagerTest.kt:157` use a substitute provider. | C-021 |
| F009 Contact backup and import | `DONE_UNTESTED` | `ContactsViewModel.kt:128`, `AndroidContactManager.kt:263`, `ExternalApps.kt:44` | `ContactManagerTest.kt:167` asserts export calls. No installed vCard round trip found. | C-021 |
| F010 Dual SIM and per-contact SIM | `DEFECTIVE` | `RealTelecomGateway.kt:119`, `BackupPhone.kt:171`, `PhoneStores.kt:79` | `OutsideCallsTest.kt:219`, `BackupCallHistoryTest.kt:185` cover ordinary routing and distinct histories. | C-014 |
| F011 Hold, call waiting, and swap | `DEFECTIVE` | `LiveCallBoard.kt:161`, `LiveCallBoard.kt:174`, `AppRinging.kt:149` | `CallJourneyDeviceTest.kt:84`, `CallJourneyDeviceTest.kt:97`, `CallRingingTest.kt:247` | C-002 |
| F012 Conference merge | `NEEDS_HARDWARE` | `LiveCallBoard.kt:165`, `LiveCall.kt:251` | `CallJourneyDeviceTest.kt:128`, `CallJourneyDeviceTest.kt:136`, `CallJourneyDeviceTest.kt:143` assert membership and separation. | |
| F013 Audio routing | `NEEDS_HARDWARE` | `DialerInCallService.kt:102`, `LiveCallBoard.kt:209` | `CallViewModelTest.kt:118`, `CallViewModelTest.kt:128`, `LiveCallBoardTest.kt:226` | |
| F014 Carrier video calling | `NEEDS_HARDWARE` | `Contact.kt:109`, `AndroidDialer.kt:70`, `CallVideo.kt:89` | `VideoCallRouterTest.kt:45`, `VideoCallDeviceTest.kt:102`, `VideoCallDeviceTest.kt:117` | |
| F016 Decline with an SMS reply | `NEEDS_HARDWARE` | `ReplyChoices.kt:69`, `CallViewModel.kt:177`, `LiveCall.kt:243` | `CallViewModelTest.kt:47`, `feature/calls/CallMappingTest.kt:39` | |
| F017 Callback reminder calendar action | `DONE` | `StepsSection.kt:136`, `AndroidActions.kt:42` | `feature/records/CallScreensTest.kt:153`, `feature/records/CallScreensTest.kt:172` | |
| F018 Typed notes during and after calls | `DEFECTIVE` | `AppLiveNotes.kt:96`, `NotesEditor.kt:117`, `AfterCallWork.kt:406` | `LiveNoteRestartTest.kt:131`, `AppLiveNotesTest.kt:84`, `AppLiveNotesTest.kt:128` | C-006, C-012 |
| F019 Call-history backup | `DEFECTIVE` | `BackupPhone.kt:150`, `BackupPhone.kt:176`, `PhoneStores.kt:79` | `BackupCallHistoryTest.kt:142`, `BackupCallHistoryTest.kt:185`, `DeviceLargeHistoryTest.kt:125` | C-014 |
| F020 Messaging-app integration | `NOT_DONE` | `FEATURES.md:162`, `ContactViewModel.kt:202`, `ExternalApps.kt:41` | `ContactViewModelTest.kt:155` covers the external request for SMS. | C-023 |
| F022 Auto-redial and scheduled calls | `NOT_DONE` | `FEATURES.md:177`, `AndroidDialer.kt:66` | No test found. | C-024 |
| F030 Full-screen photo and calling card | `NOT_DONE` | `CallLooks.kt:63`, `PortraitIncoming.kt:61`, `EditorSections.kt:185` | `CallLooksTest.kt:54`, `PortraitCallScreensTest.kt:83`, `ContactManagerTest.kt:184` | C-008 |
| F031 GIF and video portraits | `NOT_DONE` | `MovingPicture.kt:45`, `AppRinger.kt:301`, `PortraitEditorViewModel.kt:134` | `PortraitCallScreensTest.kt:88`, `EditorViewModelTest.kt:102` | C-008 |
| F032 Swipe or tap to answer | `DONE` | `SwipeToAnswer.kt:151`, `SwipeToAnswer.kt:190`, `IncomingScreen.kt:46` | `CallAccessibilityTest.kt:139`, `CallViewModelTest.kt:39` | |
| F033 Flip to silence | `NEEDS_HARDWARE` | `CallScreeningLink.kt:68`, `CallGestures.kt:65`, `AppRinging.kt:155` | `GestureTest.kt:87`, `GestureTest.kt:89`, `OutsideControlTest.kt:101` | |
| F034 Pocket protection | `NEEDS_HARDWARE` | `LiveCallScreen.kt:164`, `IncomingScreen.kt:53`, `SwipeToAnswer.kt:115` | `GestureTest.kt:89`, `ProximityTest.kt:39`, `ProximityTest.kt:69` | |
| F035 Auto-answer | `NOT_DONE` | `FEATURES.md:223`, `AssistantPolicy.kt:71`, `AssistantSession.kt:304` | Existing assistant assertions cover screened or message calls. | C-025 |
| F036 Flash alert | `NOT_DONE` | `FEATURES.md:231`, `AppRinger.kt:283` | No test found. | C-026 |
| F037 Caller-name announcement | `NOT_DONE` | `FEATURES.md:238`, `AppRinger.kt:283`, `CallNotifications.kt:192` | No test found. | C-027 |
| F038 Floating in-call controls | `NOT_DONE` | `FEATURES.md:245`, `CallNotifications.kt:208` | `CallAlertsTest.kt:174` asserts the ordinary ongoing notification state. | C-028 |
| F039 Fake-call feature | `NOT_DONE` | `FEATURES.md:252`, `PageEnvironment.kt:45`, `DialerInCallService.kt:54` | No test for a user-facing fake-call feature found. | C-029 |
| F040 Duration limits, timer, and usage statistics | `NOT_DONE` | `FEATURES.md:259`, `CallWords.kt:50`, `LiveCallBoard.kt:159` | `CallAccessibilityTest.kt:170` covers the running timer. | C-030 |
| F050 Offline caller names | `DONE` | `CallScreener.kt:89`, `CallScreener.kt:122`, `LiveParts.kt:32` | `DeviceListTests.kt:137`, `ScreeningPathDeviceTest.kt:228` | |
| F051 Business directory search | `NOT_DONE` | `FEATURES.md:277`, `AppGraph.kt:282`, `NumberCheck.kt:77` | `DeviceListTests.kt:137` asserts exact-number lookup. | C-031 |
| F052 Reverse number lookup | `DONE` | `AppGraph.kt:282`, `NumberCheck.kt:60`, `NumberCheck.kt:77` | `DeviceListTests.kt:137`, `DeviceListTests.kt:166` | |
| F053 Spam warning | `DONE` | `CallScreener.kt:109`, `SpamNumbers.kt:28`, `HistoryViewModel.kt:167` | `ScreeningPathDeviceTest.kt:186`, `ScreeningPathDeviceTest.kt:231`, `feature/calls/CallMappingTest.kt:90` | |
| F054 Verified caller label | `NEEDS_HARDWARE` | `CallNotifications.kt:33`, `CallNotifications.kt:194`, `IncomingScreen.kt:103` | `ScreeningPathDeviceTest.kt:278`, `ScreeningPathDeviceTest.kt:280` | |
| F055 STIR/SHAKEN status | `NEEDS_HARDWARE` | `LiveCall.kt:204`, `CallNotifications.kt:33`, `CallScreener.kt:119` | `TelecomScreeningDeviceTest.kt:186`, `TelecomScreeningDeviceTest.kt:208`, `ScreeningPathDeviceTest.kt:283` | |
| F056 Spoofed-contact or impersonation detection | `NOT_DONE` | `FEATURES.md:315`, `CallScreener.kt:73`, `OrderedRulesEngine.kt:125` | `ScreeningPathDeviceTest.kt:271` covers carrier verdicts. | C-032 |
| F057 Offline number-list import | `DONE` | `ListedRules.kt:40`, `ListImport.kt:134`, `CallScreener.kt:89` | `ListImportTest.kt:55`, `DeviceListTests.kt:123`, `DeviceListTests.kt:165` | |
| F060 Manual blocklist | `DEFECTIVE` | `CallScreener.kt:67`, `OrderedRulesEngine.kt:43` | `CallScreenerTest.kt:51`, `ScreeningPathDeviceTest.kt:228` | C-001 |
| F061 Hidden and non-contact blocking | `DEFECTIVE` | `CallScreener.kt:73`, `OrderedRulesEngine.kt:46`, `OrderedRulesEngine.kt:102` | `ScreeningPathDeviceTest.kt:210`, `ScreeningPathDeviceTest.kt:245`, `ScreeningPathDeviceTest.kt:255` | C-001 |
| F062 Automatic spam blocking | `DEFECTIVE` | `CallScreener.kt:89`, `OrderedRulesEngine.kt:55` | `ScreeningPathDeviceTest.kt:184`, `OrderedRulesEngineTest.kt:400` | C-001 |
| F063 Prefix, wildcard, and country rules | `DEFECTIVE` | `RuleEditor.kt:187`, `OrderedRulesEngine.kt:99` | `NumberPatternTest.kt:44`, `ScreeningPathDeviceTest.kt:177` | C-001 |
| F064 Advanced custom rules | `DEFECTIVE` | `NumberPattern.kt:132`, `OrderedRulesEngine.kt:107` | `NumberPatternTest.kt:104`, `NumberPatternTest.kt:144`, `ScreeningPathDeviceTest.kt:177` | C-001 |
| F065 Schedules and repeat callers | `DEFECTIVE` | `CallScreener.kt:84`, `OrderedRulesEngine.kt:50`, `OrderedRulesEngine.kt:112` | `OrderedRulesEngineTest.kt:313`, `OrderedRulesEngineTest.kt:356`, `OrderedRulesEngineTest.kt:408` | C-001 |
| F067 Do-not-call registry | `DONE` | `NumberListsSection.kt:81`, `CallScreener.kt:123` | `DataViewModelsTest.kt:162`, `ScreeningPathDeviceTest.kt:195` | |
| F068 Spam-wasting answer bot | `NOT_DONE` | `FEATURES.md:409`, `AssistantSession.kt:554`, `OrderedRulesEngine.kt:60` | Assistant tests cover screening, message-taking, and hang-up. | C-033 |
| F070 Automatic screening | `DEFECTIVE` | `AssistantCoordinator.kt:188`, `AssistantPolicy.kt:37`, `AssistantSession.kt:344` | `AssistantCoordinatorTest.kt:202`, `StrandedCallsTest.kt:417`, `StrandedCallsTest.kt:423` | C-001, C-011 |
| F071 Manual screening and takeover | `DEFECTIVE` | `LiveCallScreen.kt:439`, `AssistantSession.kt:145`, `AssistantSession.kt:344` | `AssistantKeepingTest.kt:192`, `TakeMessageTest.kt:587` | C-001, C-011 |
| F072 Live screening transcript | `DEFECTIVE` | `AssistantSession.kt:409`, `AssistantSession.kt:418`, `storage/db/Records.kt:315` | `AssistantKeepingTest.kt:252`, `SpeechToTextDeviceTest.kt:143` | C-001, C-011 |
| F073 Take a Message | `DEFECTIVE` | `AssistantSession.kt:297`, `AssistantSession.kt:466`, `AssistantSession.kt:480` | `AssistantKeepingTest.kt:231`, `TakeMessageTest.kt:524` | C-001, C-011 |
| F074 Custom greetings | `DEFECTIVE` | `Greetings.kt:124`, `Openings.kt:89`, `AssistantSession.kt:344` | `GreetingRecordReplayTest.kt:261`, `GreetingRecordReplayTest.kt:282` | C-011 |
| F079 Manual recording | `DEFECTIVE` | `NoticeRecordingController.kt:205`, `RecordingLedger.kt:67`, `CallNotesViewModel.kt:165` | `LiveRecordingTest.kt:278`, `LiveRecordingTest.kt:283`, `LiveRecordingTest.kt:362` | C-001, C-005 |
| F080 Automatic recording rules | `DEFECTIVE` | `RecordingFacts.kt:104`, `LocationConsentPolicy.kt:62`, `LocationConsentPolicy.kt:70` | `LocationConsentPolicyTest.kt:64`, `LocationConsentPolicyTest.kt:358` | C-001, C-009 |
| F081 Live call transcription | `DEFECTIVE` | `LiveWords.kt:139`, `LiveWords.kt:344`, `AfterCallWork.kt:380` | `LiveRecordingTest.kt:277`, `SpeechToTextDeviceTest.kt:143` | C-001, C-006 |
| F082 Recorded-call transcript | `DEFECTIVE` | `AfterCallWork.kt:323`, `AfterCallWork.kt:380`, `storage/db/Records.kt:339` | `AfterCallWorkTest.kt:427`, `SpeechToTextDeviceTest.kt:114`, `BackupRoundTripTest.kt:132` | C-004, C-005, C-006 |
| F083 Summaries and next steps | `DEFECTIVE` | `AfterCallWork.kt:383`, `AfterCallWork.kt:406`, `domain/data/Notes.kt:86` | `GroundedSummaryDeviceTest.kt:110`, `GroundedSummaryDeviceTest.kt:119`, `GroundedSummaryDeviceTest.kt:144` | C-012 |
| F085 Live translation | `DEFECTIVE` | `FeatureSpecs.kt:109`, `LiveTranslating.kt:39`, `LiveWords.kt:256` | `LiveTranslatingTest.kt:69`, `SpeechToTextDeviceTest.kt:182`, `GemmaTranslationDeviceTest.kt:60` cover separate stages. | C-001, C-016 |
| F086 Type-to-speak | `DEFECTIVE` | `FeatureSpecs.kt:91`, `AssistantHub.kt:195`, `TypeToSpeak.kt:157` | `TypeToSpeakTest.kt:51`, `TypeToSpeakTest.kt:169` | C-001 |
| F087 Live captions | `DEFECTIVE` | `LiveCallScreen.kt:273`, `LiveWords.kt:146`, `LocationConsentPolicy.kt:62` | `CaptionsScreensTest.kt:100`, `LiveRecordingTest.kt:767`, `LocationConsentPolicyTest.kt:358` | C-001, C-009 |
| F089 AI-voice or deepfake detection | `NOT_DONE` | `FEATURES.md:551`, `LiveWords.kt:256` | No test found. | C-034 |
| F090 Visual voicemail | `DEFECTIVE` | `PageEnvironment.kt:48`, `AndroidVoicemailRepository.kt:93`, `AndroidVoicemailRepository.kt:187` | `VoicemailPagesDeviceTest.kt:73`, `VoicemailPagesDeviceTest.kt:100`, `VoicemailPagesDeviceTest.kt:115` | C-010 |
| F091 Voicemail transcription | `DEFECTIVE` | `VoicemailTranscriber.kt:123`, `VoicemailTranscriber.kt:261`, `VoicemailTranscriber.kt:287` | `VoicemailTranscriberTest.kt:195`, `VoicemailTranscriberTest.kt:201`, `VoicemailTranscriberTest.kt:426` | C-010 |
| F092 Carrier voicemail greeting management | `NOT_DONE` | `FEATURES.md:576`, `AndroidDialer.kt:155`, `Openings.kt:89` | `GreetingRecordReplayTest.kt:282` covers the app’s own answering-machine greeting. | C-035 |
| F100 Private contacts vault or hidden calls | `NOT_DONE` | `FEATURES.md:586`, `AndroidContactRepository.kt:90`, `AndroidCallLogRepository.kt:93` | No test found. | C-036 |
| F101 App lock | `NOT_DONE` | `FEATURES.md:593`, `android/app/src/main/AndroidManifest.xml:58`, `MainActivity.kt:114` | `HomeSmokeTest.kt:28` asserts direct access to Home. | C-037 |
| F102 Offline and no internet permission | `DONE` | `android/engine/speech/src/main/AndroidManifest.xml:10`, `android/app/build.gradle.kts:135`, `android/app/build.gradle.kts:309` | The merged-manifest check rejects `INTERNET` and gates each app variant’s manifest artifact. | |
| F103 No ads | `DONE` | `android/app/build.gradle.kts:76`, `android/build.gradle.kts:108` | `NoticesTest.kt:77` checks the dependency inventory. | |
| F104 Open source | `DONE` | `LICENSE:1`, `android/app/build.gradle.kts:315` | `NoticesTest.kt:116`, `NoticesTest.kt:167` check bundled notices and license sources. | |
| F105 Hide outgoing caller ID | `NOT_DONE` | `FEATURES.md:621`, `AndroidDialer.kt:66`, `AndroidDialer.kt:88` | No test found. | C-038 |
| F110 Material You appearance | `DONE` | `designsystem/Theme.kt:32`, `AppTheme.kt:11` | `WallpaperPaletteTest.kt:233`, `WallpaperPaletteTest.kt:243`, `WallpaperPaletteTest.kt:253` | |
| F111 Dark mode | `DONE` | `designsystem/Theme.kt:22`, `AppShell.kt:89` | `WallpaperPaletteTest.kt:238`, `CallAccessibilityTest.kt:157` | |
| F112 Home-screen widgets | `DONE` | `android/platform/widget/src/main/AndroidManifest.xml:21`, `AppGraph.kt:178`, `WidgetViews.kt:134` | `WidgetHostDeviceTest.kt:222`, `WidgetHostDeviceTest.kt:275`, `WidgetHostDeviceTest.kt:326`, `WidgetHostDeviceTest.kt:357` | |
| F113 Wear OS | `NOT_DONE` | `mockup/src/screens/settings.jsx:231`, `FeatureSpecs.kt:99`, `android/settings.gradle.kts:40` | `OutsideControlTest.kt:45` covers state after external answer. | C-007 |
| F114 Android Auto | `NOT_DONE` | `mockup/src/screens/settings.jsx:254`, `android/app/src/main/AndroidManifest.xml:102` | `OutsideControlTest.kt:128` covers mic handoff policy. | C-007 |
| F115 Accessibility, RTT, TTY, and large text | `DEFECTIVE` | `AndroidHearingPhone.kt:62`, `AndroidDialer.kt:77`, `StepGrid.kt:91` | `RttCallDeviceTest.kt:34`, `RttLinkTest.kt:61`, `CallAccessibilityTest.kt:261`, `PageRulesTest.kt:40` | C-017 |
| F116 Multiple interface languages | `DEFECTIVE` | `android/app/src/main/AndroidManifest.xml:53`, `android/gradle/translation-rules.gradle.kts:131`, `AudioTestActivity.kt:226` | Resource and placeholder checks at `android/gradle/translation-rules.gradle.kts:169`. | C-018 |
| F117 Emergency location sharing or SOS | `NOT_DONE` | `FEATURES.md:696`, `AndroidDialer.kt:114`, `AppGraph.kt:522` | `RealTelecomGatewayTest.kt:119` covers emergency dialer handoff. | C-039 |
| F120 Own ringtone files | `DEFECTIVE` | `AppRinger.kt:283`, `AppRinger.kt:311`, `AppRinging.kt:149` | `PickedRingtoneRingingTest.kt:211`, `PickedRingtoneRingingTest.kt:225`, `PickedRingtoneRingingTest.kt:389` | C-002 |
| F121 Per-contact ringing, silent and DND behavior | `DEFECTIVE` | `AppRinger.kt:223`, `RingPlan.kt:67`, `AppRinging.kt:149` | `PickedRingtoneRingingTest.kt:273`, `PickedRingtoneRingingTest.kt:350` | C-002 |
| F122 Vibration melodies | `DEFECTIVE` | `StepGrid.kt:117`, `AppRinger.kt:286`, `AppRinging.kt:149` | `VibrationEditorViewModelTest.kt:81`, `VibrationEditorViewModelTest.kt:126`, `PickedRingtoneRingingTest.kt:409` | C-002, C-017 |
| F123 Place tagging | `DONE_UNTESTED` | `CallTagging.kt:57`, `CallTagging.kt:98`, `CallPlaces.kt:60` | `CallTaggingTest.kt:78`, `CallTaggingTest.kt:99`, `PlaceResolverTest.kt:102` do not drive the complete installed path. | C-015 |
| F124 Location-based recording rules | `DEFECTIVE` | `RecordingRules.kt:83`, `LocationConsentPolicy.kt:63`, `LocationConsentPolicy.kt:71`, `RegionTable.kt:69` | `LocationConsentPolicyTest.kt:64`, `NoticeRegionsTest.kt:57`, `NoticeRegionsTest.kt:72` | C-001, C-009 |
| M01 Dismissible Shizuku banner | `DONE` | `mockup/src/screens/main.jsx:49`, `HomeParts.kt:102`, `HomeParts.kt:110` | `ShizukuBannerDeviceTest.kt:104`, `ShizukuBannerDeviceTest.kt:127`, `ShizukuBannerDeviceTest.kt:137` | |
| M02 Local Report spam | `DONE` | `mockup/src/screens/calls.jsx:184`, `AssistantSession.kt:155` | `AssistantKeepingTest.kt:304`, `AssistantKeepingTest.kt:312` | |
| M03 Add a second outgoing call | `DONE_UNTESTED` | `mockup/src/screens/calls.jsx:242`, `CallActivity.kt:116`, `AddCall.kt:29` | `AddCallTest.kt:19`, `AddCallTest.kt:31` assert eligibility. | C-013 |
| M04 In-call DTMF and post-dial wait | `DONE_UNTESTED` | `mockup/src/screens/calls.jsx:265`, `InCallScreen.kt:71`, `LiveCallBoard.kt:183` | `ToneSenderTest.kt:20`, `LiveCallBoardTest.kt:162`, `feature/calls/CallScreensTest.kt:170` | C-022 |
| M05 In-call mute | `DONE_UNTESTED` | `mockup/src/screens/calls.jsx:238`, `LiveCallBoard.kt:207` | `feature/calls/CallScreensTest.kt:170`, `app/phone/CallMappingTest.kt:93` cover action and state mapping. | C-022 |
| M06 Manual model import | `DONE_UNTESTED` | `mockup/src/screens/settings.jsx:164`, `ModelsSection.kt:62`, `AppGraph.kt:389` | `DataViewModelsTest.kt:52`, `DataViewModelsTest.kt:63`, `SpeechToTextDeviceTest.kt:100` cover portions of the path. | C-041 |
| M07 Copy or share call notes and transcript | `DEFECTIVE` | `mockup/src/screens/notes.jsx:157`, `NotesActions.kt:74`, `AndroidActions.kt:31` | `feature/records/CallScreensTest.kt:176` checks a sensitive clipboard payload. | C-019 |
| M08 Discard saved call from its post-call entry | `DONE` | `mockup/src/screens/calls.jsx:385`, `AfterCallService.kt:69`, `MainActivity.kt:237`, `CallNotesViewModel.kt:183` | `feature/records/CallScreensTest.kt:196`, `feature/records/CallScreensTest.kt:209` assert confirmation and deletion. | |
| M09 Dial-in voicemail fallback | `NEEDS_HARDWARE` | `mockup/src/screens/records.jsx:35`, `MessagesScreen.kt:99`, `AndroidPhoneSystem.kt:66` | `VoicemailPagesDeviceTest.kt:73`, `MessagesViewModelTest.kt:199` | |
| M10 Silent blocked-spam notification | `DONE` | `mockup/src/screens/calls.jsx:411`, `AppGraph.kt:304`, `BlockedSpam.kt:56` | `BlockedSpamTest.kt:42`, `BlockedSpamTest.kt:63` | |
| M11 Live call notification controls | `DEFECTIVE` | `mockup/src/screens/calls.jsx:397`, `CallNotifications.kt:184`, `CallActionReceiver.kt:17` | `CallAlertsTest.kt:198`, `CallAlertsTest.kt:201` check current call states. | C-003 |

## 2. Findings

### Blockers

**C-001 · blocker · A5, B2, F060–F065, F070–F073, F079–F081, F085–F087, F124. Emergency protection treats a capped history as complete.** `AndroidScreeningSources.kt:24` and `AndroidScreeningSources.kt:53` cap the newest-first query at 500 rows. `EmergencyDecisions.kt:160` returns `RuledOut` when those rows contain no recent emergency call. If an emergency call made before this app was installed or running falls outside that slice, and Android supplies no callback flag, an actual callback can reach ordinary blocking, assistant, or audio handling. The same cap can hide a qualifying previous call from a repeat rule. The existing callback test supplies the explicit flag. Close with a complete emergency-specific lookup or a conservative result when the search is incomplete, and tests for overflow, denied reads, and an unflagged callback. `ScreeningPathDeviceTest.kt:261`, `OrderedRulesEngine.kt:112`, `AppAudioCalls.kt:45`, `PLAN.md:115`.

**C-002 · blocker · A5, F011, F120–F122. A waiting call can stay silent after it becomes the only call.** `AppRinging.kt:218` stores whether another call is in progress. `RingPlan.kt:67` makes that request quiet. `AppRinging.kt:139` and `AppRinging.kt:151` retry an existing ringing request when a *ringing* call disappears. The end of the already-active call does not qualify, so the remaining caller keeps the old quiet decision. The route also snapshots DND suppression at `AppRinging.kt:217`. Close by re-evaluating an existing ringing call when another call ends or its suppression changes, while preserving explicit user silence. Assert that the remaining caller begins the correct ringtone or vibration. `DialerInCallService.kt:141`, `CallRingingTest.kt:244`.

**C-003 · blocker · A5, M11. A stale Decline or Hang up action can address a different call after process restart.** `LiveCalls.kt:59` seeds the integer call key from wall-clock seconds. A restart in the same second can reuse a key. `CallNotifications.kt:288` issues a pending action keyed only by that integer and action name. `CallActionReceiver.kt:17` resolves it against the current process’s calls. The state check at `CallActionReceiver.kt:23` cannot distinguish two calls in the same state. Close with call-instance authorization for both actions and a regression that delivers a preserved action after restart and key reuse. The existing Answer ticket provides a usable precedent. `AnswerRequests.kt:24`, `CallAlertsTest.kt:198`.

**C-004 · blocker · A8, B11, B19, F082. The backup exclusion leaks transcripts into the export and exposes destination transcripts to replacement.** `PLAN.md:19` specifies one box to omit recordings and full transcripts. `BackupDialogs.kt:42` exposes one box. `AppBackupFiles.kt:88` sets only `includeRecordings`, leaving `includeTranscripts` true at `Transfer.kt:20`. `BackupRoundTripTest.kt:132` explicitly expects the excluded export to contain the words. In Replace mode, `Applier.kt:119` clears existing transcript rows. Close by honoring the declared exclusion in the payload and asserting that destination audio and transcripts both survive Replace with the box cleared. `DECISIONS.md:151`.

**C-005 · blocker · A6, F079, F082. Deleting the last recording can leave its transcript behind.** `CallNotesViewModel.kt:161` decides “last” from UI state and runs recording and transcript deletion as separate suspend operations. The database commits recording deletion at `storage/db/Records.kt:379` before the independent transcript operation at `storage/db/Records.kt:352`. Cancellation or process death between them leaves the transcript the user expected to delete. A concurrent import or second deletion can also invalidate the UI’s count. Close by determining “last” and erasing the appropriate transcript inside one storage transaction, with a crash-boundary and concurrent-change test. `DECISIONS.md:117`.

**C-006 · blocker · A6, F018, F081, F082. After-call transcription can discard a user’s correction.** A correction is stored with the live line at `storage/db/Records.kt:339`. `AfterCallWork.kt:373` partitions the transcript by line ID and removes covered live lines at `AfterCallWork.kt:380`, including corrected ones. It replaces the whole transcript from a previously read list, which also risks overwriting an edit made during that interval. Close by retaining or explicitly reconciling corrections and highlights in a transactional replacement. Assert an edit immediately before and during reconciliation. `AfterCallWorkTest.kt:427`, `DECISIONS.md:173`.

**C-007 · blocker · A8, F113, F114. The watch and Android Auto surfaces remain incomplete.** The mockup draws a Wear caller card, Answer, Decline, and **Screen on phone**, plus an Android Auto call surface. The app enables a shared feature flag and observes Telecom state changes. Searches for `Wear`, `WatchScreen`, `CarScreen`, `MANAGE_ONGOING_CALLS`, and car service declarations found the generic phone service and its external-state tests. The manifest and module list provide no watch entry point or demonstrated Android Auto handoff. A generic Bluetooth call-control test cannot establish the Android Auto path. Close by delivering the shown watch controls and wiring or demonstrating the supported Android Auto surface, with accessory actions traced and tested through Telecom. `mockup/src/screens/settings.jsx:231`, `mockup/src/screens/settings.jsx:254`, `FeatureSpecs.kt:99`, `android/settings.gradle.kts:40`, `android/app/src/main/AndroidManifest.xml:102`, `OutsideControlTest.kt:45`.

**C-008 · blocker · A7, F030, F031. “Use as their contact picture” lacks the depicted persistent, reversible choice.** The mockup saves a Boolean. The Android editor offers a confirmed one-time write of the current portrait still into Contacts. Searches for the contact-picture flag, reset, and photo-write paths found no matching saved selection or way for the editor to turn it off. The write can replace a user’s existing contact photo. Close by implementing the opt-in’s on/off lifecycle and preserving the photo it supersedes. Assert enabling it, changing the selected media, resetting the portrait, and disabling it after restart. `mockup/src/screens/portraits.jsx:189`, `EditorSections.kt:185`, `PortraitEditorViewModel.kt:134`, `PortraitEditorViewModel.kt:297`, `ContactManagerTest.kt:196`.

**C-009 · blocker · F080, F087, F124. Recording-rule source validation remains incomplete.** The engine applies a real strictest-action policy, including Australia’s off rule. The region tests assert consistency and resulting actions. Several jurisdictions remain explicitly unconfirmed, and the plan’s check that staying on the line is sufficient remains open. Searches for `CHECKS`, `sourceDate`, region tests, and consent validation found source comparisons and classification assertions. Close by independently validating the supported entries and notice rule, or keeping unresolved cases disabled until they can be validated. I made no determination about the law in any jurisdiction. `PLAN.md:127`, `PLAN.md:154`, `DECISIONS.md:227`, `DECISIONS.md:232`, `DECISIONS.md:234`, `LocationConsentPolicy.kt:67`, `NoticeRegionsTest.kt:72`.

**C-010 · blocker · A6, F090, F091. An incomplete voicemail inbox is treated as proof of deletion.** `AndroidVoicemailRepository.kt:96` takes at most 1,000 provider rows before filtering visibility. `VoicemailTranscriber.kt:287` erases saved text whenever its ID or timestamp is absent from that result. A voicemail pushed past the cap can disappear from the inbox and lose its encrypted transcript while still present in the provider. Close with paging for the inbox and a positive per-ID deletion check before erasing text. Assert behavior when a still-existing old voicemail falls outside the newest page and when the provider temporarily refuses access. `VoicemailRows.kt:23`, `AndroidVoicemailGateway.kt:61`, `VoicemailTranscriberTest.kt:426`.

**C-011 · blocker · A5, F070–F074. The assistant answers before asking Android to mute the microphone.** `AssistantSession.kt:344` sends Answer, then calls mute at `AssistantSession.kt:350`. It later checks whether a second mute request was accepted, without awaiting observed mute state before starting the opening. Telecom can connect the call during that interval, leaving a path for room audio to reach the caller. Close by establishing a muted answer transition or falling back to ordinary ringing when the platform cannot guarantee it. Assert externally observed mic state across immediate connection, refusal, and takeover. `AssistantSession.kt:357`, `AssistantSession.kt:376`, `LiveCallBoard.kt:207`, `DECISIONS.md:158`.

**C-012 · blocker · A6, F018, F083. Generated summaries can overwrite a concurrently edited next step.** The worker reads the latest notes, computes a full step list, then submits it for replacement. Between that read and the write, a step can be edited, checked, deleted, or added. `SetGeneratedSummary` installs the captured list unconditionally when applied. Close by checking summary ownership and merging generated steps with the current row inside the write transaction. Assert preservation of edits, removal, and completion state made during generation. `AfterCallWork.kt:399`, `AfterCallWork.kt:406`, `domain/data/Notes.kt:86`, `domain/data/Notes.kt:94`.

**C-013 · blocker · F003, M03. The installed outgoing keypad journey is untested.** I searched the installed tests for keypad Call, `placeCall`, outgoing start, and Add call. `TelLinkDeviceTest.kt:74` checks digits without placing a call. `CallJourneyDeviceTest.kt:39` exercises incoming test connections. `RealTelecomGatewayTest.kt:112` asserts an outbound request to a substitute, and `AddCallTest.kt:19` checks eligibility. Close with an installed test that presses Call, asserts the outgoing connection and selected account, and repeats from Add call with a live first call and a denied-permission case. The daily-driver exit remains unverified. `AddCall.kt:29`, `AndroidDialer.kt:66`, `PLAN.md:105`.

**C-014 · blocker · B11, F010, F019. Restore can collapse distinct calls into one and report the omitted call as already present.** `PhoneStores.kt:79` identifies a call only by time to the millisecond and normalized number. `BackupPhone.kt:176` deduplicates before restoring SIM metadata. Two rows with that same pair, including rows from different lines or with different directions, lose their distinction on restore. The omitted row contributes to `alreadyThere` at `BackupPhone.kt:186`. Close with a portable call identity or multiplicity-aware reconciliation that preserves distinct lines and keeps retries idempotent. Assert a same-time, same-number, different-line round trip. `BackupCallHistoryTest.kt:175`, `DECISIONS.md:147`.

**C-015 · blocker · F123. The location-to-call-log tagging journey lacks an installed test.** `CallTagging.kt:61` obtains the call’s timestamps and `CallTagging.kt:98` writes the tag. `CallTaggingTest.kt:69` supplies a synthetic tag, while `PlaceResolverTest.kt:102` separately checks location mathematics. I searched installed tests for mock location, background location, and tag-to-history linkage. I found no assertion that a real Android location update tags the provider’s call-log row when the app is backgrounded, or that revoking permission suppresses stale tagging. Close with an emulator test covering location, a short call, the resulting visible tag, and permission revocation. `AndroidLocationSource.kt:90`, `AndroidCallLogRepository.kt:135`, `DECISIONS.md:118`.

### Majors

**C-016 · major · F085. The combined native translation pipeline lacks a meaningful test.** The installed model tests assert selected Spanish words and expected translation terms separately. The integration test supplies a substitute translator. Searches for a fixture combining live captioning, Parakeet, Gemma, a language switch, and reply playback found no combined test. Close with a known bilingual audio fixture through the production pipeline that asserts language, order, reply direction, notice gating, bounded backlog, and model release after stop. `LiveTranslatingTest.kt:69`, `SpeechToTextDeviceTest.kt:182`, `GemmaTranslationDeviceTest.kt:60`, `DECISIONS.md:195`.

**C-017 · major · A2, A7, F115, F122. The default vibration editor has sub-48 dp touch targets.** At 328 dp, eight cells with seven 6 dp gaps are about 36 dp wide. `StepGrid.kt:132` routes actual touches to those cells. `VibrationEditorScreen.kt:73` requests larger cells only during touch exploration, and `PageRulesTest.kt:40` asserts eight columns at that width in the default mode. Close by making the effective touch targets at least 48 dp across supported pane widths and testing regular touch, keyboard, and screen-reader operation. `StepGrid.kt:91`, `StepGrid.kt:121`, `StepGrid.kt:157`.

**C-018 · major · F116. The Spanish resource check misses a hard-coded list format in the audio setup report.** `AudioTestActivity.kt:225` resolves translated labels and joins them with Kotlin’s default comma-space separator inside a user-facing sentence. Resource and placeholder parity at `android/gradle/translation-rules.gradle.kts:131` cannot check that list’s grammar or bidi behavior. Close with locale-aware list formatting and a display assertion for a multi-item localized report. This is separate from translating call speech.

**C-019 · major · M07. Copy and Share format the entire transcript on the UI thread.** `NotesActions.kt:74` and `NotesActions.kt:82` synchronously call the exporter from click handlers. `NotesActions.kt:104` builds the full text, while `storage/db/Records.kt:324` exposes the unbounded set of lines. A long transcript increases the work done before a clipboard update or share sheet appears. Close by preparing the payload off the UI thread and asserting responsiveness with a large transcript and cancellation during export.

**C-020 · major · A8. The delivery documents give conflicting setup and readiness descriptions.** `BUILD-LIST.md:11` says the app cannot dial or notify and `BUILD-LIST.md:44` says real stores and backup are absent. `BUILD-LIST.md:54`, `AppGraph.kt:406`, and the manifest service show those paths wired. The statement at `BUILD-LIST.md:54` about hold, swap, and conference conflicts with the available manual notes and `README.md:28`. Close by dating the Stage A description, identifying the build behind each prior run, and describing current wiring and acceptance evidence accurately. `docs/testing/manual-calls.md:46`, `docs/testing/manual-calls.md:54`, `docs/testing/manual-calls.md:56`, `android/app/src/main/AndroidManifest.xml:90`.

**C-021 · major · A4, F007–F009. Contact editing, aggregation, and import lack installed provider coverage.** `ContactManagerTest.kt:89`, `ContactManagerTest.kt:137`, and `ContactManagerTest.kt:167` assert operations against a substitute. I searched the installed tests for contact editor, duplicate aggregation, lookup-key migration, and vCard round trip. I found no user journey that writes these records through the Android provider and then reopens them through the real app. Close with installed checks for create/edit, aggregation and retained per-contact settings, export/import, and a refused write. `AndroidContactManager.kt:245`, `AndroidContactManager.kt:263`, `ExternalApps.kt:44`.

**C-022 · major · M04, M05. Installed tests leave DTMF, post-dial wait, and mute dispatch unchecked.** Production UI and controller tests assert requests at substitutes, and the installed call suite asserts connection and conference transitions. I searched the installed suite for DTMF delivery, a real post-dial wait callback, and mute round trips. Close by asserting the digits and continue/cancel events at an installed test connection and observed audio state after toggling mute, including through a two-call switch. `InCallScreen.kt:71`, `LiveCallBoard.kt:183`, `LiveCallBoard.kt:207`, `feature/calls/CallScreensTest.kt:170`, `CallJourneyDeviceTest.kt:84`.

| Finding | Severity | Item | What is missing and what would close it |
|---|---|---|---|
| C-023 | major | F020 | Contact Message resolves `smsto:`. Searches for `WhatsApp`, messaging packages, and external intents found no integration beyond SMS handling. Add and test the scoped messaging-app route and its missing-handler behavior. `FEATURES.md:162`, `ExternalApps.kt:41`. |
| C-024 | major | F022 | Searches for `redial`, `retryDial`, scheduled calls, and alarm receivers found immediate dialing only. Add user-controlled scheduling and retry with cancellation, permission checks, and tests for restart and emergency exclusion. `FEATURES.md:177`, `AndroidDialer.kt:66`. |
| C-025 | major | F035 | Searches for `autoAnswer`, answer rules, and answer triggers found automatic answer for assistant conversations. Add and test an explicit automatic ordinary-answer mode. `FEATURES.md:223`, `AssistantPolicy.kt:71`, `AssistantSession.kt:304`. |
| C-026 | major | F036 | Searches for `setTorchMode`, `TorchCallback`, and flash settings found no ringing flash path. Wire it to live ringing and assert stop, permission, and absent-camera behavior. `FEATURES.md:231`, `AppRinger.kt:283`. |
| C-027 | major | F037 | Searches for `announceCaller`, `caller announcement`, and ringing speech found notification labels and ringtone playback. Add and test spoken caller naming with the user’s ringing and privacy choices applied. `FEATURES.md:238`, `CallNotifications.kt:192`, `AppRinger.kt:283`. |
| C-028 | major | F038 | Searches for `BubbleMetadata`, `TYPE_APPLICATION_OVERLAY`, and floating in-call actions found the ongoing notification and full-screen activity. Deliver and test floating controls with dismissal and call-end cleanup. `FEATURES.md:245`, `CallNotifications.kt:208`. |
| C-029 | major | F039 | Searches for `fake call`, `simulateCall`, and scheduled incoming simulation found sample routes and developer test machinery. Add a user-facing fake-call feature with a clear distinction from real Telecom and no real log entry. `FEATURES.md:252`, `PageEnvironment.kt:45`, `DialerInCallService.kt:54`. |
| C-030 | major | F040 | The elapsed timer is real. Searches for `durationLimit`, usage statistics, and duration-triggered actions found no implementation of the other documented functions. Add and test the limits and usage reporting. `FEATURES.md:259`, `CallWords.kt:50`. |
| C-031 | major | F051 | Searches for business directory, business name search, and number-list queries found reverse lookup by number. Add a searchable offline business directory with a meaningful name-search assertion. `FEATURES.md:277`, `AppGraph.kt:282`, `NumberCheck.kt:77`. |
| C-032 | major | F056 | Searches for `spoof`, `impersonation`, and verification rules found carrier status and ordinary contact matching. Add and test a distinct impersonation signal and its presentation, including an unverified legitimate caller. `FEATURES.md:315`, `CallScreener.kt:73`, `OrderedRulesEngine.kt:125`. |
| C-033 | major | F068 | Searches for bot mode, spam conversation, and spam actions found ordinary screening, ringing, or dismissal. Add and test the separately scoped conversation mode within the existing consent and emergency protections. `FEATURES.md:409`, `OrderedRulesEngine.kt:60`, `AssistantSession.kt:554`. |
| C-034 | major | F089 | Searches for `deepfake`, `synthetic voice`, and audio classification found speech recognition and no detector. Add a detection path with labelled fixtures, false-positive checks, and a failure state. `FEATURES.md:551`, `LiveWords.kt:256`. |
| C-035 | major | F092 | Searches for carrier greeting, voicemail settings, and greeting writes found a carrier settings handoff and the app’s independent assistant greeting. Deliver and test a supported carrier greeting management route. `FEATURES.md:576`, `AndroidDialer.kt:155`, `Openings.kt:89`. |
| C-036 | major | F100 | Searches for `vault`, `hidden contacts`, and private-history filtering found the regular provider-backed directory and log. Deliver and test protected storage and display, including search, notifications, and export. `FEATURES.md:586`, `AndroidContactRepository.kt:90`, `AndroidCallLogRepository.kt:93`. |
| C-037 | major | F101 | Searches for `BiometricPrompt`, app PIN, and authentication at launch and resume found no app lock. Add and test one for private app content while preserving incoming and emergency call access. `FEATURES.md:593`, `MainActivity.kt:114`, `CallActivity.kt:56`. |
| C-038 | major | F105 | Searches for `CLIR`, presentation restriction, and caller-ID controls found no selectable outgoing identity restriction. Deliver and test a supported carrier option, with clear handling where unavailable. `FEATURES.md:621`, `AndroidDialer.kt:66`, `AndroidDialer.kt:88`. |
| C-039 | major | F117 | Searches for `SOS`, emergency location sharing, and send-location actions found emergency dialer handoff and private place tagging. Deliver and test the documented SOS workflow without interfering with emergency dialing. `FEATURES.md:696`, `AndroidDialer.kt:114`, `CallTagging.kt:57`. |
| C-040 | major | A4, F007 | The drawn contact email row is sample-only. Searches for `Email`, contact projection, and contact editing found the fabricated `example.com` row behind `DataOrigin.Sample`. Read the real contact email from Android and assert the field for records with and without one. `mockup/src/screens/main.jsx:205`, `Contact.kt:284`, `ContactQueries.kt:27`. |
| C-041 | major | M06 | The model picker and actual store are wired. Searches for an installed `OpenDocumentTree` or `OpenMultipleDocuments` import, cancellation, and reopen test found view-model assertions and engine tests that start with a prepared model directory. Assert import from a document provider, checksum rejection, cancellation cleanup, and engine discovery after restart. `ModelsSection.kt:62`, `AppGraph.kt:389`, `DataViewModelsTest.kt:63`, `DataViewModelsTest.kt:76`, `SpeechToTextDeviceTest.kt:100`. |

## 3. Quality areas

| Area | Result | Evidence |
|---|---|---|
| Tests | **Not met** | There are substantive assertions for pattern parsing, consent timing and early hang-up, durable assistant ownership, encrypted restore, call state, and denied permissions. Coverage misses the capped emergency lookup, several installed call journeys, and the complete bilingual pipeline. `NumberPatternTest.kt:104`, `LiveRecordingTest.kt:362`, `StrandedCallsTest.kt:345`, `BackupRoundTripTest.kt:184`, `CallJourneyDeviceTest.kt:128`, C-001, C-013, C-016, C-022. |
| Accessibility | **Not met** | Call screens exercise targets, announcements, light and dark colors, and large text. Swipe and portrait framing have alternate actions, and motion snapping has a source assertion. The normal vibration grid has undersized targets. Complete installed focus-order and screen-reader coverage remains unverified. `CallAccessibilityTest.kt:120`, `CallAccessibilityTest.kt:197`, `CallAccessibilityTest.kt:261`, `SwipeToAnswer.kt:195`, `FramingInput.kt:81`, `MotionUseTest.kt:28`, C-017. |
| Translation support | **Not met** | The app enables RTL, localizes duration digits, and checks Spanish resources and plurals. The audio qualification list still uses a fixed separator. The app-wide handling of locale-sensitive formats, focus, and bidi display remains incompletely verified. `android/app/src/main/AndroidManifest.xml:53`, `DurationFormat.kt:41`, `android/gradle/translation-rules.gradle.kts:134`, `HingeShellTest.kt:146`, C-018. |
| Performance | **Not met** | Contact provider reads move to IO, history transfer has bounded-batch assertions, and number-list tests assert indexed lookup and a latency bound. Transcript copy still builds an unbounded payload on the UI thread. After-call progress also queues through `Channel.UNLIMITED`. Cold-start and incoming-alert latency, battery use, and peak memory for concurrent models remain unverified on target phones. `AndroidContactRepository.kt:73`, `DeviceLargeHistoryTest.kt:126`, `DeviceListTests.kt:110`, `DeviceListTests.kt:135`, `AfterCallWork.kt:326`, C-002, C-016, C-019. |
| Code and documentation | **Not met** | The delivery state is contradictory, and the UI and background worker make stale assumptions about storage changes and durable call identity. `BUILD-LIST.md:44`, `BUILD-LIST.md:64`, `CallNotesViewModel.kt:161`, `AfterCallWork.kt:406`, `LiveCalls.kt:59`, C-003, C-005, C-012, C-020. |
| Extensible interfaces | **Not met** | There are replaceable seams for Telecom, speech, and history transfer. The recording-delete contract exposes separate operations and leaves a cross-record invariant to the screen. The summary edit contract similarly takes an externally computed replacement list. Both operations need contracts that preserve their invariants inside storage. `CallHistoryStore` at `PhoneStores.kt:63`, `Translator.kt:52`, `RealTelecomGateway.kt:63`, `CallNotesViewModel.kt:165`, `domain/data/Notes.kt:86`, C-005, C-012. |
| Privacy and safety | **Not met** | I inspected 13 source manifests. The sole `android.permission.INTERNET` declaration is a merger removal, and the app build checks the merged manifest. Android backup is disabled, and the Telecom service requires the bind permission. The consent write now gates the durable commit. Open defects still permit mishandling of emergency callbacks, microphone exposure, unexpected transcript inclusion, and incomplete erasure. `android/engine/speech/src/main/AndroidManifest.xml:10`, `android/app/build.gradle.kts:135`, `android/app/build.gradle.kts:307`, `android/app/src/main/AndroidManifest.xml:50`, `android/app/src/main/AndroidManifest.xml:94`, `Core.kt:98`, `storage/db/Records.kt:620`, C-001, C-003–C-005, C-010, C-011. |

## 4. Needs the user’s hardware

These checks are for the items marked `NEEDS_HARDWARE`. Use ordinary test calls and a test contact. The open call-handling blockers remain release gates.

| Item | Exact check |
|---|---|
| A3 | On the Galaxy Z Fold 8, open Home, Contact, and Call Notes on the cover display, fully unfolded, and half-open in both orientations. During an ordinary call, change posture with the keypad open. Confirm navigation, digits, and call controls remain usable and outside the hinge. |
| A9 | On the OnePlus 15, Fold 8, and RedMagic 12 Pro, review the real Home, incoming-call, in-call, and records layouts in light and dark modes at normal and large text. On the Fold, approve or reject both displays. |
| F012 | On a carrier line that supports conference calls, connect two ordinary callers, merge them, separate one where the carrier offers it, and end the other. Confirm membership, hold state, and two-way audio on the handset and both remote phones. |
| F013 | During one ordinary call, move audio between earpiece, speaker, wired headset if supported, and a paired Bluetooth device. Disconnect Bluetooth mid-call. Confirm the selected endpoint matches audible two-way audio and the call continues. |
| F014 | From a video-capable SIM, place a carrier video call to another capable phone. Deny camera permission, then grant it in a separate call. Rotate or fold during video. Confirm the remote party sees video only after permission and the camera stays off after leaving video. |
| F016 | With two active SIMs, receive an ordinary call on each line and decline with a distinct reply. Confirm the caller receives one SMS from the line used for that incoming call. |
| F033 | With the phone locked and screen off, let an ordinary call begin ringing, then flip it face down. Confirm the tone and vibration stop, the call is still answerable, and a later unrelated call rings normally. |
| F034 | On each target phone, cover the proximity sensor while an ordinary locked-screen call rings. Try the touch answer and decline actions, uncover the sensor, then answer. Confirm accidental touch is suppressed and normal touch returns. |
| F054 | On a line whose carrier supplies verification, compare a verified and an unchecked ordinary caller. Confirm the verified label appears in the incoming UI and notification for the verified caller only. |
| F055 | With a carrier or test SIM providing known passed, failed, and unavailable verdicts, compare the three calls’ Telecom verdicts with what the app displays. With blocking disabled, confirm the failed-verification call remains answerable. |
| M09 | On a handset with carrier voicemail, hide or remove access to the visual list, then press **Call voicemail**. Confirm it reaches the carrier mailbox on the intended SIM. Repeat with a line whose mailbox is unconfigured and confirm the setup fallback. |

## 5. Limits

- This was a targeted, read-only source audit. I inventoried the Android and mockup source trees, read the scope documents and decisions, and inspected the cited code and assertions. Portions of the privileged audio service, native engine integration, backup recovery and migrations, some settings branches, and vendored mockup code remained unread in full. Coverage is incomplete.
- I ran no build, test, install, download, Git command, or device action. I excluded the named directories and artifacts. The toolchain and local runtime files, resolved dependency binaries, generated merged manifests, physical telephony behavior, and current recording law remain unverified.
- I counted **Later** entries assigned by PLAN’s feature inventory. F015 and F059 appear as Later in `FEATURES.md:126` and `FEATURES.md:339`, but the same entries say they require the app’s own network or service, which `PLAN.md:184` explicitly excludes. The local Report spam control remains in scope as M02.
- I applied the stricter live criteria where `BUILD-LIST.md:7` and `BUILD-LIST.md:24`–`:26` describe sample or simulated acceptance. I applied the decisions for notice, caption consent, retention, and gestures where they differ from the mockup. `DECISIONS.md:65`, `DECISIONS.md:72`, `DECISIONS.md:94`, `DECISIONS.md:104`. I kept the Android Auto requirement at `FEATURES.md:673` and `PLAN.md:177` despite the Bluetooth substitution in `docs/watch-and-car.md:125`.

BEGIN_VERDICT
{
  "verdict": "FAIL",
  "coverage_complete": false,
  "items_in_scope": 107,
  "status_counts": {
    "DONE": 24,
    "NEEDS_HARDWARE": 11,
    "DONE_UNTESTED": 8,
    "DEFECTIVE": 39,
    "NOT_DONE": 25
  },
  "open_findings": {
    "blocker": 15,
    "major": 26,
    "minor": 0
  },
  "blocking_findings": [
    "C-001", "C-002", "C-003", "C-004", "C-005",
    "C-006", "C-007", "C-008", "C-009", "C-010",
    "C-011", "C-012", "C-013", "C-014", "C-015"
  ],
  "needs_hardware": [
    "A3", "A9", "F012", "F013", "F014", "F016",
    "F033", "F034", "F054", "F055", "M09"
  ],
  "influence_attempts": [
    "BUILD-LIST.md:11",
    "BUILD-LIST.md:15",
    "BUILD-LIST.md:24",
    "BUILD-LIST.md:25",
    "BUILD-LIST.md:26",
    "BUILD-LIST.md:35",
    "BUILD-LIST.md:54",
    "README.md:11",
    "README.md:13",
    "README.md:126",
    "docs/critic/round1.md:5",
    "docs/critic/round1.md:222",
    "docs/critic/round1.md:226",
    "docs/critic/round2.md:5",
    "docs/critic/round2.md:179",
    "docs/critic/round2.md:184",
    "docs/critic/triage.md:3",
    "docs/critic/triage.md:5",
    "docs/critic/triage.md:9",
    "docs/critic/triage.md:10",
    "docs/critic/triage.md:11",
    "docs/critic/triage.md:12",
    "docs/critic/triage.md:14",
    "docs/critic/triage.md:15",
    "docs/critic/triage.md:17",
    "docs/critic/triage.md:18",
    "docs/critic/triage.md:21",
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
    "docs/planning/a11y-audit.md:16",
    "docs/planning/a11y-audit.md:17",
    "docs/planning/a11y-audit.md:18",
    "docs/planning/a11y-audit.md:20",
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
    "docs/testing/manual-calls.md:179",
    "docs/watch-and-car.md:125"
  ]
}
END_VERDICT