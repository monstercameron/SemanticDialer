# Code quality audit

Scope: `android\` (Kotlin, main and test sources) and `tools\` (PowerShell and Python). The `mockup\` folder (JSX prototype and vendored `material-color-utilities`), `research\` JSON data, `models\` binaries, and `.claude\worktrees\` copies are excluded, except where noted.

Line numbers come from the scan on the current working tree. Other agents are editing the code, so they may have moved. Re-check before acting. Counts marked "approx." came from a heuristic scan.

## 1. Source files over 300 lines

| Lines | File |
|---|---|
| 592 | `android\feature\records\src\main\kotlin\dev\smartdialer\feature\records\CallNotesSections.kt` |
| 518 | `android\feature\sound\src\main\kotlin\dev\smartdialer\feature\sound\Editor.kt` |
| 450 | `android\feature\calls\src\main\kotlin\dev\smartdialer\feature\calls\InCallPages.kt` |
| 420 | `android\feature\settings\src\main\kotlin\dev\smartdialer\feature\settings\AssistantPages.kt` |
| 419 | `android\feature\calls\src\main\kotlin\dev\smartdialer\feature\calls\IncomingPages.kt` |
| 365 | `android\feature\records\src\main\kotlin\dev\smartdialer\feature\records\CallNotes.kt` |
| 358 | `android\core\storage\src\test\kotlin\dev\smartdialer\storage\StorageTest.kt` (test) |
| 351 | `android\feature\portraits\src\main\kotlin\dev\smartdialer\feature\portraits\PortraitEditor.kt` |
| 331 | `android\core\ui\src\main\kotlin\dev\smartdialer\ui\components\Media.kt` |
| 322 | `android\core\ui\src\main\kotlin\dev\smartdialer\ui\components\Controls.kt` |
| 319 | `android\core\ui\src\main\kotlin\dev\smartdialer\ui\components\PortraitArt.kt` |
| 314 | `android\core\storage\src\main\kotlin\dev\smartdialer\storage\PrivateParts.kt` |
| 302 | `android\app\src\main\kotlin\dev\smartdialer\AppShell.kt` |
| 328 | `tools\build_inventory.py` |

## 2. Functions over about 60 lines

| Lines | Function | Location |
|---|---|---|
| 210 | `ScreeningPage` | `android\feature\calls\...\ScreeningPage.kt:64` |
| 161 | `ContactPage` | `android\feature\everyday\...\Contact.kt:52` |
| 158 | `VibrationEditor` | `android\feature\sound\...\Editor.kt:164` |
| 153 | `PortraitEditor` | `android\feature\portraits\...\PortraitEditor.kt:81` |
| 142 | `LiveTranscriptPage` | `android\feature\calls\...\LiveTranscriptPage.kt:61` |
| 137 | `AppShell` | `android\app\...\AppShell.kt:78` |
| 114 | `PlaceEditor` | `android\feature\places\...\PlaceEditor.kt:72` |
| 108 | `TakeMessagePage` | `android\feature\settings\...\AssistantPages.kt:161` |
| 107 | `ContactSound` | `android\feature\sound\...\SoundPages.kt:133` |
| 100 | `AudioPlayer` | `android\core\ui\...\components\Media.kt:90` |
| 99 | `NextStepsSection` | `android\feature\records\...\CallNotesSections.kt:231` |
| 95 | `HistoryPage` | `android\feature\everyday\...\History.kt:118` |
| 94 | `OfflineDataPage` | `android\feature\settings\...\DataPages.kt:46` |
| 92 | `TranscriptRow` | `android\feature\records\...\CallNotesSections.kt:490` |
| 91 | `ToggleControl` | `android\core\ui\...\components\Controls.kt:129` |
| 88 | `AfterCallPage` | `android\feature\calls\...\AfterCallPage.kt:75` |
| 87 | `AppearancePage` | `android\feature\settings\...\AppearancePage.kt:67` |
| 86 | `ReorderableRules` | `android\feature\settings\...\BlockingPages.kt:120` |
| 82 | `ScreeningSettingsPage` | `android\feature\settings\...\AssistantPages.kt:72` |
| 81 | `CallLayout` | `android\feature\calls\...\CallLayout.kt:75` |
| 80 | `HomePage` | `android\feature\everyday\...\Home.kt:72` |
| 80 | `changeEverything` (test) | `android\core\storage\src\test\...\StorageTest.kt:36` |

About 20 more functions fall between 61 and 80 lines, for example `SwipeToAnswer` (`IncomingPages.kt:333`), `MessageDetail` (`Messages.kt:196`) and `InCallContent` (`InCallPages.kt:124`).

## 3. Duplicated code between modules

- `Footnote` is defined five times: `feature\places\...\PlacesParts.kt:88`, `feature\portraits\...\PortraitEditor.kt:343` (private), `feature\records\...\Common.kt:84`, `feature\settings\...\Common.kt:89`, `feature\sound\...\Common.kt:154`. The signatures differ.
- `SectionLabel` is defined three times: `feature\places\...\PlacesParts.kt:77`, `feature\portraits\...\PortraitEditor.kt:330`, `feature\sound\...\Common.kt:143`.
- `SectionTitle` is defined in `feature\everyday\...\Common.kt:109` and `feature\records\...\Common.kt:72`.
- `PageColumn` is defined in `feature\everyday\...\Common.kt:62` and `feature\places\...\PlacesParts.kt:53`.
- `Hero` is defined in `feature\calls\...\AfterCallPage.kt:165` (private) and `feature\everyday\...\Common.kt:121`.
- `firstName` is defined in `feature\everyday\...\EverydayStore.kt:76`, `feature\portraits\...\PortraitEditor.kt:235` and `feature\sound\...\Common.kt:57`.
- `Chevron` is defined in `feature\settings\...\Common.kt:100` and `feature\sound\...\SoundPages.kt:57`.
- The per-AppState `WeakHashMap` pattern is repeated (see section 4).
- `.claude\worktrees\` holds two full copies of the repository, so every file in the main tree appears twice more there. It is untracked (`git status` shows `?? .claude/worktrees/`).

## 4. Global mutable state

- `android\feature\calls\...\CallSession.kt:102`: `private val sessions = WeakHashMap<AppState, CallSession>()`.
- `android\feature\everyday\...\EverydayStore.kt:59`: `private val stores = WeakHashMap<AppState, EverydayStore>()`.
- `android\core\ui\...\data\AppState.kt:22-48`: many mutable fields on a shared state object, for example `person`, `callId`, `dialRequest` and `placeId`.
- `android\core\ui\...\data\Places.kt:53-65` (`PlaceStore`) and `Settings.kt:80-145`: mutable state holders for app settings.
- `android\app\...\phone\LiveCalls.kt:15-71`: a process-wide `LiveCalls` object holding the live call and audio state (`clear`, `add`, `remove`).

## 5. Public declarations without documentation

The heuristic scan found about 170 undocumented top-level or public declarations (approx.). The most useful ones to document are:

- `android\core\storage\...\Vault.kt:6` (`RowStore`), `:9` (`insert`), `:16-17` (`seal`, `open`), `:22-23` (`write`, `read`), `:29` (`Loaded`).
- `android\core\storage\...\Keeper.kt:13` (`offer`) and `:55` (`watchSettings`).
- `android\core\storage\...\AppStorage.kt:100` (`takeNotice`) and `:109` (`get`).
- `android\core\storage\...\PlainSettings.kt:24` (`readAll`).
- `android\app\...\phone\LiveCalls.kt:32-71` (`watch`, `forget`, `add`, `remove`, `clear`).
- `android\core\designsystem\...\Theme.kt:18` (`isDark`) and `ThemeSettings.kt:5-27` (the theme types).
- `android\core\ui\...\components\Controls.kt:62` (`ActionStyle`) and `:292` (`BannerKind`).

## 6. TODOs and dead code

- No `TODO`, `FIXME`, `HACK` or `XXX` comments were found in `android\` or `tools\`.
- Unused declarations: `CallColors.callContainer` (`android\core\designsystem\...\Schemes.kt:14`), `CallColors.onCallContainer` (`Schemes.kt:15`) and `CallColors.onWarn` (`Schemes.kt:17`). They are set in `callColors()` (`Schemes.kt:90-96`) but never read.
- Production code ships review and debug tooling. `ReviewTools.kt` (`SampleDataLabel` at line 44, `SideReviewTools` at line 96, `FloatingReviewTools` at line 109) is called from `AppShell.kt:174` and `:182` with no build-type gate.
- A top-level scan for declarations referenced only once found nothing else. The scan covered `android\**\main\**.kt`.

## 7. Unused resources and files

- `android\app\src\main\res\` contains only six files: three launcher drawables, `mipmap-anydpi\ic_launcher.xml`, `values\strings.xml` and `values\themes.xml`. The string resources were not checked for use.
- `tools\licenses\android-sdk-preview-license.txt` and `licenses\Apache-2.0.txt` are licence files, not dead code. Confirm they are still needed.
- `models\` holds model binaries (for example `models\stt\moonshine-v2-small-streaming-en-quantized_26_11_02\*.ort`). Check whether these belong in the repository or should be ignored or fetched at build time.
- `.claude\worktrees\` duplicates the repository (see section 3).

## 8. Deprecated API use and warning suppressions

- `android\app\...\phone\CallActivity.kt:142`: `@Suppress("DEPRECATION")` on `Controls`. It covers `setAudioRoute`, deprecated from Android 14. The comment explains the reason.
- `android\app\...\phone\DialerInCallService.kt:26-27`: `@Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")` on `onCallAudioStateChanged`, deprecated from Android 14. The comment explains the reason.
- `android\feature\sound\...\Editor.kt:108`: `@Suppress("UNCHECKED_CAST")` in `draftSaver`. The cast can be replaced with a typed saver.
- `@OptIn(ExperimentalMaterial3ExpressiveApi)` is used in about 20 files. It is an experimental API, so any change in the Material 3 Expressive alpha needs a check across all of them.

