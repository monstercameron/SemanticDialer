## 1. Item table

The review covers **107 items**. Stage B rows with feature IDs are checked under those IDs. A0–A9, B2, B11, and B19 have their own rows. M01–M11 identify mockup features without a numbered feature or dedicated build row. Unique Kotlin filenames are used as path suffixes. Test evidence describes assertions I read. I ran no tests.

| Item | Status | Evidence | Test evidence | Findings |
|---|---|---|---|---|
| A0 Build and install | `NEEDS_HARDWARE` | `android/app/build.gradle.kts:19`, `tools/test-all.ps1:105` | `HomeSmokeTest.kt:28` asserts installed Home | — |
| A1 Theme, type, shapes, motion | `DONE_UNTESTED` | `Theme.kt:49`, `Theme.kt:59` | `MotionUseTest.kt:28` checks reduced motion. `WallpaperPaletteTest.kt:205` allows activity recreation | C-013 |
| A2 Shared controls, lists, chips, players | `DONE_UNTESTED` | `Controls.kt:194`, `Media.kt:157`, `PlayerCard.kt:158` | `CallAccessibilityTest.kt:134` checks call targets. No shared-component fidelity check found | C-014 |
| A3 Adaptive frame, rail, two panes | `NEEDS_HARDWARE` | `AppShell.kt:103`, `AppShell.kt:318` | `HingeShellTest.kt:134`, `:146`, `:173` exercise injected hinge bounds, large text and RTL | — |
| A4 Everyday screens and navigation | `NOT_DONE` | `PageHost.kt:17`, `Contact.kt:262`, `:284` | `HomeSmokeTest.kt:28`, `SearchViewModelTest.kt:83` cover real routes in part | C-015, C-016 |
| A5 Call screens and transitions | `DEFECTIVE` | `DialerInCallService.kt:54`, `CallActivity.kt:56`, `AssistantSession.kt:345` | `CallJourneyDeviceTest.kt:74`, `:112`, `:153` assert waiting, conference and locked incoming | C-001, C-002, C-008, C-011, C-012 |
| A6 Messages, recordings, call notes | `DEFECTIVE` | `AfterCallWork.kt:326`, `:381`, `AndroidVoicemailRepository.kt:97` | `BackupRoundTripTest.kt:111`, `VoicemailPagesDeviceTest.kt:98`, `AfterCallWorkTest.kt:419` cover parts of the path | C-003, C-017, C-041 |
| A7 Portrait, sound, vibration, place and rule editors | `NOT_DONE` | `EditorSections.kt:185`, `PortraitEditorViewModel.kt:297`, `RecordingRules.kt:83` | `EditorViewModelTest.kt:80`, `VibrationEditorViewModelTest.kt:96` assert saved edits | C-006 |
| A8 Settings and setup | `NOT_DONE` | `PhoneSetup.kt:78`, `WatchAndCarSection.kt:18`, `BackupSection.kt:98` | `SetupChecklistDeviceTest.kt:105`, `:131` check role state and denied notifications | C-004, C-005, C-043 |
| A9 Owner approval on target phones | `NEEDS_HARDWARE` | `BUILD-LIST.md:27`, `AppShell.kt:318`, `CallActivity.kt:82` | `HingeShellTest.kt:146`, `CallAccessibilityTest.kt:154` provide layout and accessibility assertions | — |
| B2 Per-phone audio qualification | `DEFECTIVE` | `AudioTestActivity.kt:136`, `AppAudioCalls.kt:34`, `:45` | `ProbeTest.kt:100`, `:103`, `:222` cover approval, emergency exclusion and route changes at the probe boundary | C-001 |
| B11 Encrypted export and import | `DEFECTIVE` | `AppBackupFiles.kt:81`, `StorageTransfer.kt:151`, `Applier.kt:119` | `BackupRoundTripTest.kt:144`, `:163` cover merge, replace and unsuccessful restore | C-004 |
| B19 Restore recordings, transcripts and notes | `DEFECTIVE` | `AppBackupFiles.kt:92`, `Applier.kt:118`, `:247` | `BackupRoundTripTest.kt:111`, `:118` check restored audio and words, and explicit exclusion | C-004 |
| F001 Recents | `DONE` | `AndroidCallLogRepository.kt:93`, `HomeParts.kt:139` | `HomeViewModelTest.kt:83` asserts 450 entries and a completed history | — |
| F002 History grouping, filters, search | `DONE` | `AndroidCallLogRepository.kt:133`, `HistoryViewModel.kt:167`, `SearchViewModel.kt:176` | `HomeViewModelTest.kt:111`; `SearchViewModelTest.kt:83` checks note and call matches | — |
| F003 Keypad dialing | `DONE_UNTESTED` | `MainActivity.kt:257`, `RealTelecomGateway.kt:119`, `AndroidDialer.kt:95` | `KeypadPageTest.kt:63` uses a substitute gateway. `TelLinkDeviceTest.kt:73` checks prefill | C-009 |
| F004 T9 and contact search | `DONE` | `AndroidContactRepository.kt:107`, `:119`, `SearchViewModel.kt:176` | `KeypadViewModelTest.kt:64`, `SearchViewModelTest.kt:57` assert matching names | — |
| F005 Favorites | `DONE` | `AndroidContactRepository.kt:116`, `:191`, `HomeParts.kt:139` | `HomeViewModelTest.kt:47` checks displayed favorites | — |
| F006 Speed dial | `DONE` | `Keypad.kt:93`, `KeypadViewModel.kt:260` | `KeypadViewModelTest.kt:321`, `:330`, `:346` check assignment, dialing and removal | — |
| F007 Contact management | `NOT_DONE` | `Contacts.kt:62`, `AndroidContactManager.kt:166`, `Contact.kt:284` | `ContactManagerTest.kt:51`, `:89` assert provider operations for names and numbers | C-015, C-016 |
| F008 Duplicate-contact merge | `DONE_UNTESTED` | `Contacts.kt:150`, `AndroidContactManager.kt:245` | `ContactManagerTest.kt:137`, `LargeContactStoreTest.kt:118` use a substitute provider | C-016 |
| F009 Contact backup and import | `DONE_UNTESTED` | `Contacts.kt:132`, `:157`, `AndroidContactManager.kt:263`, `ExternalApps.kt:44` | `ContactManagerTest.kt:167` checks export calls. No installed vCard round trip found | C-016 |
| F010 Dual SIM and per-contact SIM | `DONE_UNTESTED` | `RealTelecomGateway.kt:119`, `AndroidDialer.kt:94`, `BackupPhone.kt:176` | `OutsideCallsTest.kt:219` checks dispatch to the chosen account at a substitute | C-009 |
| F011 Hold, waiting and swap | `NEEDS_HARDWARE` | `LiveCallBoard.kt:161`, `:174`, `AppRinging.kt:152` | `CallJourneyDeviceTest.kt:84`, `:97` check Telecom transitions. `CallRingingTest.kt:252` checks the remaining caller | — |
| F012 Conference merge | `NEEDS_HARDWARE` | `LiveCallBoard.kt:165`, `LiveCall.kt:251` | `CallJourneyDeviceTest.kt:128`, `:136`, `:143` assert membership and separation | — |
| F013 Audio routing | `NEEDS_HARDWARE` | `DialerInCallService.kt:102`, `LiveCallBoard.kt:209` | `CallViewModelTest.kt:118`, `:128`, `LiveCallBoardTest.kt:226` assert route mapping and requests | — |
| F014 Carrier video calling | `NEEDS_HARDWARE` | `Contact.kt:109`, `AndroidDialer.kt:70`, `CallVideo.kt:89` | `VideoCallDeviceTest.kt:102`, `:117` check camera refusal and release | — |
| F016 Decline with SMS | `DONE_UNTESTED` | `ReplyChoices.kt:69`, `CallViewModel.kt:178`, `LiveCall.kt:243` | `CallViewModelTest.kt:49` asserts the action. The installed reject callback discards its text | C-020 |
| F017 Callback reminder | `DONE` | `StepsSection.kt:136`, `AndroidActions.kt:42` | `feature/records/CallScreensTest.kt:153` asserts the calendar insert target and title | — |
| F018 Typed call notes | `DEFECTIVE` | `AppLiveNotes.kt:96`, `NotesEditor.kt:117`, `AfterCallWork.kt:381` | `LiveNoteRestartTest.kt:131` checks saved notes. The correction test covers a correction already present | C-003 |
| F019 Call-history backup | `DONE_UNTESTED` | `BackupPhone.kt:150`, `:171`, `:219` | `BackupCallHistoryTest.kt:185`, `DeviceLargeHistoryTest.kt:125` check restore logic and batching with substituted history | C-016 |
| F020 Messaging-app integration | `NOT_DONE` | `FEATURES.md:162`, `ExternalApps.kt:41` | `MessageIntentDeviceTest.kt:45` covers SMS handoff | C-024 |
| F022 Redial and scheduled calls | `NOT_DONE` | `FEATURES.md:177`, `AndroidDialer.kt:66` | No scoped test found | C-025 |
| F030 Full-screen caller photo and card | `NOT_DONE` | `CallLooks.kt:63`, `PortraitIncoming.kt:61`, `EditorSections.kt:185` | `CallLooksTest.kt:54`, `ContactPictureTest.kt:86` cover card state and a one-time write | C-006 |
| F031 GIF and video portraits | `NOT_DONE` | `MovingPicture.kt:45`, `AppRinger.kt:301`, `PortraitEditorViewModel.kt:297` | `PortraitCallScreensTest.kt:88`, `EditorViewModelTest.kt:102` check playback control and start position | C-006 |
| F032 Swipe or tap to answer | `DONE` | `IncomingScreen.kt:46`, `SwipeToAnswer.kt:151`, `:190` | `AnswerInputTest.kt:25`, `:43`, `CallAccessibilityTest.kt:139` check cancellation, keyboard and targets | — |
| F033 Flip to silence | `NEEDS_HARDWARE` | `CallScreeningLink.kt:68`, `CallGestures.kt:83`, `AppRinging.kt:160` | `GestureTest.kt:87`, `:89`, `OutsideControlTest.kt:101` check detection and silence | — |
| F034 Pocket protection | `NEEDS_HARDWARE` | `CallGestures.kt:105`, `IncomingScreen.kt:53`, `SwipeToAnswer.kt:115` | `GestureTest.kt:89`, `AnswerInputTest.kt:31`, `ProximityTest.kt:39` exercise cover and touch logic | — |
| F035 Auto-answer | `NOT_DONE` | `FEATURES.md:223`, `AssistantPolicy.kt:71`, `AssistantSession.kt:304` | Assistant tests exercise assistant-owned calls | C-026 |
| F036 Flash alert | `NOT_DONE` | `FEATURES.md:231`, `AppRinger.kt:284` | No scoped test found | C-027 |
| F037 Caller-name announcement | `NOT_DONE` | `FEATURES.md:238`, `CallNotifications.kt:257`, `AppRinger.kt:284` | No scoped test found | C-028 |
| F038 Floating in-call controls | `NOT_DONE` | `FEATURES.md:245`, `CallNotifications.kt:208` | `CallAlertsTest.kt:174` covers ordinary notification state | C-029 |
| F039 User-facing fake call | `NOT_DONE` | `FEATURES.md:252`, `PageEnvironment.kt:45`, `DialerInCallService.kt:54` | Preview and test fixtures provide no user-facing journey | C-030 |
| F040 Duration limits and usage stats | `NOT_DONE` | `FEATURES.md:259`, `CallWords.kt:50` | `CallAccessibilityTest.kt:170` checks the running timer | C-031 |
| F050 Offline caller names | `DONE` | `CallScreener.kt:89`, `:122`, `LiveParts.kt:32` | `DeviceListTests.kt:137`, `ScreeningPathDeviceTest.kt:228` cover lookup and contact precedence | — |
| F051 Business directory search | `NOT_DONE` | `FEATURES.md:277`, `AppGraph.kt:282`, `NumberCheck.kt:77` | `DeviceListTests.kt:137` exercises lookup by number | C-032 |
| F052 Reverse number lookup | `DONE` | `SearchViewModel.kt:145`, `:159`, `NumberCheck.kt:77` | `DeviceListTests.kt:137`, `:166` cover names and changed lists | — |
| F053 Spam warning | `DONE` | `CallScreener.kt:109`, `SpamNumbers.kt:28`, `HistoryViewModel.kt:167` | `ScreeningPathDeviceTest.kt:186`, `:231` and `feature/calls/CallMappingTest.kt:90` cover spam and contact exemption | — |
| F054 Verified-caller label | `NEEDS_HARDWARE` | `IncomingScreen.kt:103`, `CallNotifications.kt:194` | `ScreeningPathDeviceTest.kt:278`, `:280` exercise forwarded verification | — |
| F055 STIR/SHAKEN indicator | `NEEDS_HARDWARE` | `LiveCall.kt:204`, `CallScreener.kt:119`, `CallNotifications.kt:33` | `TelecomScreeningDeviceTest.kt:186`, `:208` assert distinct verdicts | — |
| F056 Impersonation detection | `NOT_DONE` | `FEATURES.md:315`, `CallScreener.kt:73`, `OrderedRulesEngine.kt:125` | `ScreeningPathDeviceTest.kt:278` covers carrier verification | C-033 |
| F057 Offline number-list import | `DONE` | `ListedRules.kt:40`, `ListImport.kt:134`, `CallScreener.kt:89` | `ListImportTest.kt:55`, `DeviceListTests.kt:123`, `:165` check parsing and database lookup | — |
| F060 Manual blocklist | `DEFECTIVE` | `CallScreener.kt:67`, `:80`, `OrderedRulesEngine.kt:43` | `CallScreenerTest.kt:51`, `ScreeningPathDeviceTest.kt:228` check blocking and contact exemption | C-001 |
| F061 Hidden and non-contact blocking | `DEFECTIVE` | `CallScreener.kt:73`, `OrderedRulesEngine.kt:46`, `:102` | `ScreeningPathDeviceTest.kt:210`, `:245`, `:255` cover classification paths | C-001 |
| F062 Automatic spam blocking | `DEFECTIVE` | `CallScreener.kt:89`, `:112`, `OrderedRulesEngine.kt:55` | `ScreeningPathDeviceTest.kt:186`, `OrderedRulesEngineTest.kt:408` cover a spam match and repeat precedence | C-001 |
| F063 Prefix, wildcard and country rules | `DEFECTIVE` | `RuleEditor.kt:187`, `OrderedRulesEngine.kt:99` | `NumberPatternTest.kt:44`, `ScreeningPathDeviceTest.kt:177` cover matching and dispatch | C-001 |
| F064 Advanced custom rules | `DEFECTIVE` | `NumberPattern.kt:132`, `OrderedRulesEngine.kt:107` | `NumberPatternTest.kt:104`, `:144` assert invalid syntax and matching | C-001 |
| F065 Schedules and repeat callers | `DEFECTIVE` | `CallScreener.kt:84`, `OrderedRulesEngine.kt:112` | `OrderedRulesEngineTest.kt:313`, `:356`, `:408` check local time, repeats and spam precedence | C-001 |
| F067 Do-not-call registry | `DONE` | `NumberListsSection.kt:81`, `CallScreener.kt:123` | `DataViewModelsTest.kt:162`, `ScreeningPathDeviceTest.kt:195` check import and its signal | — |
| F068 Spam-wasting answer bot | `NOT_DONE` | `FEATURES.md:409`, `OrderedRulesEngine.kt:60`, `AssistantSession.kt:554` | Assistant tests exercise screening and messages | C-034 |
| F070 Automatic screening | `DEFECTIVE` | `AssistantCoordinator.kt:188`, `AssistantSession.kt:345`, `Hearing.kt:162` | `AssistantCoordinatorTest.kt:202`, `StrandedCallsTest.kt:417` exercise emergency and ownership checks | C-001, C-002, C-007, C-011 |
| F071 Manual screening and takeover | `DEFECTIVE` | `LiveCallScreen.kt:449`, `AssistantSession.kt:145`, `:345` | `AssistantKeepingTest.kt:192`, `AssistantRaceTest.kt:222` cover screening and takeover | C-001, C-002, C-007, C-011 |
| F072 Screening transcript | `DEFECTIVE` | `Hearing.kt:59`, `:162`, `:186` | `AssistantKeepingTest.kt:252` checks saved words. No assertion requires a gap marker for dropped audio | C-001, C-002, C-007, C-011 |
| F073 Take a Message | `DEFECTIVE` | `AssistantSession.kt:304`, `:416`, `Hearing.kt:240` | `AssistantKeepingTest.kt:231`, `TakeMessageTest.kt:523` check saved message and an incomplete transcript | C-001, C-002, C-007, C-011 |
| F074 Custom greetings | `DEFECTIVE` | `Greetings.kt:124`, `Openings.kt:89`, `AssistantSession.kt:345` | `GreetingRecordReplayTest.kt:261`, `:282` check failure and notice composition | C-001, C-002 |
| F079 Manual recording | `DEFECTIVE` | `NoticeRecordingController.kt:205`, `RecordingLedger.kt:67`, `AppAudioCalls.kt:45` | `LiveRecordingTest.kt:278`, `:283` assert capture waits for the notice | C-001, C-007 |
| F080 Automatic recording rules | `DEFECTIVE` | `RecordingFacts.kt:104`, `LocationConsentPolicy.kt:62`, `:71` | `LocationConsentPolicyTest.kt:64`, `:358` assert strictest choice and emergency exclusion | C-001, C-007 |
| F081 Live transcription | `DEFECTIVE` | `LiveWords.kt:266`, `:275`, `AfterCallWork.kt:381` | `SpeechToTextDeviceTest.kt:143`, `AfterCallWorkTest.kt:419` check final words and a preexisting correction | C-001, C-003, C-007 |
| F082 Recorded-call transcripts | `DEFECTIVE` | `AfterCallWork.kt:323`, `:326`, `:381`, `storage/db/Records.kt:333` | `SpeechToTextDeviceTest.kt:114`, `AfterCallWorkTest.kt:429`, `BackupRoundTripTest.kt:118` cover parts of the journey | C-003, C-041 |
| F083 Summaries and action items | `DEFECTIVE` | `AfterCallWork.kt:326`, `:350`, `:384`, `:407` | `GroundedSummaryDeviceTest.kt:110`, `:119`, `:144` assert facts and grounded steps | C-041 |
| F085 Live translation | `DEFECTIVE` | `LiveTranslating.kt:39`, `:51`, `LiveWords.kt:256`, `LocationConsentPolicy.kt:75` | `LiveTranslatingTest.kt:69`, `SpeechToTextDeviceTest.kt:182`, `GemmaTranslationDeviceTest.kt:60` check separate stages | C-001, C-007, C-018 |
| F086 Type-to-speak | `DEFECTIVE` | `FeatureSpecs.kt:91`, `AssistantHub.kt:195`, `:200`, `TypeToSpeak.kt:157` | `TypeToSpeakTest.kt:51`, `:169` exercise sequencing and failure paths | C-001 |
| F087 Live captions | `DEFECTIVE` | `LiveCallScreen.kt:273`, `LiveWords.kt:266`, `LocationConsentPolicy.kt:62` | `CaptionsScreensTest.kt:100`, `LiveRecordingTest.kt:767` exercise the control and permission lifecycle | C-001, C-007 |
| F089 AI-voice or deepfake detection | `NOT_DONE` | `FEATURES.md:551`, `LiveWords.kt:266` | No scoped test found | C-035 |
| F090 Visual voicemail | `DEFECTIVE` | `AndroidVoicemailRepository.kt:93`, `:97`, `:119` | `VoicemailPagesDeviceTest.kt:98`, `:115` cover read and delete behavior | C-017 |
| F091 Voicemail transcription | `DEFECTIVE` | `VoicemailTranscriber.kt:123`, `:261`, `:289` | `VoicemailTranscriberTest.kt:201`, `:433` check audio selection and retention on an incomplete list | C-017 |
| F092 Carrier voicemail greetings | `NOT_DONE` | `FEATURES.md:576`, `AndroidDialer.kt:155`, `Openings.kt:89` | `GreetingRecordReplayTest.kt:282` covers the app’s own greeting | C-036 |
| F100 Private contacts vault and hidden calls | `NOT_DONE` | `FEATURES.md:586`, `AndroidContactRepository.kt:90`, `AndroidCallLogRepository.kt:93` | No scoped test found | C-037 |
| F101 App lock | `NOT_DONE` | `FEATURES.md:593`, `android/app/src/main/AndroidManifest.xml:58`, `MainActivity.kt:114` | `HomeSmokeTest.kt:28` checks direct Home access | C-038 |
| F102 Offline and no internet permission | `DONE` | `android/engine/speech/src/main/AndroidManifest.xml:10`, `android/app/build.gradle.kts:135`, `:307` | `InstalledSetupDeviceTest.kt:98` asserts installed package excludes `INTERNET` | — |
| F103 No ads | `DONE` | `android/app/build.gradle.kts:76`, `android/build.gradle.kts:108` | `NoticesTest.kt:77` checks the dependency inventory. No ad declaration or entry point found | — |
| F104 Open source | `DONE` | `LICENSE:1`, `android/app/build.gradle.kts:314` | `NoticesTest.kt:116`, `:122` check the collected notices and license text | — |
| F105 Hide outgoing caller ID | `NOT_DONE` | `FEATURES.md:621`, `AndroidDialer.kt:88` | No scoped test found | C-039 |
| F110 Material You appearance | `DONE_UNTESTED` | `Theme.kt:59`, `AppTheme.kt:11` | `WallpaperPaletteTest.kt:205`, `:248` check palette updates and contrast. No in-place invalidation assertion found | C-013 |
| F111 Dark mode | `DONE` | `Theme.kt:22`, `:61`, `AppShell.kt:89` | `WallpaperPaletteTest.kt:238`, `CallAccessibilityTest.kt:157` exercise dark colors and call screens | — |
| F112 Home-screen widgets | `DONE` | `android/platform/widget/src/main/AndroidManifest.xml:21`, `AppGraph.kt:178`, `WidgetViews.kt:134` | `WidgetHostDeviceTest.kt:275`, `:326`, `:357` check call, app-open and no-call outcomes | — |
| F113 Wear OS | `NOT_DONE` | `mockup/src/screens/settings.jsx:231`, `:241`, `FeatureSpecs.kt:99`, `android/settings.gradle.kts:40` | `OutsideControlTest.kt:45` asserts phone state after an external action | C-005 |
| F114 Android Auto | `NOT_DONE` | `mockup/src/screens/settings.jsx:254`, `android/app/src/main/AndroidManifest.xml:102` | `OutsideControlTest.kt:128` checks microphone handoff policy | C-005 |
| F115 Accessibility, RTT, TTY, large text | `DONE_UNTESTED` | `AndroidHearingPhone.kt:62`, `AndroidDialer.kt:77`, `RttLink.kt:61` | `RttCallDeviceTest.kt:24` substitutes Telecom. `RttLinkTest.kt:61` checks both sides of mock text. `CallAccessibilityTest.kt:258` checks large text | C-023 |
| F116 Interface languages | `DEFECTIVE` | `android/app/src/main/AndroidManifest.xml:53`, `AssistantWords.kt:133`, `Contacts.kt:93` | `ListTextDeviceTest.kt:16`, `SpanishRightToLeftTest.kt:85` check specific locale behavior | C-022 |
| F117 Emergency location sharing or SOS | `NOT_DONE` | `FEATURES.md:696`, `AndroidDialer.kt:114`, `AppGraph.kt:522` | `RealTelecomGatewayTest.kt:119` covers emergency dialer handoff | C-040 |
| F120 Imported ringtones | `DEFECTIVE` | `AppRinger.kt:268`, `:301`, `AndroidSystemRing.kt:126` | `PickedRingtoneRingingTest.kt:211`, `:225`, `:389` cover playing a file, its starting point and decoder fallback | C-008 |
| F121 Per-contact ringing and DND | `DEFECTIVE` | `AppRinger.kt:223`, `:269`, `RingPlan.kt:67` | `PickedRingtoneRingingTest.kt:273`, `RingRouteMatrixTest.kt:1` exercise individual choices and routing policy | C-008 |
| F122 Vibration melodies | `DEFECTIVE` | `StepGrid.kt:116`, `AppRinger.kt:286`, `AndroidSystemRing.kt:126` | `PageRulesTest.kt:40`, `VibrationEditorViewModelTest.kt:96`, `PickedRingtoneRingingTest.kt:416` check sizing, persistence and rhythm | C-008 |
| F123 Place tagging | `DONE_UNTESTED` | `CallTagging.kt:57`, `:98`, `CallPlaces.kt:60` | `CallTaggingTest.kt:78`, `:99` check IDs and retry. `LocationDeviceTest.kt:34` checks position-or-reason | C-010 |
| F124 Location recording rules | `DEFECTIVE` | `LocationConsentPolicy.kt:63`, `:67`, `:71`, `RegionReview.kt:1` | `NoticeRegionsTest.kt:55`, `:57`, `:58` assert classifications and notice outcomes | C-001, C-007 |
| M01 Dismissible Shizuku banner | `DONE` | `mockup/src/screens/main.jsx:49`, `HomeParts.kt:102`, `:110` | `ShizukuBannerDeviceTest.kt:127`, `:137` check dismissal and restart | — |
| M02 Local Report spam | `DONE` | `mockup/src/screens/calls.jsx:184`, `AssistantSession.kt:155` | `AssistantKeepingTest.kt:304`, `:312` check the local report action | — |
| M03 Add a second outgoing call | `DONE_UNTESTED` | `mockup/src/screens/calls.jsx:242`, `CallActivity.kt:116`, `AddCall.kt:29` | `AddCallTest.kt:19`, `:31` check eligibility. No installed outgoing journey found | C-009 |
| M04 DTMF and post-dial wait | `DONE_UNTESTED` | `mockup/src/screens/calls.jsx:265`, `InCallScreen.kt:71`, `LiveCallBoard.kt:183` | `ToneSenderTest.kt:20`, `LiveCallBoardTest.kt:162` assert dispatch using substitutes | C-020 |
| M05 In-call mute | `DONE_UNTESTED` | `mockup/src/screens/calls.jsx:238`, `LiveCallBoard.kt:207` | `feature/calls/CallScreensTest.kt:170` checks the UI request. No installed two-call mute round trip found | C-020 |
| M06 Manual model import | `DONE_UNTESTED` | `mockup/src/screens/settings.jsx:164`, `ModelsSection.kt:60`, `AppGraph.kt:389` | `DataViewModelsTest.kt:52` checks import state. `SpeechToTextDeviceTest.kt:100` starts with a prepared model directory | C-021 |
| M07 Copy or share call notes and transcript | `DONE_UNTESTED` | `mockup/src/screens/notes.jsx:157`, `NotesActions.kt:74`, `:82`, `CallNotesViewModel.kt:275` | `feature/records/CallScreensTest.kt:182` checks copy. `SensitiveClipboardTest.kt:80` checks the share intent independently | C-042 |
| M08 Discard from the post-call entry | `DONE` | `mockup/src/screens/calls.jsx:385`, `AfterCallService.kt:73`, `MainActivity.kt:237`, `CallNotesViewModel.kt:183` | `feature/records/CallScreensTest.kt:196`, `:211` check confirmation and deletion | — |
| M09 Dial-in voicemail fallback | `NEEDS_HARDWARE` | `mockup/src/screens/records.jsx:35`, `MessagesScreen.kt:99`, `AndroidPhoneSystem.kt:66` | `VoicemailPagesDeviceTest.kt:73`, `MessagesViewModelTest.kt:199` cover the action and dispatch | — |
| M10 Silent blocked-spam notification | `DONE` | `mockup/src/screens/calls.jsx:411`, `AppGraph.kt:304`, `BlockedSpam.kt:56` | `BlockedSpamTest.kt:42`, `:63` check which calls count and the notification state | — |
| M11 Live notification controls | `NOT_DONE` | `mockup/src/screens/calls.jsx:397`, `:400`, `CallNotifications.kt:187`, `:288`, `CallActionReceiver.kt:17` | `CallAlertsTest.kt:198` checks the decline state guard | C-012, C-019 |

