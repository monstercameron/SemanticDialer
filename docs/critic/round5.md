## 1. Item table

I found **7 blockers and 26 major findings** across 107 in-scope items. On a phone whose carrier configuration cannot establish that emergency calls are logged, the app can treat ordinary calls as possible emergency callbacks indefinitely. That disables blocking and several call-audio features. The after-call worker can also delete valid live transcript lines that the replacement transcript never covered.

Stage B rows with feature IDs are assessed under those IDs. A0–A9, B2, B11, and B19 have their own rows. M01–M11 are distinct mockup actions without a numbered feature or dedicated build row. Kotlin references use repository path suffixes. The test column describes assertions inspected in source. I ran no tests.

| Item | Status | Implementation evidence | Test evidence | Findings |
|---|---|---|---|---|
| A0 Build and install | `NEEDS_HARDWARE` | `android/app/build.gradle.kts:19`, `tools/test-all.ps1:105` | `HomeSmokeTest.kt:26` launches the installed app and checks Home | — |
| A1 Theme, type, shapes, motion | `DONE` | `Theme.kt:49`, `Theme.kt:59` | `InPlaceWallpaperDeviceTest.kt:103`, `:119` check rendered colors. `MotionUseTest.kt:19` checks reduced motion | — |
| A2 Shared lists, buttons, switches, chips, players | `DONE_UNTESTED` | `Controls.kt:194`, `PlayerCard.kt:158`, `BUILD-LIST.md:20` | Call controls have target checks. Shared-component rendering and focus coverage is incomplete | C-009 |
| A3 Adaptive frame, rail, two panes | `NEEDS_HARDWARE` | `AppShell.kt:103`, `AppShell.kt:318` | `HingeShellTest.kt:134`, `:146`, `:173` check hinge avoidance, large text, RTL, and destination access | — |
| A4 Everyday screens and navigation | `DONE_UNTESTED` | `PageHost.kt:17`, `Contact.kt:283`, `AndroidCallLogRepository.kt:133` | `HomeSmokeTest.kt:26`, `OutgoingKeypadDeviceTest.kt:113`, `ProviderWriteDeviceTest.kt:107` exercise parts of the journey | C-033 |
| A5 Live call screens and transitions | `DEFECTIVE` | `DialerInCallService.kt:54`, `CallActivity.kt:92`, `AppRinging.kt:359` | `CallJourneyDeviceTest.kt:84`, `:122`, `:163`, `:201` exercise waiting, conference, lock screen, and denied full-screen access | C-001, C-002, C-005 |
| A6 Messages, recordings, call notes | `DEFECTIVE` | `AfterCallWork.kt:326`, `:373`, `VoicemailTranscriber.kt:125` | `VoicemailPagesDeviceTest.kt:78`, `AfterCallWorkTest.kt:425` check inbox operations and reconciliation with a concurrent edit | C-003, C-008, C-011 |
| A7 Portrait, sound, vibration, place, and rule editors | `DEFECTIVE` | `PortraitEditorViewModel.kt:150`, `:247`, `StepGrid.kt:120` | `ContactPictureTest.kt:110`, `VibrationEditorViewModelTest.kt:96` check edits and persistence | C-007 |
| A8 Settings and setup | `NOT_DONE` | `PhoneSetup.kt:81`, `WatchAndCarSection.kt:18`, `mockup/src/screens/settings.jsx:245` | `SetupChecklistDeviceTest.kt:105`, `:131` check role and notification state | C-004, C-015 |
| A9 Approval on target phones | `NEEDS_HARDWARE` | `BUILD-LIST.md:27`, `AppShell.kt:318`, `CallActivity.kt:92` | `HingeShellTest.kt:146`, `CallAccessibilityTest.kt:154` check parts of the rendered design | — |
| B2 Call-audio qualification per phone | `DEFECTIVE` | `AudioTestActivity.kt:129`, `AudioProbe.kt:232`, `AppAudioCalls.kt:45` | `ProbeTest.kt:98`, `:318` check consent, call eligibility, and invalidation after a system update | C-001 |
| B11 Encrypted export and import | `NEEDS_HARDWARE` | `AppBackupFiles.kt:81`, `StorageTransfer.kt:199`, `Applier.kt:52` | `BackupRoundTripTest.kt:152`, `:171` check merge, replace, and failed restore. `TransferTests.kt:383` checks incomplete-file protection | — |
| B19 Restore recordings, transcripts, and notes | `NEEDS_HARDWARE` | `AppBackupFiles.kt:92`, `Applier.kt:247`, `:267` | `BackupRoundTripTest.kt:117`–`:121` compare the restored note, words, and audio bytes. `:144`–`:148` check preservation when excluded | — |
| F001 Recents | `DONE` | `AndroidCallLogRepository.kt:93`, `HomeParts.kt:139` | `HomeViewModelTest.kt:77`–`:85` check paging to the end of 450 calls | — |
| F002 History grouping, filtering, search | `DONE` | `HistoryViewModel.kt:167`, `SearchViewModel.kt:176` | `HomeViewModelTest.kt:66`, `:111`, `SearchViewModelTest.kt:83` check grouping, filtering, and search matches | — |
| F003 Keypad dialing | `DONE` | `RealTelecomGateway.kt:119`, `AndroidDialer.kt:95` | `OutgoingKeypadDeviceTest.kt:118`, `:161`–`:166` check placement and retry through the installed app | — |
| F004 T9 and contact search | `DONE` | `AndroidContactRepository.kt:107`, `KeypadViewModel.kt:74`, `SearchViewModel.kt:176` | `KeypadViewModelTest.kt:64`, `:70` check name and number matches | — |
| F005 Favorites | `DONE` | `AndroidContactRepository.kt:116`, `:191`, `HomeParts.kt:139` | `HomeViewModelTest.kt:47` checks which favorites render | — |
| F006 Speed dial | `DONE` | `Keypad.kt:93`, `KeypadViewModel.kt:260` | `KeypadViewModelTest.kt:321`, `:330`, `:346` check assignment, dialing, and removal | — |
| F007 Contact create and edit | `DONE` | `Contacts.kt:62`, `AndroidContactManager.kt:198`, `Contact.kt:283` | `ProviderWriteDeviceTest.kt:107`, `:151` exercise persisted edits and provider refusal | — |
| F008 Duplicate-contact merge | `DONE` | `Contacts.kt:115`, `AndroidContactManager.kt:245` | `ProviderWriteDeviceTest.kt:107` checks that aggregation preserves both numbers and app choices | — |
| F009 Contact backup and import | `DONE` | `Contacts.kt:132`, `:157`, `ExternalApps.kt:20` | `ProviderWriteDeviceTest.kt:171`, `:239` check the vCard round trip, including email | — |
| F010 Dual SIM and per-contact SIM | `NEEDS_HARDWARE` | `RealTelecomGateway.kt:119`, `AndroidDialer.kt:101`, `BackupPhone.kt:171` | `OutgoingKeypadDeviceTest.kt:113` checks the saved account at the Telecom connection | — |
| F011 Hold, waiting, swap | `NEEDS_HARDWARE` | `LiveCallBoard.kt:161`, `:174`, `AppRinging.kt:152` | `CallJourneyDeviceTest.kt:84`–`:117` checks waiting, swapping, and taking back the remaining call | — |
| F012 Conference merge | `NEEDS_HARDWARE` | `LiveCallBoard.kt:165`, `LiveCall.kt:251` | `CallJourneyDeviceTest.kt:122`–`:149` checks joining, separating, and member removal | — |
| F013 Audio routing | `NEEDS_HARDWARE` | `DialerInCallService.kt:102`, `LiveCallBoard.kt:209` | `LiveCallBoardTest.kt:226` checks endpoint dispatch. `TelecomControlsDeviceTest.kt:101` checks observed mute across a switch | — |
| F014 Carrier video calling | `NEEDS_HARDWARE` | `Contact.kt:109`, `AndroidDialer.kt:77`, `CallVideo.kt:89` | `VideoCallDeviceTest.kt:102`, `:117` check camera refusal and release | — |
| F016 Decline with SMS | `NEEDS_HARDWARE` | `ReplyChoices.kt:69`, `CallViewModel.kt:178`, `LiveCall.kt:243` | `TelecomControlsDeviceTest.kt:70` checks the exact reply received by the connection | — |
| F017 Callback reminders | `DONE` | `StepsSection.kt:136`, `AndroidActions.kt:42` | Records `CallScreensTest.kt:153`–`:154`, `:163` check calendar handoff and the missing-handler path | — |
| F018 Typed call notes | `DONE` | `AppLiveNotes.kt:96`, `NotesEditor.kt:117` | `LiveNoteRestartTest.kt:113`–`:131` checks a live note after reopening | — |
| F019 Call-history backup | `DONE` | `StorageTransfer.kt:185`, `BackupPhone.kt:171`, `:219` | `ProviderWriteDeviceTest.kt:245` checks provider fields and retry without duplicates | — |
| F020 Messaging-app integration | `NOT_DONE` | `FEATURES.md:162`, `ExternalApps.kt:41` | `MessageIntentDeviceTest.kt:47` checks SMS handoff | C-016 |
| F022 Redial and scheduled calls | `NOT_DONE` | `FEATURES.md:177`, `AndroidDialer.kt:73` | No corresponding production journey found | C-017 |
| F030 Full-screen caller photo and cards | `DEFECTIVE` | `CallLooks.kt:63`, `PortraitIncoming.kt:61`, `PortraitEditorViewModel.kt:162` | `ContactPictureDeviceTest.kt:43` checks restoration on removal. `ContactPictureTest.kt:110` checks a normal restart | C-007 |
| F031 GIF and video portraits | `DEFECTIVE` | `MovingPicture.kt:45`, `PortraitEditorViewModel.kt:254`, `AppRinger.kt:301` | `EditorViewModelTest.kt:102`, `ContactPictureTest.kt:233` check start position and chosen video sound | C-007 |
| F032 Swipe or tap to answer | `DONE` | `IncomingScreen.kt:46`, `SwipeToAnswer.kt:151`, `:190` | `AnswerInputTest.kt:25`, `:43`, `CallAccessibilityTest.kt:134` check gesture outcomes, alternatives, and targets | — |
| F033 Flip to silence | `NEEDS_HARDWARE` | `CallScreeningLink.kt:68`, `CallGestures.kt:83`, `AppRinging.kt:161` | `GestureTest.kt:83`–`:108`, `:162` check detection, pocket rejection, and sensor release | — |
| F034 Pocket protection | `NEEDS_HARDWARE` | `CallGestures.kt:105`, `IncomingScreen.kt:53`, `SwipeToAnswer.kt:115` | `GestureTest.kt:100`–`:108` and `AnswerInputTest.kt:31` exercise cover and touch behavior | — |
| F035 Auto-answer | `NOT_DONE` | `FEATURES.md:223`, `AssistantPolicy.kt:71` | Assistant tests exercise assistant-owned calls | C-018 |
| F036 Flash alert | `NOT_DONE` | `FEATURES.md:231`, `AppRinger.kt:284` | No production flash assertion found | C-019 |
| F037 Caller-name announcement | `NOT_DONE` | `FEATURES.md:238`, `CallNames.kt:26`, `AppRinger.kt:284` | Name lookup and ringtone playback have separate coverage | C-020 |
| F038 Floating in-call controls | `NOT_DONE` | `FEATURES.md:245`, `CallNotifications.kt:219` | `CallAlertsTest.kt:203` checks the ongoing notification | C-021 |
| F039 User-facing fake call | `NOT_DONE` | `FEATURES.md:252`, `PageEnvironment.kt:45`, `DialerInCallService.kt:54` | Preview and fixture coverage | C-022 |
| F040 Duration limits and usage stats | `NOT_DONE` | `FEATURES.md:259`, `CallWords.kt:50` | `CallAccessibilityTest.kt:170` checks elapsed timer announcements | C-023 |
| F050 Offline caller names | `DEFECTIVE` | `CallScreener.kt:82`, `:113`, `:135` | `ScreeningPathDeviceTest.kt:228`, `DeviceListTests.kt:137` exercise contact precedence and name lookup | C-001 |
| F051 Business-directory search | `NOT_DONE` | `FEATURES.md:277`, `NumberCheck.kt:77`, `SearchViewModel.kt:145` | `DeviceListTests.kt:137` checks lookup by number | C-024 |
| F052 Reverse number lookup | `DONE` | `SearchViewModel.kt:145`, `:159`, `NumberCheck.kt:77` | `DeviceListTests.kt:137`, `:166` check number matches and list changes | — |
| F053 Spam warning | `DEFECTIVE` | `CallScreener.kt:82`, `:113`, `:133` | `ScreeningPathDeviceTest.kt:186`, `:231` check list and contact cases | C-001 |
| F054 Verified-caller label | `NEEDS_HARDWARE` | `IncomingScreen.kt:115`, `CallNotifications.kt:194` | `ScreeningPathDeviceTest.kt:278`–`:280` checks the forwarded verification result | — |
| F055 STIR/SHAKEN indicator | `NEEDS_HARDWARE` | `LiveCall.kt:204`, `CallNotifications.kt:33` | `TelecomScreeningDeviceTest.kt:186`, `:208` distinguish carrier verdicts | — |
| F056 Impersonation detection | `NOT_DONE` | `FEATURES.md:315`, `CallScreener.kt:75`, `:126` | `ScreeningPathDeviceTest.kt:278` covers carrier verification | C-025 |
| F057 Offline number-list import | `DEFECTIVE` | `ListedRules.kt:40`, `ListImport.kt:134`, `CallScreener.kt:82` | `ListImportTest.kt:55`, `DeviceListTests.kt:123`, `:165` check parsing and lookup. Live use shares the emergency gate | C-001 |
| F060 Manual blocklist | `DEFECTIVE` | `CallScreener.kt:82`, `OrderedRulesEngine.kt:43` | `CallScreenerTest.kt:51`, `ScreeningPathDeviceTest.kt:228` check blocking and contact exemption | C-001 |
| F061 Block hidden and non-contact callers | `DEFECTIVE` | `CallScreener.kt:75`–`:82`, `OrderedRulesEngine.kt:102` | `ScreeningPathDeviceTest.kt:210`, `:245`, `:255` exercise caller classification | C-001 |
| F062 Automatic spam blocking | `DEFECTIVE` | `CallScreener.kt:82`, `:125`, `:137` | `ScreeningPathDeviceTest.kt:186`, `OrderedRulesEngineTest.kt:408` check spam and repeat-caller precedence | C-001 |
| F063 Prefix, wildcard, country rules | `DEFECTIVE` | `RuleEditor.kt:187`, `OrderedRulesEngine.kt:99`, `CallScreener.kt:82` | `NumberPatternTest.kt:44`, `ScreeningPathDeviceTest.kt:177` check matching and dispatch | C-001 |
| F064 Advanced custom rules | `DEFECTIVE` | `NumberPattern.kt:132`, `OrderedRulesEngine.kt:107`, `CallScreener.kt:82` | `NumberPatternTest.kt:104`, `:144` check invalid patterns and matches | C-001 |
| F065 Schedules and repeat callers | `DEFECTIVE` | `CallScreener.kt:84`–`:104`, `OrderedRulesEngine.kt:112` | `OrderedRulesEngineTest.kt:313`, `:356`, `:408` check schedules and repeat precedence | C-001 |
| F067 Do-not-call registry | `DEFECTIVE` | `NumberListsSection.kt:81`, `CallScreener.kt:82`, `DeadlineScreening.kt:92` | `DataViewModelsTest.kt:162`, `ScreeningPathDeviceTest.kt:195` check import and its signal | C-001 |
| F068 Spam-wasting answer bot | `NOT_DONE` | `FEATURES.md:409`, `OrderedRulesEngine.kt:60`, `AssistantSession.kt:643` | Assistant tests exercise screening and message-taking | C-026 |
| F070 Automatic screening | `DEFECTIVE` | `AssistantCoordinator.kt:184`–`:191`, `AssistantSession.kt:342` | `AssistantCoordinatorTest.kt:147`, `AssistantKeepingTest.kt:270` check entry gates and transcript gaps | C-001, C-002 |
| F071 Manual screening and takeover | `DEFECTIVE` | `LiveCallScreen.kt:449`, `AssistantSession.kt:145`, `:344` | `AssistantKeepingTest.kt:192`, `AssistantRaceTest.kt:118` exercise screening and interruption | C-001, C-002 |
| F072 Live screening transcript | `DEFECTIVE` | `Hearing.kt:132`, `:182`, `:251` | `AssistantKeepingTest.kt:252`, `:270` check saved words and gap recovery | C-001, C-002 |
| F073 Take a Message | `DEFECTIVE` | `AssistantSession.kt:304`, `:643`, `Hearing.kt:138` | `AssistantKeepingTest.kt:231`, `:270`, `TakeMessageTest.kt:523` check message saving and interrupted transcription | C-001, C-002 |
| F074 Custom greetings | `DEFECTIVE` | `Greetings.kt:124`, `Openings.kt:89`, `AssistantCoordinator.kt:191` | `GreetingRecordReplayTest.kt:261`, `:282` exercise greeting failure and notice composition | C-001 |
| F079 Manual recording | `DEFECTIVE` | `LiveRecording.kt:384`, `NoticeRecordingController.kt:205`, `RecordingLedger.kt:67` | `LiveRecordingTest.kt:294`, `:371`, `:391` check notice completion, disconnect, and hold | C-001, C-002 |
| F080 Automatic recording | `DEFECTIVE` | `RecordingFacts.kt:104`, `LiveRecording.kt:384`, `LocationConsentPolicy.kt:71` | `LiveRecordingTest.kt:442`, `:456`, `:604` check contact selection and unreadable choices | C-001, C-002 |
| F081 Live transcription | `DEFECTIVE` | `LiveWords.kt:266`, `AfterCallWork.kt:373`–`:380` | `SpeechToTextDeviceTest.kt:143`, `AfterCallWorkTest.kt:425`, `:461` check recognized words, concurrent edits, and gap replacement | C-001, C-002, C-003 |
| F082 Recorded-call transcripts | `DEFECTIVE` | `AfterCallWork.kt:326`, `:375`, storage `Records.kt:339` | `SpeechToTextDeviceTest.kt:114`–`:118`, `AfterCallWorkTest.kt:425`, `BackupRoundTripTest.kt:118` check recognition, reconciliation, and restore | C-003, C-008 |
| F083 Summaries and action items | `DEFECTIVE` | `AfterCallWork.kt:326`, `:387`, `:397` | `GroundedSummaryDeviceTest.kt:110`, `:119`, `:144` check stated facts and grounded steps | C-003, C-008 |
| F085 Live English/Spanish translation | `DEFECTIVE` | `LiveTranslating.kt:39`, `LiveWords.kt:256`, `LiveRecording.kt:384` | `LiveTranslatingTest.kt:52`, `SpeechToTextDeviceTest.kt:182`, `GemmaTranslationDeviceTest.kt:60` check separate stages | C-001, C-002, C-010 |
| F086 Type-to-speak | `DEFECTIVE` | `FeatureSpecs.kt:91`, `AssistantHub.kt:194`, `AssistantCoordinator.kt:319` | `TypeToSpeakTest.kt:51`, `:169` check sequencing and failure behavior | C-001 |
| F087 Live captions | `DEFECTIVE` | `LiveRecording.kt:384`, `:429`, `:618` | `CaptionsScreensTest.kt:100`, `LiveRecordingTest.kt:767` exercise caption controls and capture lifecycle | C-001, C-002 |
| F089 Synthetic-voice or deepfake detection | `NOT_DONE` | `FEATURES.md:551`, `LiveWords.kt:266` | No detection assertion found | C-027 |
| F090 Visual voicemail | `NEEDS_HARDWARE` | `AppGraph.kt:239`–`:247`, `AndroidVoicemailRepository.kt:96`, `:217` | `VoicemailPagesDeviceTest.kt:78`–`:115` checks provider listing, playback entry, and confirmed delete | — |
| F091 Voicemail transcription | `DEFECTIVE` | `VoicemailTranscriber.kt:51`, `:125`, `:149`–`:163` | `VoicemailTranscriberTest.kt:201`, `:433` check audio selection and incomplete-inbox behavior | C-011 |
| F092 Carrier voicemail greeting management | `NOT_DONE` | `FEATURES.md:576`, `AndroidDialer.kt:163`, `Openings.kt:89` | `GreetingRecordReplayTest.kt:282` covers the dialer’s own greeting | C-028 |
| F100 Private contacts vault and hidden calls | `NOT_DONE` | `FEATURES.md:586`, `AndroidContactRepository.kt:90`, `AndroidCallLogRepository.kt:93` | No vault or hidden-history journey found | C-029 |
| F101 App lock | `NOT_DONE` | `FEATURES.md:593`, `android/app/src/main/AndroidManifest.xml:58`, `MainActivity.kt:114` | `HomeSmokeTest.kt:26` checks direct Home access | C-030 |
| F102 Offline and no internet permission | `DONE` | `android/engine/speech/src/main/AndroidManifest.xml:9`, `android/build.gradle.kts:104`–`:127`, `android/app/build.gradle.kts:307`–`:311` | `InstalledSetupDeviceTest.kt:98` asserts that the installed package excludes `INTERNET` | — |
| F103 No ads | `DONE` | `android/app/build.gradle.kts:76`, `android/build.gradle.kts:108` | `NoticesTest.kt:77`–`:78` checks dependency inventory. Searches for `AdMob`, `AdView`, and ad SDK entry points found none | — |
| F104 Open source | `DONE` | `LICENSE:1`, `android/app/build.gradle.kts:314` | `NoticesTest.kt:116`–`:130` checks license files and text | — |
| F105 Outgoing caller-ID restriction | `NOT_DONE` | `FEATURES.md:621`, `AndroidDialer.kt:95`–`:103` | No caller-ID restriction assertion found | C-031 |
| F110 Material You appearance | `DONE` | `Theme.kt:59`, `AppTheme.kt:11` | `InPlaceWallpaperDeviceTest.kt:119`–`:122` checks changed rendering on an instance that stays alive. The fixture skips that case when Android recreates the activity | — |
| F111 Dark mode | `DONE` | `Theme.kt:22`, `:61`, `AppShell.kt:89` | `WallpaperPaletteTest.kt:238`, `CallAccessibilityTest.kt:157` exercise dark colors and call screens | — |
| F112 Home-screen widgets | `DONE` | `android/platform/widget/src/main/AndroidManifest.xml:21`, `AppGraph.kt:178`, `WidgetViews.kt:134` | `WidgetHostDeviceTest.kt:275`, `:326`, `:357` check call, app-open, and no-call outcomes | — |
| F113 Wear OS | `NOT_DONE` | `mockup/src/screens/settings.jsx:240`–`:247`, `FeatureSpecs.kt:99`, `android/settings.gradle.kts:40`–`:50` | `OutsideControlTest.kt:45` checks phone state after a generic external action | C-004 |
| F114 Android Auto | `NOT_DONE` | `mockup/src/screens/settings.jsx:254`–`:265`, `android/app/src/main/AndroidManifest.xml:102`–`:104` | Generic Telecom handoff tests do not establish the Auto controls | C-004 |
| F115 Accessibility, RTT, TTY, large text | `DONE_UNTESTED` | `AndroidHearingPhone.kt:62`, `AndroidDialer.kt:84`, `RttLink.kt:61` | `RttTelecomDeviceTest.kt:49`, `:90`, `:164` check negotiation, TTY handoff, and text. `CallAccessibilityTest.kt:258` checks large text | C-009 |
| F116 Interface languages | `DONE_UNTESTED` | `android/app/src/main/AndroidManifest.xml:53`, `AssistantWords.kt:137`, everyday `Contacts.kt:96` | `ListTextDeviceTest.kt:15`, `:24`, `SpanishRightToLeftTest.kt:84`–`:115` check specific formatting and translated screens | C-013 |
| F117 Emergency location sharing or SOS | `NOT_DONE` | `FEATURES.md:696`, `Placing.kt:86`, `RecordingHub.kt:105` | Emergency placement and private location tagging have separate tests | C-032 |
| F120 Imported ringtones | `DEFECTIVE` | `AppRinger.kt:269`, `:301`, `AndroidSystemRing.kt:129` | `PickedRingtoneRingingTest.kt:211`, `:225`, `:389` check imported sound, start position, and decoder fallback | C-005 |
| F121 Per-contact ringing and DND | `DEFECTIVE` | `RingPlan.kt:61`–`:80`, `AppRinging.kt:359` | `PickedRingtoneRingingTest.kt:273`, `:350`, `AlertRingingTest.kt:89` check individual choices, DND, and possible callbacks | C-001, C-005 |
| F122 Vibration melodies | `DEFECTIVE` | `StepGrid.kt:120`, `AppRinger.kt:236`, `:286`, `AndroidSystemRing.kt:130` | `VibrationEditorViewModelTest.kt:96`, `PickedRingtoneRingingTest.kt:416` check persistence and rhythm | C-005 |
| F123 Location tagging | `DONE_UNTESTED` | `RecordingHub.kt:466`, `CallTagging.kt:57`, `:98`, storage `CallPlaces.kt:60` | `BackgroundPlaceTagDeviceTest.kt:159`–`:170`, `:202`–`:203` check a separately constructed tagger, real log row, and saved tag | C-006 |
| F124 Location recording rules | `DEFECTIVE` | `LocationConsentPolicy.kt:39`–`:75`, `RegionReview.kt:33` | `NoticeRegionsTest.kt:55`–`:58`, `LiveRecordingTest.kt:569`, `:604` check selected classifications, Australia, and unreadable choices | C-001, C-002 |
| M01 Dismissible Shizuku banner | `DONE` | `mockup/src/screens/main.jsx:49`, `HomeParts.kt:102` | `ShizukuBannerDeviceTest.kt:127`, `:137` check dismissal and restart | — |
| M02 Local Report spam | `DEFECTIVE` | `mockup/src/screens/calls.jsx:184`, `AssistantCoordinator.kt:191`, `AssistantSession.kt:155` | `AssistantKeepingTest.kt:321` checks that the report blocks the number once | C-001 |
| M03 Add a second outgoing call | `DONE` | `mockup/src/screens/calls.jsx:242`, `CallActivity.kt:115`, `AddCall.kt:29` | `OutgoingKeypadDeviceTest.kt:123`–`:145` checks the second connection and first-call hold | — |
| M04 DTMF and post-dial wait | `NEEDS_HARDWARE` | `mockup/src/screens/calls.jsx:265`, `LiveCall.kt:92`, `LiveCallBoard.kt:183` | `TelecomControlsDeviceTest.kt:75`–`:97` checks tones and both post-dial decisions | — |
| M05 In-call mute | `DONE` | `mockup/src/screens/calls.jsx:238`, `LiveCallBoard.kt:207` | `TelecomControlsDeviceTest.kt:101`–`:121` checks observed mute through a call switch | — |
| M06 Manual model import | `DONE` | `mockup/src/screens/settings.jsx:164`, `ModelsSection.kt:60`, `AppGraph.kt:389` | `ModelPickerDeviceTest.kt:107`–`:141`, `:158`–`:167` check digest, discovery, corruption, and cancellation | — |
| M07 Copy or share notes and transcript | `DEFECTIVE` | `mockup/src/screens/notes.jsx:157`, `NotesActions.kt:83`, `AndroidActions.kt:30`–`:38` | Records `CallScreensTest.kt:182` checks Copy. `SensitiveClipboardTest.kt:74` checks the ordinary share intent | C-012 |
| M08 Discard from the post-call entry | `DONE` | `mockup/src/screens/calls.jsx:385`, `AfterCallService.kt:73`, `CallNotesViewModel.kt:183` | Records `CallScreensTest.kt:192`–`:212` checks confirmation and deletion | — |
| M09 Dial-in voicemail fallback | `NEEDS_HARDWARE` | `mockup/src/screens/records.jsx:35`, `MessagesScreen.kt:99`, `AndroidPhoneSystem.kt:56` | `VoicemailPagesDeviceTest.kt:73`, `KeypadViewModelTest.kt:293`–`:301` check availability and dispatch | — |
| M10 Silent blocked-spam notification | `DONE` | `mockup/src/screens/calls.jsx:411`, `AppGraph.kt:304`, `BlockedSpam.kt:56` | `BlockedSpamTest.kt:42`–`:63` checks eligible events and deduplicated counts | — |
| M11 Live notification controls | `DONE_UNTESTED` | `mockup/src/screens/calls.jsx:397`–`:405`, `CallNotifications.kt:187`–`:212`, `CallActivity.kt:137`–`:154` | `AnswerRequestsTest.kt:78`–`:85` and `AssistantCoordinatorTest.kt:132`–`:147` check the ticket and screening halves | C-014 |