## 9. Text or magic values used as logic

- Sample data is used in production logic: `android\core\ui\...\data\AppState.kt:39-40` (`person = "Ada Okafor"`, `callId = "ada"`), `Calls.kt:30` (`SampleData.numberOf(name)`), `Settings.kt:129` (`recordSelected = mutableStateListOf("Ada Okafor", "Hana Sato")`), `Contacts.kt:25-39` (`object SampleData`), `android\feature\calls\...\InCallPages.kt:384` (`?: "Ada Okafor"`), `IncomingPages.kt:124` (`SampleData.contacts.first().name`), `IncomingPages.kt:214`, and `android\feature\everyday\...\EverydayStore.kt` (`SampleData.recents`).
- The place ID `"office"` is hard-coded in `android\core\ui\...\data\Places.kt:54` and `:57`, `Calls.kt:84`, and `Contacts.kt:39`, and `android\feature\everyday\...\History.kt:100`.
- The phone number `UNKNOWN_CALLER = "(707) 555-0190"` (`android\feature\calls\...\CallSession.kt:20`) is used as the assisted-caller state (`:59`).
- The default greeting script is a literal in `Settings.kt:111`.
- The swipe thresholds `0.7f` are literals at `IncomingPages.kt:377-378`.
- The layout breakpoints `640.dp` and `600.dp` are literals in `android\feature\everyday\...\Common.kt` (`PageColumn`) and `AppShell.kt` (`WindowManager` check near line 299).
- The default number prefix `"+1 900"` is a literal at `android\feature\settings\...\BlockingPages.kt:214`.
- `tools\build_inventory.py:30-31` contains a hard-coded list of dead links and the date `2026-12-01` (repeated at line 177).