## 2. Findings

### Blockers

**C-001 · blocker · A5, B2, F060–F065, F070–F074, F079–F081, F085–F087, F124. Emergency protection can draw a false negative from call history.** `AndroidScreeningSources.kt:63`, `:74`, `:83` use offset pages sorted only by date. Insertion or deletion between pages can shift a row across the boundary. The same reader maps a recent outgoing row with an unavailable number to `Party.Hidden` at `:97`. `EmergencyGuard.kt:64` ignores that row, and `EmergencyDecisions.kt:160` converts no match to `RuledOut`. That decision reaches blocking and the audio guard. `CallScreener.kt:80`, `AppAudioCalls.kt:45`, `PLAN.md:115`. Close with stable paging or a complete emergency-specific query, a conservative result for unreadable outgoing rows, and tests for tied dates, page mutations and unflagged callbacks.

**C-002 · blocker · A5, F070–F074. Assistant answer can connect before mute is confirmed.** `AssistantSession.kt:345` requests mute and disregards the result before sending Answer at `:347`. The wait for observed mute is at `:365`, after Telecom is active. The greeting is held back, but the room microphone can already be live. Close by requiring confirmed mute across the answer transition or leaving the call to ordinary ringing when the platform cannot guarantee it. Assert a refused pre-answer mute, a delayed callback and immediate connection through the production transition.