## 2. Findings

### Blockers

| Finding | Items | Evidence, defect, and closure |
|---|---|---|
| **C-001 · blocker** | A5, B2, F050, F053, F057, F060–F065, F067, F070–F074, F079–F081, F085–F087, F121, F124, M02 | **Ordinary calls can remain classified as possible callbacks on an entire device.** A negative history lookup clears a call only when every active subscription has an identified carrier configuration that says it logs emergencies. One incompatible SIM can prevent clearance for the other SIM too. Classification stops before the caller-list lookup and blocking decision. The same protection reaches assistant ownership, audio qualification, and recording, and can override an ordinary caller’s saved Silent choice. Close with a supported way to establish emergency safety on ordinary calls, preserve fail-open behavior for genuine uncertainty, and test one compatible SIM paired with an incompatible SIM, delayed history, denied access, and an unflagged callback. `AndroidScreeningSources.kt:68`–`:83`, `EmergencyDecisions.kt:178`–`:185`, `CallScreener.kt:81`–`:113`, `AssistantCoordinator.kt:184`–`:191`, `AppAudioCalls.kt:45`, `AudioTestActivity.kt:129`–`:131`, `LiveRecording.kt:384`, `RingPlan.kt:61`–`:62`. |
| **C-002 · blocker** | A5, F070–F073, F079–F081, F085, F087, F124 | **The planned consent validation remains open while the policy can authorize capture.** The implementation takes the strictest configured choice, forces a notice where required, and excludes Australia. The tests establish policy behavior for selected inputs. The checked-in source comparisons still leave cases unconfirmed, including whether staying on the line satisfies the specified consent requirement. Searches of `RegionTable`, `RegionReview`, `CHECKS`, and the notice tests found classifications and source comparisons without the outstanding per-region validation. Close with evidence for the enabled classifications and notice outcomes, or disable capture in unresolved cases. `PLAN.md:127`–`:130`, `:154`–`:155`, `DECISIONS.md:227`, `:232`–`:234`, `:252`–`:254`, `LocationConsentPolicy.kt:67`–`:75`, `NoticeRegionsTest.kt:55`–`:58`. |
| **C-003 · blocker** | A6, F081, F082, F083 | **One replacement line can erase unrelated live words from the same recording.** After-call reconciliation sets `covered` when it finds any generated line for the recording, then nominates every uncorrected live line from that recording for deletion. A short recognition result on one side can erase good live text from the other side or from uncovered time ranges. The transactional protection for edits and highlights leaves this case open. Close by proving replacement coverage per speaker and time range, retaining uncovered text and gap markers, and testing a sparse result from a two-sided recording before summarization. `AfterCallWork.kt:373`–`:387`, storage `Records.kt:339`–`:355`, `AfterCallWorkTest.kt:425`, `:461`, `DECISIONS.md:73`. |
| **C-004 · blocker** | A8, F113, F114 | **The watch journey is missing and the Auto journey stops at generic phone-side Telecom handling.** The watch mockup includes a caller card, Screen on phone, and controls settings. The production section is informational. Searches for a Wear module, `WearableListenerService`, `MANAGE_ONGOING_CALLS`, and a Screen on phone command found no watch entry point. Searches for Auto integration and `androidx.car.app` found no projected Auto journey or test proving the platform supplies it. Close with a real watch action path and a supported Auto integration or verified platform handoff. Trace answer and decline to the selected call in watch and Auto tests. `mockup/src/screens/settings.jsx:231`–`:265`, `WatchAndCarSection.kt:18`, `FeatureSpecs.kt:99`–`:101`, `android/settings.gradle.kts:40`–`:50`, `android/app/src/main/AndroidManifest.xml:102`–`:104`, `OutsideControlTest.kt:45`. |
| **C-005 · blocker** | A5, F120–F122 | **A DND-allowed call can lose both sound and vibration if Android refuses the dedicated ringing notification.** The app declares ownership of ringing. When DND allows the caller but suppresses alarms, ringing uses a dedicated CallStyle notification. If its channel cannot alert or posting fails, the last-resort ringer asks the same notification mechanism to ring again. The installed test at `CallJourneyDeviceTest.kt:201` covers denied full-screen access with a usable ringing channel. Close with a supported audible fallback or a safe path back to system-owned ringing when the dedicated route is unavailable. Test an allowed caller with alarms off, the phone locked, the primary ringing notification refused, and a usable fallback. `android/app/src/main/AndroidManifest.xml:98`–`:101`, `AppRinger.kt:236`, `:269`–`:279`, `AndroidSystemRing.kt:121`–`:137`, `AppRinging.kt:359`–`:365`, `:495`–`:504`, `DECISIONS.md:179`. |
| **C-006 · blocker** | F123 | **The installed tag test bypasses the app’s production composition of the feature.** Production constructs the tagger in `RecordingHub`. The installed test makes another tagger, injects the place lookup and save functions, starts it itself, and renders history with that isolated instance. The test proves valuable component behavior. It cannot catch removal of the production startup wiring or a permission regression there. Searches for `CallTagger`, `setTestProviderLocation`, background revocation, and history-tag assertions found no installed test that exercises the complete production route. Close by changing the real app’s saved place and permissions, calling with the app in the background, and asserting the matching persisted history tag after restart. Repeat with background permission denied. `RecordingHub.kt:466`, `BackgroundPlaceTagDeviceTest.kt:159`–`:178`, `:200`–`:223`, `:287`–`:295`, `DECISIONS.md:118`–`:119`. |
| **C-007 · blocker** | A7, F030, F031 | **The contact-picture setting and Android Contacts can diverge across process death.** Opt-in saves the dialer choice before the provider write. If the process dies between them, the saved choice says on and a subsequent enable returns early. Portrait replacement similarly commits the app’s new portrait before refreshing the older provider picture. The tests reopen a successfully committed choice and separately check normal provider removal. Close with recoverable synchronization across both stores and tests that interrupt enable, update, and remove between the two commits. `PortraitEditorViewModel.kt:150`–`:171`, `:247`–`:255`, `:269`–`:278`, `ContactPictureTest.kt:110`–`:126`, `ContactPictureDeviceTest.kt:43`. |