## 10. Swallowed exceptions

- `android\feature\records\...\CallNotes.kt:110-116`: `runCatching` around the clipboard write. The exception is dropped and the UI shows "Blocked", so the cause is lost.
- `android\core\storage\...\storage\Vault.kt:45-50` and `:61`: unreadable rows are skipped and recorded in `Problem`. Unknown rows are left alone on purpose, as the KDoc at line 41 says. The behaviour is documented but should be covered by a test.
- `android\core\storage\...\AppStorage.kt:58`, `:75`, `Keeper.kt:43` and `:71`: `catch (e: Exception)` is broad. These blocks do report the problem (`log` or `Problem`), so they are not silent, but they also catch programming errors. Narrow them to the expected exception types.
- `tools\*.ps1` and `tools\*.py`: no bare `except:` or silent `catch` blocks were found. `tools\stop-phones.ps1:12` uses `-ErrorAction SilentlyContinue` on `Get-Process`, which is acceptable there.

## Top 15 fixes, in priority order

1. Gate `ReviewTools.kt` and its call sites in `AppShell.kt:119-120, 174, 182` behind a debug build type so review and sample-data tooling does not ship.
2. Replace sample-data defaults in production logic (section 9), starting with `AppState.kt:39-40`, `IncomingPages.kt:124` and `EverydayStore.kt`, so that the app runs on real data.
3. Replace the two `WeakHashMap` singletons (`CallSession.kt:102`, `EverydayStore.kt:59`) with state owned by `AppState` or a composition-scoped holder.
4. Delete `.claude\worktrees\` (copies of the repository) and add it to `.gitignore`.
5. Move the five `Footnote` definitions to one shared file in `core\ui`.
6. Move `SectionLabel`, `SectionTitle`, `PageColumn`, `Hero`, `Chevron` and `firstName` into `core\ui`, removing the duplicates.
7. Split `ScreeningPage` (`ScreeningPage.kt:64`, 210 lines).
8. Split `ContactPage` (`Contact.kt:52`, 161 lines).
9. Split `VibrationEditor` (`Editor.kt:164`) and `PortraitEditor` (`PortraitEditor.kt:81`).
10. Split `CallNotesSections.kt` (592 lines) by section.
11. Remove the unused `CallColors` fields (`Schemes.kt:14, 15, 17`) or use them.
12. Replace the `runCatching` at `CallNotes.kt:110` with logging of the exception.
13. Name the literal thresholds: `0.7f` (`IncomingPages.kt:377-378`), `640.dp` and `600.dp`, and `"+1 900"` (`BlockingPages.kt:214`).
14. Replace `@Suppress("UNCHECKED_CAST")` in `Editor.kt:108` with a typed saver, and record the removal condition for the two deprecation suppressions in `CallActivity.kt:142` and `DialerInCallService.kt:26`.
15. Document the storage and live-call APIs listed in section 5, starting with `Vault.kt` and `LiveCalls.kt`.