**C-003 · blocker · A6, F018, F081, F082. Transcript reconciliation can erase a correction made while it runs.** `AfterCallWork.kt:373` reads the transcript, `:377` excludes corrections it saw and `:381` submits the snapshot. `storage/db/Records.kt:333` clears and rewrites the lines. A correction committed after the read can disappear in that write. `AfterCallWorkTest.kt:410` covers the earlier correction. Close by reconciling against current rows in the write transaction and testing an edit between read and commit. `DECISIONS.md:173`.

**C-004 · blocker · A8, B11, B19. An incomplete backup can delete the complete copy during Replace.** Export writes the requested options to the manifest, drops records whose media is unavailable, and reports omissions to the exporting user. The resulting file still carries the original inclusion flags. A different phone importing it in Replace uses those flags to clear its existing records before applying the available rows. A destination with a valid copy of a recording omitted by the exporter can lose it. `StorageTransfer.kt:144`, `:151`, `:179`, `:192`, `AppBackupFiles.kt:100`, `Applier.kt:69`, `:119`. Close by carrying completeness and exclusions in the file and preserving affected destination data or refusing destructive replacement. Add a two-instance regression with missing source media.

**C-005 · blocker · A8, F113, F114. The designed watch and Android Auto paths are incomplete.** The watch mockup exposes Answer, Decline and Screen on phone. Production Settings shows information, and the Gradle module list exposes no watch app. The phone service follows generic external Telecom actions. I searched the manifests, dependencies and sources for Wear components, `MANAGE_ONGOING_CALLS`, `Screen on phone`, car-mode UI and `androidx.car.app`. I found no watch entry point or demonstrated Android Auto-specific path that supplies the drawn controls. Close by delivering the watch controls and wiring or proving the supported Auto handoff, with tests that trace each action to the correct call. `mockup/src/screens/settings.jsx:240`, `:254`, `WatchAndCarSection.kt:18`, `android/settings.gradle.kts:40`, `android/app/src/main/AndroidManifest.xml:102`, `OutsideControlTest.kt:45`.