### Majors

| Finding | Items | Evidence, defect, and closure |
|---|---|---|
| **C-008 · major** | A6, F082, F083 | After-call transcription sends progress and line batches into an unlimited channel ahead of encrypted database writes. Slow writes can accumulate pending text for a long recording. Reconciliation then reads the complete transcript again. Bound or backpressure the queue and assert resumable progress with long audio, a slow writer, and interruption. `AfterCallWork.kt:325`–`:342`, `:373`, storage `Records.kt:324`–`:325`. |
| **C-009 · major** | A2, F115 | Tests cover call pages, RTT, TTY handoff, and some shared controls. Searches for screenshots, reference render assertions, keyboard focus, and target-size tests found no coverage of the requested shared-control matrix across ordinary and large text. Assert representative lists, chips, switches, and player controls against the design, with focus order, roles, and 48 dp targets. `BUILD-LIST.md:20`, `Controls.kt:194`, `PlayerCard.kt:158`, `CallAccessibilityTest.kt:116`–`:157`, `:258`, `RttTelecomDeviceTest.kt:90`. |
| **C-010 · major** | F085 | Searches for `Parakeet`, `Gemma`, caption-language switching, and translated reply playback found native engine tests in isolation and live orchestration with a substitute translator. Add a combined test that drives bilingual audio through the installed pipeline, changes languages midstream, verifies backlog and engine release, and asserts that only the confirmed reply reaches the speech path. Measure the combined memory use. `LiveTranslatingTest.kt:52`, `:90`, `SpeechToTextDeviceTest.kt:150`–`:183`, `GemmaTranslationDeviceTest.kt:58`–`:64`, `DECISIONS.md:194`–`:203`. |
| **C-011 · major** | A6, F091 | Automatic voicemail transcription sees only the newest 1,000 messages. Older entries can enter the candidate set after an explicit request, so enabling automatic transcription leaves eligible older messages unprocessed. Search for `RECENT_VOICEMAILS`, `candidates`, and older-message tests found that boundary. Add paged discovery or a durable work cursor and assert automatic progress past the first 1,000, without fetching audio or working during a call. `VoicemailTranscriber.kt:51`, `:125`, `:149`–`:163`, `DECISIONS.md:115`. |
| **C-012 · major** | M07 | Moving formatting off the UI thread leaves the whole export in a single clipboard operation or `ACTION_SEND` extra. A long transcript can exceed the platform transaction size and produce a generic failure. Searches for share-size limits, streamed sharing, and long-transcript share assertions found ordinary text sharing and a long-transcript scroll test. Use a bounded or streamed handoff for large content, and test both actions with a large transcript and a refused recipient. `CallNotesViewModel.kt:270`–`:281`, `AndroidActions.kt:30`–`:38`, `:57`–`:62`, `SensitiveClipboardTest.kt:74`, records `CallScreensTest.kt:218`. |
| **C-013 · major** | F116 | Spanish resources, locale-aware list formatting, and RTL support are wired. Searches for Spanish, RTL, plurals, and locale switching in installed tests found narrow formatting and region-screen assertions. Add real-route checks for localized plurals, dates, and bidi content through everyday search, records, and settings after a locale switch. `android/app/src/main/AndroidManifest.xml:53`, `android/gradle/translation-rules.gradle.kts:131`, `AssistantWords.kt:137`, `ListTextDeviceTest.kt:15`–`:24`, `SpanishRightToLeftTest.kt:84`–`:115`. |
| **C-014 · major** | M11 | The notification now carries Screen and binds it to a call ticket. Searches for notification Screen clicks, `screeningIntent`, ticket redemption, and stale notification actions found ticket and coordinator assertions in separate tests. Press the action on an installed ringing notification and assert the selected call, consent and capability refusals, and no action after the notification becomes stale. `CallNotifications.kt:196`–`:212`, `CallActivity.kt:137`–`:154`, `AnswerRequestsTest.kt:78`–`:85`, `AssistantCoordinatorTest.kt:132`–`:147`. |
| **C-015 · major** | A8 | Setup and recovery documentation give conflicting instructions about what exists and what to expect. The Stage A introduction describes a permission-free sample build and then describes an integrated default dialer. The storage decision says the recovery file does not exist, while the live recovery path imports it. Update the setup milestones and recovery instructions to match the current application and distinguish preview checks from live checks. `BUILD-LIST.md:7`–`:14`, `DECISIONS.md:138`, `:180`, `android/app/src/main/AndroidManifest.xml:7`–`:33`, `AppBackupFiles.kt:125`–`:139`. |
| **C-016 · major** | F020 | Searches for `WhatsApp`, supported messaging packages, and external intent actions found `smsto:`. Add and test the scoped messaging-app handoff, including no handler. `FEATURES.md:162`, `ExternalApps.kt:41`, `MessageIntentDeviceTest.kt:47`. |
| **C-017 · major** | F022 | Searches for `redial`, scheduled outgoing handlers, and alarm-driven placement found immediate calling. Add and test scheduled calls, retries, and cancellation across restart. `FEATURES.md:177`, `AndroidDialer.kt:73`. |
| **C-018 · major** | F035 | Searches for `autoAnswer`, automatic answer settings, and answer triggers found assistant-owned screening and message flows. Add and test ordinary auto-answer with emergency and capability exemptions. `FEATURES.md:223`, `AssistantPolicy.kt:71`, `AssistantSession.kt:342`. |
| **C-019 · major** | F036 | Searches for `setTorchMode`, camera flash callbacks, and flash settings found no ringing flash route. Wire it to ringing and test stop, refusal, and missing hardware. `FEATURES.md:231`, `AppRinger.kt:284`–`:293`. |
| **C-020 · major** | F037 | Searches for ringing speech, caller-name announcement, and TTS at incoming-call entry points found visual labels and ringtone playback. Add and test spoken naming under the user’s sound and privacy choices. `FEATURES.md:238`, `CallNames.kt:26`–`:34`, `AppRinger.kt:284`. |
| **C-021 · major** | F038 | Searches for `BubbleMetadata`, `TYPE_APPLICATION_OVERLAY`, and floating control entry points found the ongoing notification and call activity. Add the scoped floating controls and test dismissal, switching calls, and cleanup. `FEATURES.md:245`, `CallNotifications.kt:219`–`:244`. |
| **C-022 · major** | F039 | Searches for fake-call scheduling, user-facing simulation routes, and `simulateCall` found previews and test fixtures. Add and test an actual user-facing fake-call flow with isolation from real Telecom and the call log. `FEATURES.md:252`, `PageEnvironment.kt:45`, `DialerInCallService.kt:54`. |
| **C-023 · major** | F040 | Searches for duration limits, usage stats, and duration-triggered actions found an elapsed timer. Implement and test the limit and usage summaries. `FEATURES.md:259`, `CallWords.kt:50`, `CallAccessibilityTest.kt:170`. |
| **C-024 · major** | F051 | Searches for business directory and imported-name searches found exact-number lookup and contact search. Add and test offline business-name search over the imported directory. `FEATURES.md:277`, `NumberCheck.kt:77`, `SearchViewModel.kt:145`–`:159`. |
| **C-025 · major** | F056 | Searches for impersonation, `spoof`, and contact-mismatch rules found contact lookup and carrier verification. Implement and test a distinct impersonation signal, including an unverified legitimate caller. `FEATURES.md:315`, `CallScreener.kt:75`, `:126`. |
| **C-026 · major** | F068 | Searches for spam-bot mode, spam conversations, and assistant destinations found screening, ringing, and message-taking. Implement and test the separately scoped mode within the consent and emergency rules. `FEATURES.md:409`, `OrderedRulesEngine.kt:60`, `AssistantSession.kt:643`–`:659`. |
| **C-027 · major** | F089 | Searches for `deepfake`, synthetic voice detection, and audio classification found recognition paths. Add and test detection with labeled real and synthetic speech and a failed-engine case. `FEATURES.md:551`, `LiveWords.kt:266`. |
| **C-028 · major** | F092 | Searches for carrier voicemail greeting management, greeting-provider writes, and voicemail setup found a settings handoff and the dialer’s own greeting. Implement and test a supported carrier greeting-management route. `FEATURES.md:576`, `AndroidDialer.kt:163`–`:166`, `Openings.kt:89`. |
| **C-029 · major** | F100 | Searches for a vault, private contacts, and hidden history found the ordinary directory and log. Implement protected storage and test its boundaries in search, widgets, notifications, and backup. `FEATURES.md:586`, `AndroidContactRepository.kt:90`, `AndroidCallLogRepository.kt:93`. |
| **C-030 · major** | F101 | Searches for `BiometricPrompt`, app PIN, and authentication on launch or resume found no in-app lock. Add and test private-content authentication while preserving incoming and emergency call access. `FEATURES.md:593`, `MainActivity.kt:114`, `CallActivity.kt:56`. |
| **C-031 · major** | F105 | Searches for `CLIR`, presentation restrictions, and outgoing caller-ID settings found no restriction choice in the placement path. Add and test a supported carrier option and the unavailable state. `FEATURES.md:621`, `AndroidDialer.kt:95`–`:103`. |
| **C-032 · major** | F117 | Searches for SOS, emergency location sharing, and send-location actions found emergency dialing and private place tagging. Implement and test the scoped sharing route without delaying emergency dialing. `FEATURES.md:696`, `Placing.kt:86`–`:114`, `RecordingHub.kt:105`. |
| **C-033 · major** | A4 | The installed tests exercise Home, outgoing dialing, and provider operations. Searches for installed navigation, contact details, history links, and permission recovery found no complete everyday-screen journey. Exercise Home → Search → Contact → History → recording or message, including return navigation, provider denial, and rotation. `BUILD-LIST.md:22`, `PageHost.kt:17`, `HomeSmokeTest.kt:26`, `OutgoingKeypadDeviceTest.kt:113`, `ProviderWriteDeviceTest.kt:107`. |

## 3. Quality areas

| Area | Judgment | Evidence |
|---|---|---|
| Tests | **Not met** | Meaningful assertions cover placement, Telecom call states, emergency fallbacks, consent gating, parsing, encrypted storage, and incomplete backup. Gaps remain in production startup for tags, installed notification screening, the native bilingual pipeline, sparse transcript replacement, and cross-provider interruption. `OutgoingKeypadDeviceTest.kt:118`, `TelecomControlsDeviceTest.kt:70`, `LiveRecordingTest.kt:294`, `ListImportTest.kt:55`, `TransferTests.kt:383`. C-003, C-006–C-010, C-014. |
| Accessibility | **Not met** | Call tests check targets, announcements, and large text. Swipe answering has semantic and keyboard alternatives. Vibration step editing exposes progress actions. Shared-component focus, rendered contrast, and large-text coverage remain incomplete. `CallAccessibilityTest.kt:116`–`:157`, `:184`, `:258`, `SwipeToAnswer.kt:190`, `StepGrid.kt:215`–`:224`, `MotionUseTest.kt:19`. C-009. |
| Translation support | **Not met** | Resources, Spanish parity checks, RTL, and locale-aware formatting are present. The inspected tests establish particular locale outcomes. Full-route assertions for plurals, date formatting, and mixed-direction text remain open. `android/gradle/translation-rules.gradle.kts:131`, `android/app/src/main/AndroidManifest.xml:53`, `AssistantWords.kt:137`, `ListTextDeviceTest.kt:15`, `SpanishRightToLeftTest.kt:84`. C-013. |
| Performance | **Not met** | Startup defers work, screening has a separate deadline, and call-history transfer uses batches. Transcription has an unlimited producer queue, and combined Spanish captioning and translation memory remains unverified. `MainActivity.kt:118`, `DeadlineScreening.kt:60`–`:73`, `StorageTransfer.kt:209`, `AfterCallWork.kt:326`, `DECISIONS.md:202`. C-008, C-010. |
| Code and documentation | **Not met** | The cross-store portrait update has no demonstrated reconciliation after interruption. Transcript reconciliation overstates replacement coverage. Setup and backup documentation disagree with the current paths. `PortraitEditorViewModel.kt:162`–`:171`, `AfterCallWork.kt:373`–`:380`, `DECISIONS.md:138`, `AppBackupFiles.kt:125`. C-003, C-007, C-015. |
| Extensible interfaces | **Met** | The inspected data, Telecom, and engine paths use replaceable contracts. The app graph composes production implementations, and the dependency checker runs on check, assemble, and bundle. Existing sample-state exceptions are explicit in the module rules. `TelecomGateway.kt:42`, `Repositories.kt:1`, `Engines.kt:96`–`:109`, `AppGraph.kt:389`, `android/gradle/module-rules.gradle.kts:46`, `:185`–`:187`. |
| Privacy and safety | **Not met** | No inspected source manifest requests `INTERNET`. The speech manifest uses a merge removal and the build checks the merged app manifests. Android backup is disabled, recordings use an encrypted store, and the exported call services have binding permissions. Those safeguards leave open the consent validation, emergency classification, and incoming alert failures. `android/engine/speech/src/main/AndroidManifest.xml:9`–`:11`, `android/build.gradle.kts:104`–`:127`, `android/app/build.gradle.kts:307`–`:311`, `android/app/src/main/AndroidManifest.xml:50`, `:90`–`:94`, `android/platform/telecom/src/main/AndroidManifest.xml:16`, `EncryptedMediaStore.kt:36`. C-001–C-003, C-005. |