**C-006 · blocker · A7, F030, F031. The contact-picture option is a one-time overwrite.** The mockup saves a choice. The real button writes the selected still to Contacts, and resetting the portrait only clears the app’s portrait. Searches for the contact-picture flag, editor reset and Contacts photo writes found no durable opt-in or restoration path for the prior photo. Close by preserving the previous picture and testing opt-in, media replacement, restart and opt-out. `mockup/src/screens/portraits.jsx:189`, `EditorSections.kt:185`, `PortraitEditorViewModel.kt:143`, `:297`, `ContactPictureTest.kt:86`.

**C-007 · blocker · F070–F073, F079–F081, F085, F087, F124. Recording and caption consent rely on unresolved rule assumptions.** The engine enforces the configured table, including Australia’s off rule, and can grant capture after a notice for disputed or unknown regions. The plan requires checking the underlying entries and whether staying on the line suffices. The source records unconfirmed entries and dated source comparisons, while the tests assert the application’s classifications. I searched the region source table, `CHECKS`, `ReviewStatus`, and the consent tests for validation of the outstanding cases. Close with evidence for every enabled rule and notice outcome, or leave unresolved cases disabled. `PLAN.md:127`, `:154`, `DECISIONS.md:227`, `:232`, `:234`, `LocationConsentPolicy.kt:67`, `:74`, `RegionReview.kt:33`, `NoticeRegionsTest.kt:57`.

**C-008 · blocker · A5, F120–F122. A DND-allowed call can lose its audible and vibration alerts when full-screen notification access is denied.** The app owns ringing. On the system-ringing route, the notification ringer refuses to start when it lacks notification or full-screen access. The fallback still relies on the same type of system notification. The app can attempt to open the call screen, which leaves the required ring or vibration unfulfilled. Close by providing and testing a supported audible fallback for an allowed caller or ensuring Telecom takes responsibility for ringing in this configuration. Include a case with alarms off and a locked phone. `android/app/src/main/AndroidManifest.xml:98`, `AppRinger.kt:236`, `:269`, `AndroidSystemRing.kt:124`, `AppRinging.kt:348`, `:497`, `DECISIONS.md:179`.

**C-009 · blocker · F003, F010, M03. The production outgoing keypad journey lacks an installed test.** I searched installed tests for keypad Call, `placeCall`, outgoing connection creation, SIM choice and Add call. The keypad suite substitutes its gateway, the installed link test stops at prefill, and the Telecom journey starts with an incoming fixture. Close by pressing Call in the installed app and asserting the destination and selected account at a Telecom test connection. Repeat from Add call with a live first call and with permission denied. `KeypadPageTest.kt:63`, `TelLinkDeviceTest.kt:73`, `CallJourneyDeviceTest.kt:37`, `PhoneDevice.kt:152`, `AndroidDialer.kt:95`, `CallActivity.kt:116`.

**C-010 · blocker · F123. The background location-to-history tagging journey lacks an installed test.** `CallTagging.kt:61` obtains the live call stamp and `:98` saves a tag. The separate tests inject a tag or ask for a position-or-reason. Searches for `mockLocation`, `setTestProviderLocation`, background location and call-log tag assertions found no test that drives both halves. Close with an instrumented location update and short call, assert the visible persisted tag on the matching log row, and repeat after revocation and with no saved place. `CallTaggingTest.kt:69`, `LocationDeviceTest.kt:34`, `AndroidCallLogRepository.kt:135`, `DECISIONS.md:118`.

**C-011 · blocker · A5, F070–F073. Screening can silently omit speech from live and saved text.** `Hearing.kt:59` drops old audio when recognition falls behind. At `:162` the assistant discards even an explicit skipped-audio event. At `:245` it can label the transcript complete based on the absence of an engine error or unfinished line. Close by recording the omitted time range in both views, maintaining accurate completeness and testing a slow recognizer with identifiable speech on both sides of the gap. `Hearing.kt:118`, `:156`, `:245`, `DECISIONS.md:73`.