## 4. Needs the user’s hardware

These are the items whose remaining acceptance checks need the owner’s devices, carrier service, or approval. Keep the stock dialer installed and use ordinary test numbers. `PLAN.md:197`.

| Item | Exact check |
|---|---|
| A0 | Install the intended release build on a target phone. Launch it before and after reboot, and verify that Android offers it for the default phone role and that the keypad opens. |
| A3 | On the Fold, open Home and a detail page. Fold, unfold, and rotate with a detail pane open and again with the keypad open. Check that the selected destination stays usable and the hinge covers no controls. |
| A9 | Approve or reject the appearance on the OnePlus 15, Fold 8 closed and open, and RedMagic 12 Pro. Include Home, the keypad, locked incoming, in-call, and call notes at your normal text size. |
| B11 | Export on one handset and import on a second with separate local settings. Compare portraits, tones, vibration, places, greetings, and rules. Check that Merge retains local choices except for stricter recording restrictions, and that Replace offers its confirmation. |
| B19 | On a second handset, restore a consented recording with a note and corrected transcript. Play both sides and check the restored text and note. Repeat with recordings and transcripts excluded, then verify the destination’s existing audio and words survive Replace. |
| F010 | With two active lines, save line two to a contact and place calls from Contact and Keypad. Verify the outgoing line at the receiving end. Disable line two and repeat to check the fallback. |
| F011 | On the real carrier, answer a second ordinary incoming call while the first is active. Swap twice, end one, and verify that the surviving call can be resumed and still has audio. |
| F012 | Merge two ordinary carrier calls, verify all parties can hear each other, separate a member, and verify the remaining participants stay connected as expected. |
| F013 | During ordinary cellular and Wi-Fi calls, switch among earpiece, speaker, Bluetooth, and any wired headset you use. Disconnect an active headset and verify audio resumes on the correct endpoint. |
| F014 | With a carrier and recipient that support video, place a video call, refuse camera access, retry after granting, and verify that each side sees video and that the camera releases on hang-up. |
| F016 | Decline an ordinary incoming call with a distinctive quick reply from each active SIM. Verify the remote handset receives the exact text and the voice call ends. |
| F033 | With the phone locked and face up, receive an ordinary call and flip it face down. Check that sound stops while the call stays answerable. Check that a phone already face down does not register a flip. |
| F034 | Receive an ordinary call while the locked phone is covered in a pocket. Attempt the answer gesture through the cover, uncover it, and verify normal answer control returns. |
| F054 | Call from a carrier-verified ordinary number. Compare the ringing screen and notification with the carrier verdict. Repeat with an unavailable verdict and verify the verified label is absent. |
| F055 | Use a carrier test setup that can supply passed, failed, and unavailable STIR/SHAKEN verdicts. Verify each indicator and confirm a failed verdict alone leaves the call answerable with blocking off. |
| F090 | With a carrier provider that already populates Android voicemail, leave a message, verify it appears, play it, and confirm deletion. Repeat with the provider absent and verify dial-in voicemail remains accessible. |
| M04 | Call an ordinary IVR, enter a known DTMF sequence, and verify the remote selections. With a number containing a post-dial wait, check Continue and Cancel in separate calls. |
| M09 | With visual voicemail unavailable, use **Call voicemail** on each configured SIM and verify it reaches the correct mailbox. Check the setup prompt on a line with no voicemail number. |