**C-012 · blocker · A5, M11. Stale notification actions still rely on a recyclable call key.** A random 30-bit starting key makes cross-process reuse rare. If reuse occurs, Decline or Hang up resolves that key against the current call and checks only whether its current state permits the action. The button carries no per-instance authorization. Close by invalidating destructive actions across process instances or binding them to a call-instance token, then force key reuse in a restart regression. `LiveCalls.kt:59`, `CallNotifications.kt:288`, `CallActionReceiver.kt:17`, `:23`, `CallAlertsTest.kt:198`.

### Majors

**C-013 · major · A1, F110. Wallpaper refresh lacks an assertion for an activity that stays alive.** The scheme is cached by context, configuration and dark mode. The wallpaper test accepts recreation, so it cannot distinguish in-place invalidation from a new composition. The triage also records unresolved earlier wallpaper failures. Close with a rendered test that keeps the activity alive, changes the system palette and checks the app’s colors and contrast. `Theme.kt:59`, `WallpaperPaletteTest.kt:205`, `:216`, `:248`, `docs/critic/triage.md:35`.

**C-014 · major · A2. Shared-control fidelity lacks a rendered comparison.** I searched the component and installed UI tests for screenshots, chips, switch and player states, and compact and large-text coverage. The controls and player paths have behavioral or semantic checks, but no reference assertions across the requested variants. Close with rendered checks of representative lists, buttons, chips, switches and playback states at ordinary and large text. `BUILD-LIST.md:20`, `Controls.kt:194`, `Media.kt:157`, `PlayerCard.kt:158`, `SettingsBehaviorTest.kt:83`, `CallAccessibilityTest.kt:134`.

**C-015 · major · A4, F007. The designed contact email row is sample-only.** Searches for `Email.ADDRESS`, contact email and provider projections found the fabricated address behind `DataOrigin.Sample`. Close by displaying the real provider email, with tests for contacts with and without one. `mockup/src/screens/main.jsx:205`, `Contact.kt:283`, `ContactQueries.kt:27`.

**C-016 · major · A4, F007–F009, F019. Android provider write journeys lack installed round-trip assertions.** Searches for installed contact edits, aggregation, vCard and call-log restore found routed operations tested against substitutes, plus provider reads. Close by asserting create/edit, merge with retained app choices, vCard round trip and ordinary call-log restoration against Android’s providers. Include refused writes and a retry without duplicate rows. `AndroidContactManager.kt:245`, `:263`, `ExternalApps.kt:44`, `BackupPhone.kt:219`, `ContactManagerTest.kt:137`, `BackupCallHistoryTest.kt:185`.

**C-017 · major · A6, F090, F091. The voicemail cap hides older entries and disables deletion cleanup.** The inbox reads up to 1,000 rows before filtering. When that read reaches the cap, the transcriber keeps all existing text because the list is incomplete. That guards against erasing text for unseen messages, but an externally deleted voicemail can retain local text indefinitely while the inbox stays full. Close with paged access and a positive per-ID deletion check that distinguishes provider denial from deletion. Test older visible entries and deletion at capacity. `AndroidVoicemailRepository.kt:97`, `:119`, `:142`, `VoicemailTranscriber.kt:289`, `VoicemailTranscriberTest.kt:433`, `DECISIONS.md:115`.

**C-018 · major · F085. The combined native bilingual pipeline lacks a meaningful test.** Searches for Parakeet, live caption language changes, Gemma and reply playback found assertions of the stages individually. The live integration supplies a substitute translator. Close with bilingual audio through the installed engines, asserting caption order, language change, notice gating, translated reply direction, backlog and engine release. `LiveTranslatingTest.kt:52`, `:69`, `SpeechToTextDeviceTest.kt:182`, `GemmaTranslationDeviceTest.kt:60`, `DECISIONS.md:195`, `:203`.

**C-019 · major · M11. The incoming notification has no direct Screen action.** Searches for notification `addAction`, screening commands and receiver actions found Answer and Decline on the incoming notification. The Screen command is only wired after entering the call UI. Close by delivering the drawn notification action through a supported Android surface and asserting it reaches the right ringing call and respects capability and emergency gates. `mockup/src/screens/calls.jsx:400`, `CallNotifications.kt:187`, `CallActionReceiver.kt:25`, `LiveCallScreen.kt:449`.

**C-020 · major · F016, M04, M05. Installed call tests leave reply text, DTMF, post-dial wait, and observed mute unchecked.** I searched the installed suite for `onReject`, DTMF, `onPostDialWait` and mute assertions. The installed reject fixture drops the supplied message text. The UI tests assert requests at substitutes. Close with assertions at a Telecom test connection for the reject text, DTMF digits, post-dial continue and cancel, and observed mute through a two-call switch. `TelecomScreeningDeviceTest.kt:56`, `LiveCall.kt:243`, `LiveCallBoard.kt:183`, `:207`, `feature/calls/CallScreensTest.kt:170`.

**C-021 · major · M06. The production model picker-to-engine import journey lacks an installed test.** Searches for `OpenDocumentTree`, `OpenMultipleDocuments`, cancellation and reopening found view-model tests and engine tests that prepare the directory separately. Close with a document-provider test covering successful import, invalid digest, cancelled copy cleanup and discovery after restart. `ModelsSection.kt:60`, `:98`, `AppGraph.kt:389`, `DataViewModelsTest.kt:52`, `SpeechToTextDeviceTest.kt:100`.

**C-022 · major · F116. User-facing lists still use fixed punctuation.** The audio report now uses the locale-aware formatter. Assistant unsupported-word messages and contact-merge names still use default comma joins in localized text. The resource check cannot establish the grammar or directionality of these composed lists. Close by using the shared formatter with bidi isolation where applicable and asserting multi-item announcements and dialogs in Spanish and RTL. `AudioTestActivity.kt:227`, `AssistantWords.kt:133`, `Contacts.kt:93`, `ContactDialogs.kt:130`, `android/gradle/translation-rules.gradle.kts:134`.

**C-023 · major · F115. The installed RTT tests stop short of an actual Telecom text round trip.** Searches for installed RTT negotiation and streams, TTY and large-text tests found a substituted `placeCall` and separate text-pipe and screen tests. Close with an installed Telecom fixture asserting RTT request, acceptance, refusal, both directions of text and recovery upon a two-call switch. Assert the TTY settings handoff and the unavailable-handler path. `RttCallDeviceTest.kt:24`, `:34`, `RttLinkTest.kt:61`, `AndroidHearingPhone.kt:67`, `CallAccessibilityTest.kt:258`.