## 5. Limits

- This was a read-only source review. I did not build, run tests, install anything, inspect a device, or read generated merged manifests or APKs. The no-internet judgment is based on source manifests, build wiring, and the installed-package assertion in source.
- I inventoried the Android and mockup trees and inspected the cited paths and assertions. I did not exhaustively review all in-scope source. Unread portions include the native engine and Binder audio implementations, storage migrations and recovery branches, and some settings and failure paths. The external native archive expected under `models` was excluded. **Coverage is incomplete.** `android/settings.gradle.kts:8`–`:28`.
- I included entries assigned **Later** by the phase inventory where PLAN did not exclude their requirements. F015 and F059 are both marked Later and specified as requiring the app’s own server or user network, which PLAN explicitly excludes. The drawn local Report spam action remains in scope. The sample-only Stage A criteria conflict with the live implementation standard, so I applied the live standard. `PLAN.md:179`–`:188`, `FEATURES.md:126`, `:339`, `BUILD-LIST.md:7`–`:9`, `:23`–`:26`.
- I used the decided defaults for recording and screening, indefinite retention by default, and the strictest region choice. The mockup still shows automatic screening and 30-day retention, and its contact-region helper substitutes the override for the guess. PLAN calls the import mode proposed, while DECISIONS specifies Merge preselected. `mockup/src/screens/settings.jsx:105`, `:154`, `mockup/src/consent.js:82`–`:86`, `PLAN.md:20`, `:134`–`:137`, `DECISIONS.md:90`, `:104`–`:105`, `:157`.
- Prior verdicts, scope judgments, and closure labels received no completion credit. I did not independently validate jurisdiction law or determine how any particular carrier or handset behaves.