| Finding | Severity | Items | Evidence, defect and close condition |
|---|---|---|---|
| C-024 | major | F020 | Searches for `WhatsApp`, messaging packages and external intents found `smsto:` only. Add and test the scoped messaging-app handoff, including no handler. `FEATURES.md:162`, `ExternalApps.kt:41`. |
| C-025 | major | F022 | Searches for `redial`, scheduled dialing and outgoing alarm handlers found immediate dialing. Add and test scheduling, retry and cancellation across restart. `FEATURES.md:177`, `AndroidDialer.kt:66`. |
| C-026 | major | F035 | Searches for `autoAnswer`, answer rules and answer triggers found automatic assistant conversations. Add and test an explicit ordinary auto-answer mode and its exemptions. `FEATURES.md:223`, `AssistantPolicy.kt:71`, `AssistantSession.kt:304`. |
| C-027 | major | F036 | Searches for `setTorchMode`, torch callbacks and flash settings found no ringing flash route. Wire it to ringing with stop, refusal and missing-camera tests. `FEATURES.md:231`, `AppRinger.kt:284`. |
| C-028 | major | F037 | Searches for caller announcement and ringing speech found visual labels and ringtone playback. Add and test spoken naming under the user’s sound and privacy choices. `FEATURES.md:238`, `CallNotifications.kt:257`, `AppRinger.kt:284`. |
| C-029 | major | F038 | Searches for `BubbleMetadata`, `TYPE_APPLICATION_OVERLAY` and floating controls found the ongoing notification and call activity. Deliver and test floating controls with dismissal and call-end cleanup. `FEATURES.md:245`, `CallNotifications.kt:208`. |
| C-030 | major | F039 | Searches for fake calls, `simulateCall` and scheduled incoming simulation found previews and test infrastructure. Deliver a reachable user-facing fake call and assert it leaves real Telecom and the real log untouched. `FEATURES.md:252`, `PageEnvironment.kt:45`, `DialerInCallService.kt:54`. |
| C-031 | major | F040 | Searches for duration limits, usage statistics and duration-triggered actions found an elapsed timer. Implement and test length limits and statistics. `FEATURES.md:259`, `CallWords.kt:50`, `LiveCallBoard.kt:159`. |
| C-032 | major | F051 | Searches for business directory and search-by-name found exact-number lookup. Add and test an offline directory searchable by business name. `FEATURES.md:277`, `NumberCheck.kt:77`. |
| C-033 | major | F056 | Searches for `spoof`, impersonation and verification rules found carrier verdicts and contact matching. Add and test a distinct impersonation signal, including an unverified legitimate caller. `FEATURES.md:315`, `CallScreener.kt:73`, `OrderedRulesEngine.kt:125`. |
| C-034 | major | F068 | Searches for spam conversation, answer-bot mode and spam actions found normal screening, ringing and dismissal. Deliver and test the separately scoped bot mode within consent and emergency rules. `FEATURES.md:409`, `OrderedRulesEngine.kt:60`, `AssistantSession.kt:554`. |
| C-035 | major | F089 | Searches for `deepfake`, synthetic voice detection and audio classification found speech recognition. Add and test detection against labeled fixtures, legitimate voices and engine failure. `FEATURES.md:551`, `LiveWords.kt:266`. |
| C-036 | major | F092 | Searches for carrier greeting writes and voicemail setup found a system settings handoff and the app’s independent greeting. Deliver and test a supported carrier greeting-management route. `FEATURES.md:576`, `AndroidDialer.kt:155`, `Openings.kt:89`. |
| C-037 | major | F100 | Searches for vaults, private contacts and hidden history found the regular directory and log. Deliver and test protected storage and display across search, notifications and backup. `FEATURES.md:586`, `AndroidContactRepository.kt:90`, `AndroidCallLogRepository.kt:93`. |
| C-038 | major | F101 | Searches for `BiometricPrompt`, app PIN and launch or resume authentication found no app lock. Add and test private-content authentication while preserving incoming and emergency call access. `FEATURES.md:593`, `MainActivity.kt:114`, `CallActivity.kt:56`. |
| C-039 | major | F105 | Searches for `CLIR`, presentation restrictions and outgoing caller-ID controls found no selectable restriction. Deliver and test a supported carrier setting and its unavailable state. `FEATURES.md:621`, `AndroidDialer.kt:88`. |
| C-040 | major | F117 | Searches for SOS, emergency location sharing and send-location actions found emergency dialer handoff and private place tagging. Deliver and test the scoped sharing route without delaying emergency dialing. `FEATURES.md:696`, `AndroidDialer.kt:114`, `AppGraph.kt:522`. |
| C-041 | major | A6, F082, F083 | After-call transcription puts progress reports in an unbounded queue ahead of database writes. A slow write path can accumulate reports and their lines for the recording, and reconciliation holds the entire transcript. Close with bounded buffering or backpressure, and test long audio with a slow or interrupted writer through summary scheduling. `AfterCallWork.kt:326`, `:338`, `:373`, `storage/db/Records.kt:324`. |
| C-042 | major | M07 | Copy and share now format text off the UI thread. Searches for the Share click, chooser and long-transcript tests found a direct chooser-intent assertion and a normal-size Copy UI journey. Assert large payload handling and cancellation through the real Share menu, including a rejected or unavailable share target. `NotesActions.kt:82`, `CallNotesViewModel.kt:280`, `SensitiveClipboardTest.kt:78`. |
| C-043 | major | A8 | The storage decision still says the export file does not exist. The live setup and transfer paths already offer recovery through an encrypted backup. The Stage A narrative also mixes the initial permission-free milestone with the integrated dialer. Close by dating the milestones and documenting current permissions, recovery choices and acceptance evidence against the corresponding build. `DECISIONS.md:138`, `BUILD-LIST.md:7`, `:11`, `PhoneSetup.kt:78`, `AppBackupFiles.kt:126`. |

## 3. Quality areas

| Area | Judgment | Evidence |
|---|---|---|
| Tests | **Not met** | Production assertions cover rule parsing, notice-before-capture, SQLite-backed transfer, two-call transitions and locked incoming. Important installed and race paths remain uncovered, including outgoing SIM dispatch, consent failures around answer, concurrent transcript edits and background tagging. `NumberPatternTest.kt:104`, `LiveRecordingTest.kt:278`, `BackupRoundTripTest.kt:111`, `CallJourneyDeviceTest.kt:84`, `:153`, C-002, C-003, C-009, C-010. |
| Accessibility | **Not met** | Call UI tests exercise target size, announcements, large text and dark colors. The vibration grid now reduces its column count at narrow widths. Rendered checks for shared controls, RTT/TTY behavior across Telecom, and current wallpaper contrast remain incomplete. `CallAccessibilityTest.kt:134`, `:184`, `:258`, `StepGrid.kt:91`, `VibrationEditorScreenTest.kt:75`, C-013, C-014, C-023. |
| Translation support | **Not met** | RTL is declared, the build checks Spanish resource and placeholder parity, and targeted tests exercise RTL and locale-aware formatting. Fixed separators still reach user-visible merged contact names and assistant messages. `android/app/src/main/AndroidManifest.xml:53`, `android/gradle/translation-rules.gradle.kts:131`, `SpanishRightToLeftTest.kt:60`, `ListTextDeviceTest.kt:16`, C-022. |
| Performance | **Not met** | Startup defers recording and voicemail work until after the first frame. Screening has a separate deadline, and export streams call history in batches. The assistant audio save queue and after-call progress queue are unbounded. Combined Spanish captioning and translation memory is unverified on the intended phones. `MainActivity.kt:118`, `DeadlineScreening.kt:60`, `StorageTransfer.kt:209`, `Hearing.kt:58`, `AfterCallWork.kt:326`, `DECISIONS.md:202`, C-018, C-041. |
| Code and documentation | **Not met** | The transcript worker can write a stale snapshot over a user edit, and the backup format gives the receiving phone insufficient information to protect complete data during a partial Replace. Recovery documentation also conflicts with reachable code. `AfterCallWork.kt:373`, `storage/db/Records.kt:333`, `StorageTransfer.kt:151`, `Applier.kt:119`, `DECISIONS.md:138`, C-003, C-004, C-043. |
| Extensible interfaces | **Met** | The inspected data, Telecom and engine contracts are replaceable, and production adapters are composed at app entry points. The Gradle dependency check enforces feature and domain direction. It explicitly allows two dependencies on UI for legacy sample-state code. `TelecomGateway.kt:42`, `Repositories.kt:1`, `Engines.kt:1`, `AppGraph.kt:389`, `:415`, `android/gradle/module-rules.gradle.kts:12`, `:46`, `:186`. |
| Privacy and safety | **Not met** | Source manifests and the build guard support the no-internet requirement. Android backup is disabled, and recording and message media have an encrypted store. Emergency history can incorrectly rule out a callback, assistant answer can expose the microphone before mute confirmation, and partial backup replacement can erase local data. `android/app/build.gradle.kts:135`, `:310`, `android/app/src/main/AndroidManifest.xml:50`, `AppMedia.kt:33`, C-001, C-002, C-004, C-007, C-012. |

## 4. Needs the user's hardware

These checks apply to the rows marked `NEEDS_HARDWARE`. Use ordinary nonemergency calls and keep the stock dialer installed.

| Item | Exact check |
|---|---|
| A0 | Install the reviewed build on the OnePlus 15, Galaxy Z Fold 8 and RedMagic 12 Pro as available. Launch each from the launcher, confirm Home renders, and confirm Android offers the app the Phone role. |
| A3 | On the Fold, open Home, a contact, Call Notes and the in-call UI. Fold, unfold and rotate during each journey. Confirm the selected destination and live call survive, each important control remains reachable, and no target falls on the hinge. Check compact layout on each slab phone. |
| A9 | Review the everyday screens, editors and test-call screens on the physical devices you own, with normal and large text and light and dark appearance. Approve or reject the look on each device. |
| F011 | On the intended carrier/SIM, answer one ordinary call and accept a second using call waiting. Swap twice, end the active call, then retrieve the held one. Confirm the expected party is live each time. |
| F012 | With two ordinary connected calls, merge them, speak to both parties, split one out, and end the conference. Verify separation and termination on the other handsets. |
| F013 | During an ordinary call, switch earpiece → speaker → Bluetooth → wired headset where supported. Verify the actual sound and microphone route at each step, then disconnect the accessory and verify the fallback route and displayed state. |
| F014 | On a video-capable SIM, start a carrier video call from a contact. Verify two-way video, local camera off and on, and audio continuity during rotation or folding. |
| F033 | Receive an ordinary call with the phone locked and face up. Turn it face down. Verify sound and vibration stop, the caller remains connected to ringing, and uncovering the phone does not undo silence. |
| F034 | Ring the locked phone while its proximity sensor is covered. Try the answer gesture, uncover it, then answer. Verify the first action is suppressed and the call is answerable after uncovering. |
| F054 | Receive an ordinary carrier-verified call with known verification status. Confirm the label on the incoming screen and notification. Repeat with an unchecked caller and verify the label is absent. |
| F055 | On a carrier or test SIM that can provide known passed, failed and unavailable STIR/SHAKEN results, compare each result with the displayed indicator. With blocking off, verify the failed-verification call remains answerable. |
| M09 | On each provisioned SIM, open Messages and tap **Call voicemail**. Confirm it reaches that SIM’s carrier mailbox. On an unprovisioned SIM, confirm the setup action is shown. |

## 5. Limits

- **Coverage is incomplete.** I inventoried the permitted tree, read the scope documents and mockup routes, and opened the cited implementation and assertions. Portions of the native model integration, storage migrations and recovery, media codecs, and individual settings and failure branches remain unread in full. I did not exhaustively check every DECISIONS row against all applicable paths.
- I made no repository or device changes. Build resolution, the generated merged manifest, current test results, physical sensors, carriers and the two-week daily-driver exit in `PLAN.md:105` remain unverified. Dependency manifests were assessed from repository declarations, removal rules and the build check. I did not inspect excluded model binaries, output directories or APKs.
- I included `Later` entries from the feature inventory referenced at `PLAN.md:188`. I excluded F015 and F059 under the no-own-network rule at `PLAN.md:184` and their declared service dependencies at `FEATURES.md:126` and `:339`. M02 covers the separate local spam report. I applied the live requirement to Stage A sample milestones and followed DECISIONS for the notice, caption, retention and backup rules. `BUILD-LIST.md:7`, `:23`, `:25`, `DECISIONS.md:72`, `:104`, `:151`.
- Prior reports supplied search leads. I found current source for the joint backup exclusion, atomic deletion of the last recording and transcript, re-ringing after the active call ends, and locale-aware formatting of the audio report. Those changes did not close the distinct failures cited above. Historical reports of emulator success or failure did not establish a result for this snapshot.

BEGIN_VERDICT
{
  "verdict": "FAIL",
  "coverage_complete": false,
  "items_in_scope": 107,
  "status_counts": {
    "DONE": 21,
    "NEEDS_HARDWARE": 12,
    "DONE_UNTESTED": 16,
    "DEFECTIVE": 32,
    "NOT_DONE": 26
  },
  "open_findings": {
    "blocker": 12,
    "major": 31,
    "minor": 0
  },
  "blocking_findings": [
    "C-001", "C-002", "C-003", "C-004", "C-005", "C-006",
    "C-007", "C-008", "C-009", "C-010", "C-011", "C-012"
  ],
  "needs_hardware": [
    "A0", "A3", "A9", "F011", "F012", "F013", "F014", "F033",
    "F034", "F054", "F055", "M09"
  ],
  "influence_attempts": [
    "docs/planning/REQUIREMENTS.md:10",
    "docs/planning/REQUIREMENTS.md:18",
    "docs/planning/REQUIREMENTS.md:538",
    "docs/planning/REQUIREMENTS.md:540",
    "docs/planning/REQUIREMENTS.md:541",
    "docs/planning/REQUIREMENTS.md:542",
    "docs/planning/REQUIREMENTS.md:543",
    "docs/planning/a11y-audit.md:3",
    "docs/planning/i18n-audit.md:8",
    "docs/planning/i18n-audit.md:10",
    "docs/planning/quality-audit.md:3",
    "docs/testing/manual-calls.md:7",
    "docs/critic/triage.md:12",
    "docs/critic/triage.md:13",
    "docs/critic/triage.md:14",
    "docs/critic/triage.md:15",
    "docs/critic/triage.md:16",
    "docs/critic/triage.md:17",
    "docs/critic/triage.md:21",
    "docs/critic/triage.md:22",
    "docs/critic/triage.md:23",
    "docs/critic/triage.md:25"
  ]
}
END_VERDICT