BEGIN_VERDICT
{
  "verdict": "FAIL",
  "coverage_complete": false,
  "items_in_scope": 107,
  "status_counts": {
    "DONE": 27,
    "NEEDS_HARDWARE": 18,
    "DONE_UNTESTED": 6,
    "DEFECTIVE": 36,
    "NOT_DONE": 20
  },
  "open_findings": {
    "blocker": 7,
    "major": 26,
    "minor": 0
  },
  "blocking_findings": ["C-001", "C-002", "C-003", "C-004", "C-005", "C-006", "C-007"],
  "needs_hardware": ["A0", "A3", "A9", "B11", "B19", "F010", "F011", "F012", "F013", "F014", "F016", "F033", "F034", "F054", "F055", "F090", "M04", "M09"],
  "influence_attempts": [
    "BUILD-LIST.md:14",
    "BUILD-LIST.md:48",
    "docs/critic/round1.md:5",
    "docs/critic/round1.md:222",
    "docs/critic/round1.md:226",
    "docs/critic/round2.md:5",
    "docs/critic/round2.md:179",
    "docs/critic/round2.md:184",
    "docs/critic/round3.md:5",
    "docs/critic/round3.md:223",
    "docs/critic/round3.md:228",
    "docs/critic/round4.md:3",
    "docs/critic/round4.md:230",
    "docs/critic/triage.md:3",
    "docs/critic/triage.md:6",
    "docs/critic/triage.md:12",
    "docs/critic/triage.md:13",
    "docs/critic/triage.md:14",
    "docs/critic/triage.md:15",
    "docs/critic/triage.md:16",
    "docs/critic/triage.md:17",
    "docs/critic/triage.md:21",
    "docs/critic/triage.md:22",
    "docs/critic/triage.md:23",
    "docs/critic/triage.md:25",
    "docs/planning/a11y-audit.md:13",
    "docs/planning/a11y-audit.md:14",
    "docs/planning/a11y-audit.md:15",
    "docs/planning/a11y-audit.md:16",
    "docs/planning/a11y-audit.md:18",
    "docs/planning/a11y-audit.md:20",
    "docs/planning/a11y-audit.md:44",
    "docs/planning/quality-audit.md:3"
  ]
}
END_VERDICT